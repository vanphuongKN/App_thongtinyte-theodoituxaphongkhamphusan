package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.model.parse
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.CounterAppointment
import com.example.app_thongtinyte.data.model.QueueEntry
import java.sql.ResultSet
import java.sql.Timestamp

/** Kết quả check-in tại quầy. */
sealed interface CheckInResult {
    /** Check-in mới thành công; [late] = đến trễ quá thời gian cho phép. */
    data class Success(val queueNo: Int, val late: Boolean) : CheckInResult
    /** Quét lại lịch đã check-in: KHÔNG tạo lượt mới, trả về số thứ tự đã cấp. */
    data class AlreadyCheckedIn(val queueNo: Int) : CheckInResult
    data class NotAllowed(val message: String) : CheckInResult
}

/**
 * Chủ sở hữu HangDoiKham / LichSuHangDoi (check-in, hàng đợi) và các truy vấn lịch phía lễ tân.
 * PHÂN QUYỀN: truy vấn ở đây KHÔNG SELECT chẩn đoán, đơn thuốc, nội dung trao đổi chuyên môn.
 */
class TiepNhanRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
) {
    /** Quá giờ hẹn bao nhiêu phút thì tính là "đến trễ". */
    private val lateGraceMinutes = 15

    // ------------------------------------------------------------------ truy vấn lịch

    private val baseSelect = """
        SELECT l.MaLichKham, l.MaHoSoThaiKy, h.TenHoSo, h.MaBenhNhan, nd.HoTen AS TenBN, nd.SoDienThoai,
               l.MaBacSi, bs.HoTen AS TenBS, b.PhongKham, dv.Ten AS TenDV, l.DonGiaLucDat, l.TrangThai, l.DenTre, l.MaBamQR,
               k.ThoiDiemBatDau, k.ThoiDiemKetThuc, q.SoThuTu, q.MaLuotCho
        FROM dbo.LichKham l
        JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
        JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
        JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
        JOIN dbo.BacSi b ON b.MaBacSi = l.MaBacSi
        JOIN dbo.NguoiDung bs ON bs.MaNguoiDung = l.MaBacSi
        JOIN dbo.DichVu dv ON dv.MaDichVu = l.MaDichVu
        LEFT JOIN dbo.HangDoiKham q ON q.MaLichKham = l.MaLichKham
    """

    private fun ResultSet.toCounter() = CounterAppointment(
        id = getString("MaLichKham"), profileId = getString("MaHoSoThaiKy"),
        profileName = getString("TenHoSo") ?: ("Hồ sơ " + getString("MaHoSoThaiKy")),
        patientId = getString("MaBenhNhan"), patientName = getString("TenBN"), patientPhone = getString("SoDienThoai"),
        doctorId = getString("MaBacSi"), doctorName = getString("TenBS"), room = getString("PhongKham"),
        serviceName = getString("TenDV"), price = getBigDecimal("DonGiaLucDat").toLong(),
        status = parse<LichKhamStatus>(getString("TrangThai")), late = getBoolean("DenTre"),
        qrToken = getBytes("MaBamQR")?.let { Ids.toHex(it) },
        startUtc = getUtcMillis("ThoiDiemBatDau") ?: 0L, endUtc = getUtcMillis("ThoiDiemKetThuc") ?: 0L,
        queueNo = getInt("SoThuTu").let { if (wasNull()) null else it }, queueId = getString("MaLuotCho"),
    )

    private fun todayRange(): Pair<Timestamp, Timestamp> {
        val start = TimeUtil.startOfTodayVn()
        return Timestamp(start) to Timestamp(start + 86_400_000L)
    }

    /** Lịch hôm nay (không gồm lịch đã hủy), theo giờ hẹn. */
    suspend fun today(): List<CounterAppointment> {
        val (from, to) = todayRange()
        return DbHelper.query(
            baseSelect + " WHERE k.ThoiDiemBatDau >= ? AND k.ThoiDiemBatDau < ? AND l.TrangThai <> 'CANCELLED' ORDER BY k.ThoiDiemBatDau",
            from, to
        ) { it.toCounter() }
    }

    /** Tra cứu từ hôm nay trở đi theo mã lịch / tên / số điện thoại / mã bệnh nhân. Chỉ lịch còn hiệu lực. */
    suspend fun search(query: String, limit: Int = 50): List<CounterAppointment> {
        val q = query.trim()
        val from = Timestamp(TimeUtil.startOfTodayVn())
        val like = "%$q%"
        val likePhone = "%" + q.replace(" ", "") + "%"
        return DbHelper.query(
            "SELECT TOP ($limit) * FROM (" + baseSelect + """
               WHERE k.ThoiDiemBatDau >= ? AND l.TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS')
                 AND (? = '' OR nd.HoTen LIKE ? OR nd.SoDienThoai LIKE ? OR l.MaLichKham LIKE ? OR h.MaBenhNhan LIKE ?)
            ) x ORDER BY ThoiDiemBatDau""",
            from, q, like, likePhone, like, like
        ) { it.toCounter() }
    }

    suspend fun get(id: String): CounterAppointment? =
        DbHelper.queryOne(baseSelect + " WHERE l.MaLichKham = ?", id) { it.toCounter() }

    /**
     * Tìm lịch từ nội dung mã QR (64 ký tự hex) hoặc mã nhập tay (mã đầy đủ, hoặc mã ngắn "LK…" – 4 ký tự cuối trở lên).
     * Chỉ trả lịch còn hiệu lực từ hôm nay. Có thể trả nhiều lịch nếu mã ngắn trùng.
     */
    suspend fun findByCode(raw: String): List<CounterAppointment> {
        val code = raw.trim()
        if (code.isEmpty()) return emptyList()
        val from = Timestamp(TimeUtil.startOfTodayVn())
        val active = " AND l.TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS') AND k.ThoiDiemBatDau >= ?"
        if (Regex("^[0-9a-fA-F]{64}$").matches(code)) {
            val bytes = ByteArray(32) { code.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
            return DbHelper.query(baseSelect + " WHERE l.MaBamQR = ?" + active, bytes, from) { it.toCounter() }
        }
        val tail = code.removePrefix("LK").removePrefix("lk").trim().uppercase()
        if (tail.length < 4 && !code.startsWith("LK-")) return emptyList()   // quá ngắn: dễ nhầm lẫn
        return DbHelper.query(
            baseSelect + " WHERE (UPPER(l.MaLichKham) = ? OR RIGHT(UPPER(l.MaLichKham), LEN(?)) = ?)" + active + " ORDER BY k.ThoiDiemBatDau",
            code.uppercase(), tail, tail, from
        ) { it.toCounter() }
    }

    // ------------------------------------------------------------------ check-in

    /**
     * Check-in trong MỘT transaction: kiểm tra lịch, cấp số thứ tự (theo bác sĩ + ngày), đổi trạng thái, ghi lịch sử/nhật ký, báo bệnh nhân.
     * Quét lại lịch đã check-in => [CheckInResult.AlreadyCheckedIn] (không tạo lượt mới).
     * Cấp số dùng khóa phạm vi (UPDLOCK, HOLDLOCK) + unique (MaBacSi, NgayXepHang, SoThuTu) và unique MaLichKham làm chốt chặn.
     */
    suspend fun checkIn(staffId: String, appointmentId: String): CheckInResult = try {
        DbHelper.transaction { tx -> doCheckIn(tx, staffId, appointmentId) }
    } catch (e: DbException) {
        if (e.kind == DbException.Kind.DUPLICATE) {
            // hai quầy cùng check-in một lịch: người đến sau nhận lại số đã cấp
            existingQueueNo(appointmentId)?.let { CheckInResult.AlreadyCheckedIn(it) } ?: throw e
        } else throw e
    }

    private suspend fun existingQueueNo(appointmentId: String): Int? =
        DbHelper.queryOne("SELECT SoThuTu FROM dbo.HangDoiKham WHERE MaLichKham = ?", appointmentId) { it.getInt(1) }

    private fun doCheckIn(tx: DbHelper.Tx, staffId: String, appointmentId: String): CheckInResult {
        val row = tx.query(
            """SELECT l.TrangThai, l.MaBacSi, l.MaHoSoThaiKy, h.MaBenhNhan, k.ThoiDiemBatDau
               FROM dbo.LichKham l WITH (UPDLOCK)
               JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
               JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
               WHERE l.MaLichKham = ?""", appointmentId
        ) { arrayOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getUtcMillis("ThoiDiemBatDau")) }
            .firstOrNull() ?: return CheckInResult.NotAllowed("Không tìm thấy lịch hẹn.")
        val status = row[0] as String
        val doctorId = row[1] as String
        val patientId = row[3] as String
        val start = row[4] as Long

        if (status == "CHECKED_IN" || status == "IN_PROGRESS" || status == "COMPLETED") {
            val no = tx.query("SELECT SoThuTu FROM dbo.HangDoiKham WHERE MaLichKham = ?", appointmentId) { it.getInt(1) }.firstOrNull()
            return if (no != null && status != "COMPLETED") CheckInResult.AlreadyCheckedIn(no)
            else CheckInResult.NotAllowed("Lịch này đã được tiếp nhận.")
        }
        if (status != "BOOKED") return CheckInResult.NotAllowed("Lịch đã hủy hoặc không còn hiệu lực.")
        if (TimeUtil.vnDay(start) != TimeUtil.vnDay(System.currentTimeMillis()))
            return CheckInResult.NotAllowed("Lịch hẹn không phải hôm nay (${TimeUtil.formatDate(start)}).")

        val today = DateUtil.todayVn().let { d -> DateUtil.fromEpochDay(d).let { "%04d-%02d-%02d".format(it.year, it.month, it.day) } }
        // nhiều quầy lễ tân check-in cùng lúc cho một bác sĩ: khóa theo (bác sĩ, ngày) để mỗi người nhận một số khác nhau
        tx.lock("HANGDOI:$doctorId:$today")
        val next = tx.query(
            "SELECT COALESCE(MAX(SoThuTu), 0) + 1 FROM dbo.HangDoiKham WHERE MaBacSi = ? AND NgayXepHang = ?",
            doctorId, today
        ) { it.getInt(1) }.first()

        val late = System.currentTimeMillis() > start + lateGraceMinutes * 60_000L
        tx.execute(
            """INSERT dbo.HangDoiKham (MaLuotCho, MaLichKham, MaBacSi, NgayXepHang, SoThuTu, MucUuTien, TrangThai, MaNguoiTiepNhan)
               VALUES (?,?,?,?,?,0,'WAITING',?)""",
            Ids.next("HD"), appointmentId, doctorId, today, next, staffId
        )
        tx.execute("UPDATE dbo.LichKham SET TrangThai = 'CHECKED_IN', DenTre = ? WHERE MaLichKham = ?", late, appointmentId)
        tx.execute(
            """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, TrangThaiCu, TrangThaiMoi, MaNguoiThayDoi)
               VALUES (?,?,'STATUS_CHANGE','BOOKED','CHECKED_IN',?)""",
            Ids.next("LS"), appointmentId, staffId
        )
        nhatKy.logIn(tx, staffId, "LichKham", appointmentId, "CHECK_IN", newData = mapOf("so_thu_tu" to next, "den_tre" to late))
        thongBao.createIn(
            tx, patientId, ThongBaoType.APPOINTMENT, "Đã check-in", "Số thứ tự của mẹ là $next. Vui lòng chờ gọi số.",
            dedupKey = "LK-CHECKIN-$appointmentId", lichKhamId = appointmentId
        )
        return CheckInResult.Success(next, late)
    }

    // ------------------------------------------------------------------ hàng đợi

    /** Lượt chờ hôm nay (đang chờ / đã gọi / đang khám): ưu tiên trước, rồi theo số thứ tự. */
    suspend fun queue(): List<QueueEntry> {
        val d = DateUtil.fromEpochDay(DateUtil.todayVn())
        return DbHelper.query(
            """SELECT q.MaLuotCho, q.MaLichKham, q.MaBacSi, bs.HoTen AS TenBS, b.PhongKham, dv.Ten AS TenDV, nd.HoTen AS TenBN,
                      q.SoThuTu, q.MucUuTien, q.TrangThai, q.ThoiDiemTiepNhan
               FROM dbo.HangDoiKham q
               JOIN dbo.LichKham l ON l.MaLichKham = q.MaLichKham
               JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
               JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
               JOIN dbo.BacSi b ON b.MaBacSi = q.MaBacSi
               JOIN dbo.NguoiDung bs ON bs.MaNguoiDung = q.MaBacSi
               JOIN dbo.DichVu dv ON dv.MaDichVu = l.MaDichVu
               WHERE q.NgayXepHang = ? AND q.TrangThai IN ('WAITING','CALLED','IN_PROGRESS')
               ORDER BY q.MaBacSi, CASE q.TrangThai WHEN 'IN_PROGRESS' THEN 0 ELSE 1 END, q.MucUuTien DESC, q.SoThuTu""",
            "%04d-%02d-%02d".format(d.year, d.month, d.day)
        ) { rs ->
            val appointmentId = rs.getString("MaLichKham")
            QueueEntry(
                id = rs.getString("MaLuotCho"), appointmentId = appointmentId, code = "LK" + appointmentId.takeLast(5),
                patientName = rs.getString("TenBN"), doctorId = rs.getString("MaBacSi"), doctorName = rs.getString("TenBS"),
                room = rs.getString("PhongKham"), serviceName = rs.getString("TenDV"), number = rs.getInt("SoThuTu"),
                priority = rs.getInt("MucUuTien"), status = rs.getString("TrangThai"),
                checkedInUtc = rs.getUtcMillis("ThoiDiemTiepNhan") ?: 0L,
            )
        }
    }

    /**
     * Điều phối thứ tự thủ công: bật/tắt ưu tiên (MucUuTien 1 / 0). BẮT BUỘC có lý do; ghi LichSuHangDoi và nhật ký.
     * Chỉ lượt đang chờ mới đổi được.
     */
    suspend fun setPriority(staffId: String, queueId: String, priority: Int, reason: String): ChangeResult {
        if (reason.isBlank()) return ChangeResult.NotAllowed("Vui lòng nhập lý do điều phối.")
        return DbHelper.transaction { tx ->
            val cur = tx.query("SELECT MucUuTien, TrangThai FROM dbo.HangDoiKham WITH (UPDLOCK) WHERE MaLuotCho = ?", queueId) {
                it.getInt(1) to it.getString(2)
            }.firstOrNull() ?: return@transaction ChangeResult.NotAllowed("Không tìm thấy lượt chờ.")
            if (cur.second != "WAITING") return@transaction ChangeResult.NotAllowed("Chỉ đổi được thứ tự của lượt đang chờ.")
            if (cur.first == priority) return@transaction ChangeResult.NotAllowed("Lượt này đã ở mức ưu tiên đó.")
            tx.execute("UPDATE dbo.HangDoiKham SET MucUuTien = ? WHERE MaLuotCho = ?", priority, queueId)
            tx.execute(
                """INSERT dbo.LichSuHangDoi (MaLichSu, MaLuotCho, MucUuTienCu, MucUuTienMoi, TrangThaiCu, TrangThaiMoi, LyDo, MaNguoiThayDoi)
                   VALUES (?,?,?,?,'WAITING','WAITING',?,?)""",
                Ids.next("LH"), queueId, cur.first, priority, reason.trim(), staffId
            )
            nhatKy.logIn(tx, staffId, "HangDoiKham", queueId, "REORDER", reason = reason.trim(),
                oldData = mapOf("uu_tien" to cur.first), newData = mapOf("uu_tien" to priority))
            ChangeResult.Success
        }
    }
}
