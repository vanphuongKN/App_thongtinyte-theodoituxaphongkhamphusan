package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.AccountStatus
import com.example.app_thongtinyte.core.model.parse
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.getEpochDay
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.CounterPatient
import com.example.app_thongtinyte.data.model.PregnancyProfile
import java.sql.ResultSet

/** Kết quả tạo hồ sơ tiếp nhận cho người chưa có tài khoản. */
sealed interface WalkInResult {
    data class Created(val patient: CounterPatient) : WalkInResult
    /** Trùng số điện thoại với một bệnh nhân đã có: KHÔNG tạo mới, trả về người đó để đối chiếu. */
    data class Duplicate(val existing: CounterPatient) : WalkInResult
    data class NotAllowed(val message: String) : WalkInResult
}

/**
 * Phần "tại quầy" của lễ tân (LT05, LT04): tìm / tạo bệnh nhân, mã liên kết tài khoản, và các thao tác ngoại lệ trên lịch
 * (dời, hủy, không đến, ghi nhận hỗ trợ). Chỉ dữ liệu hành chính; không đọc dữ liệu chuyên môn.
 */
class TiepNhanQuayRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val tiepNhan: TiepNhanRepository = TiepNhanRepository(),
) {
    private fun ResultSet.toPatient() = CounterPatient(
        id = getString("MaNguoiDung"), name = getString("HoTen"), phone = getString("SoDienThoai"), birthDay = getEpochDay("NgaySinh"),
        status = parse<AccountStatus>(getString("TrangThai")), profileId = getString("MaHoSo"), profileName = getString("TenHoSo"),
        profileConfirmed = getString("MaBacSiXacNhan") != null,
    )

    private val patientSelect = """
        SELECT n.MaNguoiDung, n.HoTen, n.SoDienThoai, n.NgaySinh, n.TrangThai,
               h.MaHoSoThaiKy AS MaHoSo, h.TenHoSo, h.MaBacSiXacNhan
        FROM dbo.NguoiDung n
        LEFT JOIN LATERAL (SELECT * FROM dbo.HoSoThaiKy x WHERE x.MaBenhNhan = n.MaNguoiDung AND x.TrangThai = 'ACTIVE' ORDER BY x.ThoiDiemTao DESC LIMIT 1) h ON true
        WHERE n.VaiTro = 'PATIENT'
    """

    private fun iso(day: Long) = DateUtil.fromEpochDay(day).let { "%04d-%02d-%02d".format(it.year, it.month, it.day) }

    /** Tìm bệnh nhân theo tên, số điện thoại hoặc mã (từ 2 ký tự). */
    suspend fun findPatients(query: String, limit: Int = 30): List<CounterPatient> {
        val q = query.trim()
        if (q.length < 2) return emptyList()
        val like = "%$q%"
        val likePhone = "%" + q.replace(" ", "") + "%"
        return DbHelper.query(
            "SELECT TOP ($limit) * FROM (" + patientSelect + " AND (n.HoTen LIKE ? OR n.SoDienThoai LIKE ? OR n.MaNguoiDung LIKE ?)) x ORDER BY HoTen",
            like, likePhone, like
        ) { it.toPatient() }
    }

    suspend fun patient(id: String): CounterPatient? = DbHelper.queryOne(patientSelect + " AND n.MaNguoiDung = ?", id) { it.toPatient() }

    /** Hồ sơ thai kỳ của bệnh nhân CHỈ gồm thông tin hành chính (tên, đã xác nhận hay chưa) để chọn khi đặt lịch hộ. */
    suspend fun profilesOf(patientId: String): List<PregnancyProfile> = DbHelper.query(
        """SELECT MaHoSoThaiKy, MaBenhNhan, TenHoSo, NgayDauKyKinhCuoi, NgayDuSinh, MaBacSiXacNhan, ThoiDiemTao FROM dbo.HoSoThaiKy
           WHERE MaBenhNhan = ? AND TrangThai = 'ACTIVE' ORDER BY ThoiDiemTao DESC""", patientId
    ) {
        PregnancyProfile(it.getString(1), it.getString(2), it.getString(3) ?: ("Hồ sơ " + it.getString(1)),
            it.getEpochDay("NgayDauKyKinhCuoi"), it.getEpochDay("NgayDuSinh"), it.getString(6) != null, null, null, it.getUtcMillis("ThoiDiemTao") ?: 0L)
    }

    /** Bệnh nhân có thể trùng (cùng SĐT, hoặc cùng họ tên + ngày sinh) để lễ tân đối chiếu TRƯỚC khi lưu. */
    suspend fun possibleDuplicates(name: String, birthDay: Long?, phone: String): List<CounterPatient> {
        val p = phone.replace(" ", "")
        val bd = birthDay?.let(::iso)
        return DbHelper.query(
            "SELECT TOP 5 * FROM (" + patientSelect + " AND (n.SoDienThoai = ? OR (n.HoTen = ? AND CAST(? AS DATE) IS NOT NULL AND n.NgaySinh = CAST(? AS DATE)))) x",
            p, name.trim(), bd, bd
        ) { it.toPatient() }
    }

    /**
     * Tạo bệnh nhân mới tại quầy: tài khoản INACTIVE chưa có mật khẩu (liên kết sau bằng mã xác nhận ở BN02).
     * Trùng số điện thoại (cột UNIQUE) → [WalkInResult.Duplicate].
     */
    suspend fun createWalkIn(staffId: String, name: String, birthDay: Long?, phone: String, address: String?): WalkInResult {
        val ph = phone.replace(" ", "")
        if (name.trim().length < 2) return WalkInResult.NotAllowed("Nhập họ tên bệnh nhân.")
        if (!Regex("^[0-9]{9,11}$").matches(ph)) return WalkInResult.NotAllowed("Số điện thoại phải gồm 9–11 chữ số.")
        if (birthDay != null && (birthDay > DateUtil.todayVn() || birthDay < DateUtil.todayVn() - 365L * 120))
            return WalkInResult.NotAllowed("Ngày sinh không hợp lệ.")
        DbHelper.queryOne(patientSelect + " AND n.SoDienThoai = ?", ph) { it.toPatient() }?.let { return WalkInResult.Duplicate(it) }

        val id = Ids.next("BN")
        return try {
            DbHelper.transaction { tx ->
                tx.execute(
                    """INSERT dbo.NguoiDung (MaNguoiDung, MaTraCuu, HoTen, NgaySinh, SoDienThoai, DiaChi, MatKhauBam, VaiTro, TrangThai)
                       VALUES (?,?,?,?,?,?,NULL,'PATIENT','INACTIVE')""",
                    id, id, name.trim(), birthDay?.let(::iso), ph, address?.trim()?.ifEmpty { null }
                )
                tx.execute("INSERT dbo.BenhNhan (MaBenhNhan) VALUES (?)", id)
                nhatKy.logIn(tx, staffId, "NguoiDung", id, "CREATE_WALKIN", newData = mapOf("vai_tro" to "PATIENT", "trang_thai" to "INACTIVE"))
            }
            WalkInResult.Created(patient(id)!!)
        } catch (e: DbException) {
            if (e.kind == DbException.Kind.DUPLICATE)
                DbHelper.queryOne(patientSelect + " AND n.SoDienThoai = ?", ph) { it.toPatient() }?.let { WalkInResult.Duplicate(it) } ?: throw e
            else throw e
        }
    }

    /**
     * Tạo MÃ LIÊN KẾT 6 số để bệnh nhân gắn hồ sơ với tài khoản của họ (nhập ở BN02). Mã chỉ hiện MỘT lần
     * (DB chỉ lưu băm SHA-256), hết hạn sau 24 giờ; mã cũ chưa dùng bị vô hiệu. Trả null nếu bệnh nhân đã có tài khoản.
     */
    suspend fun createLinkCode(staffId: String, patientId: String): String? {
        val code = "%06d".format(java.security.SecureRandom().nextInt(1_000_000))
        val hash = java.security.MessageDigest.getInstance("SHA-256").digest(code.toByteArray(Charsets.UTF_8))
        return DbHelper.transaction { tx ->
            val st = tx.query("SELECT TrangThai FROM dbo.NguoiDung WHERE MaNguoiDung = ? AND VaiTro = 'PATIENT'", patientId) { it.getString(1) }.firstOrNull()
            if (st == null || st == "ACTIVE") return@transaction null
            tx.execute("UPDATE dbo.MaXacThuc SET ThoiDiemDaDung = SYSUTCDATETIME() WHERE MaNguoiDung = ? AND LoaiMa = 'LINK' AND ThoiDiemDaDung IS NULL", patientId)
            tx.execute(
                """INSERT dbo.MaXacThuc (MaXacThuc, MaNguoiDung, LoaiMa, MaBamXacThuc, MaNguoiTao, ThoiDiemHetHan)
                   VALUES (?,?,'LINK',?,?,DATEADD(HOUR,24,SYSUTCDATETIME()))""", Ids.next("MX"), patientId, hash, staffId
            )
            nhatKy.logIn(tx, staffId, "MaXacThuc", patientId, "CREATE_LINK_CODE")
            code
        }
    }

    // ------------------------------------------------------------------ ngoại lệ trên lịch (LT04)

    /**
     * Lễ tân dời lịch BOOKED sang khung mới (lý do bắt buộc). Khác bệnh nhân tự dời: KHÔNG áp hạn "trước giờ khám X giờ"
     * (xử lý ngoại lệ có căn cứ), nhưng khung mới vẫn phải còn trống, chưa khóa và chưa qua.
     */
    suspend fun reschedule(staffId: String, appointmentId: String, newSlotId: String, reason: String): ChangeResult {
        if (reason.isBlank()) return ChangeResult.NotAllowed("Vui lòng nhập lý do dời lịch.")
        return try {
            DbHelper.transaction { tx ->
                val cur = tx.query("SELECT TrangThai, MaKhungGio FROM dbo.LichKham WITH (UPDLOCK) WHERE MaLichKham = ?", appointmentId) { it.getString(1) to it.getString(2) }
                    .firstOrNull() ?: return@transaction ChangeResult.NotAllowed("Không tìm thấy lịch hẹn.")
                if (cur.first != "BOOKED") return@transaction ChangeResult.NotAllowed("Chỉ dời được lịch chưa check-in.")
                val slot = tx.query("SELECT MaBacSi, BiKhoa, ThoiDiemBatDau FROM dbo.KhungGioKham WHERE MaKhungGio = ?", newSlotId) {
                    Triple(it.getString(1), it.getBoolean(2), it.getUtcMillis("ThoiDiemBatDau") ?: 0L)
                }.firstOrNull() ?: return@transaction ChangeResult.NotAllowed("Khung giờ mới không tồn tại.")
                if (slot.second) return@transaction ChangeResult.NotAllowed("Khung giờ mới đã bị khóa.")
                if (slot.third < System.currentTimeMillis()) return@transaction ChangeResult.NotAllowed("Khung giờ mới đã qua.")
                tx.execute("UPDATE dbo.LichKham SET MaKhungGio = ?, MaBacSi = ? WHERE MaLichKham = ?", newSlotId, slot.first, appointmentId)
                tx.execute(
                    """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioCu, MaKhungGioMoi, TrangThaiCu, TrangThaiMoi, LyDo, MaNguoiThayDoi)
                       VALUES (?,?,'RESCHEDULE',?,?,'BOOKED','BOOKED',?,?)""", Ids.next("LS"), appointmentId, cur.second, newSlotId, reason.trim(), staffId
                )
                nhatKy.logIn(tx, staffId, "LichKham", appointmentId, "RESCHEDULE_BY_STAFF", reason = reason.trim(),
                    oldData = mapOf("khung_gio" to cur.second), newData = mapOf("khung_gio" to newSlotId))
                ChangeResult.Success
            }
        } catch (e: DbException) {
            when (e.kind) {
                DbException.Kind.DUPLICATE -> ChangeResult.NotAllowed("Không dời được lịch: khung giờ vừa có người đặt. Lịch cũ được giữ nguyên.")
                DbException.Kind.CONSTRAINT -> ChangeResult.NotAllowed("Không dời được lịch: bác sĩ ở khung giờ này không thực hiện dịch vụ đã đặt.")
                else -> throw e
            }
        }
    }

    /** Lễ tân hủy lịch BOOKED (lý do bắt buộc); nhả chỗ để người khác đặt được. */
    suspend fun cancel(staffId: String, appointmentId: String, reason: String): ChangeResult {
        if (reason.isBlank()) return ChangeResult.NotAllowed("Vui lòng nhập lý do hủy.")
        return DbHelper.transaction { tx ->
            val st = tx.query("SELECT TrangThai, MaKhungGio FROM dbo.LichKham WITH (UPDLOCK) WHERE MaLichKham = ?", appointmentId) { it.getString(1) to it.getString(2) }
                .firstOrNull() ?: return@transaction ChangeResult.NotAllowed("Không tìm thấy lịch hẹn.")
            if (st.first != "BOOKED") return@transaction ChangeResult.NotAllowed("Chỉ hủy được lịch chưa check-in.")
            tx.execute(
                "UPDATE dbo.LichKham SET TrangThai = 'CANCELLED', ChiemCho = 0, MaNguoiHuy = ?, ThoiDiemHuy = SYSUTCDATETIME(), LyDoHuy = ? WHERE MaLichKham = ?",
                staffId, reason.trim(), appointmentId
            )
            tx.execute(
                """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioCu, TrangThaiCu, TrangThaiMoi, LyDo, MaNguoiThayDoi)
                   VALUES (?,?,'CANCEL',?,'BOOKED','CANCELLED',?,?)""", Ids.next("LS"), appointmentId, st.second, reason.trim(), staffId
            )
            nhatKy.logIn(tx, staffId, "LichKham", appointmentId, "CANCEL_BY_STAFF", reason = reason.trim())
            ChangeResult.Success
        }
    }

    /** Đánh dấu "không đến" cho lịch BOOKED của HÔM NAY đã quá giờ hẹn; nhả chỗ. Sau đó có thể đặt lịch mới cho người này. */
    suspend fun markNoShow(staffId: String, appointmentId: String, reason: String): ChangeResult {
        if (reason.isBlank()) return ChangeResult.NotAllowed("Vui lòng nhập lý do / ghi chú.")
        return DbHelper.transaction { tx ->
            val row = tx.query(
                """SELECT l.TrangThai, k.ThoiDiemBatDau FROM dbo.LichKham l WITH (UPDLOCK) JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
                   WHERE l.MaLichKham = ?""", appointmentId
            ) { it.getString(1) to (it.getUtcMillis("ThoiDiemBatDau") ?: 0L) }.firstOrNull()
                ?: return@transaction ChangeResult.NotAllowed("Không tìm thấy lịch hẹn.")
            if (row.first != "BOOKED") return@transaction ChangeResult.NotAllowed("Chỉ đánh dấu không đến cho lịch chưa check-in.")
            if (TimeUtil.vnDay(row.second) != TimeUtil.vnDay(System.currentTimeMillis())) return@transaction ChangeResult.NotAllowed("Chỉ đánh dấu không đến cho lịch hôm nay.")
            if (row.second > System.currentTimeMillis()) return@transaction ChangeResult.NotAllowed("Lịch này chưa đến giờ hẹn.")
            tx.execute("UPDATE dbo.LichKham SET TrangThai = 'NO_SHOW', ChiemCho = 0 WHERE MaLichKham = ?", appointmentId)
            tx.execute(
                """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, TrangThaiCu, TrangThaiMoi, LyDo, MaNguoiThayDoi)
                   VALUES (?,?,'STATUS_CHANGE','BOOKED','NO_SHOW',?,?)""", Ids.next("LS"), appointmentId, reason.trim(), staffId
            )
            nhatKy.logIn(tx, staffId, "LichKham", appointmentId, "NO_SHOW", reason = reason.trim())
            ChangeResult.Success
        }
    }

    /** Ghi nhận hỗ trợ tại quầy (không đổi trạng thái lịch): lưu vào nhật ký hoạt động. */
    suspend fun addSupportNote(staffId: String, appointmentId: String, note: String): ChangeResult {
        if (note.isBlank()) return ChangeResult.NotAllowed("Nhập nội dung ghi nhận.")
        if (tiepNhan.get(appointmentId) == null) return ChangeResult.NotAllowed("Không tìm thấy lịch hẹn.")
        nhatKy.log(staffId, "LichKham", appointmentId, "SUPPORT_NOTE", reason = note.trim().take(900))
        return ChangeResult.Success
    }
}
