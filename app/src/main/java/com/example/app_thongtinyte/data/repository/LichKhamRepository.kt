package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.model.parse
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.Appointment
import java.sql.Timestamp

/** Kết quả đặt lịch – màn hình hiển thị đúng thông báo theo từng trường hợp. */
sealed interface BookingResult {
    data class Success(val appointmentId: String, val qrToken: String) : BookingResult
    /** Khung giờ vừa có người khác đặt (chống đặt trùng ở tầng DB bằng unique index). */
    data object SlotTaken : BookingResult
    /** Vi phạm quy tắc (quá sát giờ, hồ sơ không hợp lệ, khung bị khóa...). [message] hiển thị cho người dùng. */
    data class NotAllowed(val message: String) : BookingResult
}

/** Kết quả dời / hủy lịch. */
sealed interface ChangeResult {
    data object Success : ChangeResult
    data class NotAllowed(val message: String) : ChangeResult
}

/**
 * Chủ sở hữu LichKham / LichSuLichKham. Mọi thao tác ghi nhiều bảng chạy trong MỘT transaction.
 * Chống đặt trùng: unique index UX_LichKham_KhungGioChiemCho (MaKhungGio) WHERE ChiemCho = 1 – hai máy đặt cùng khung
 * giờ cùng lúc thì chỉ một máy thành công, máy kia nhận [BookingResult.SlotTaken].
 */
private data class SlotRow(val doctorId: String, val startUtc: Long, val locked: Boolean, val endUtc: Long)

class LichKhamRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
    private val cauHinh: CauHinhRepository = CauHinhRepository(),
) {

    // ------------------------------------------------------------------ đặt lịch

    /**
     * @param actorId người thực hiện (mặc định chính bệnh nhân; lễ tân đặt hộ thì truyền mã lễ tân)
     * @param channel kênh đặt: APP / PHONE / COUNTER (CHECK của cột KenhDat)
     */
    suspend fun book(
        patientId: String, profileId: String, slotId: String, serviceId: String, reason: String?,
        actorId: String = patientId, channel: String = "APP",
    ): BookingResult {
        val rules = cauHinh.bookingRules()
        return try {
            DbHelper.transaction { tx ->
                // 0) cùng một mẹ đặt từ hai máy cùng lúc: xếp hàng lần lượt để kiểm tra trùng giờ / giới hạn lịch luôn đúng
                tx.lock("DATLICH:$patientId")
                // 1) hồ sơ phải thuộc đúng bệnh nhân và còn hoạt động
                if (tx.query("SELECT 1 FROM dbo.HoSoThaiKy WHERE MaHoSoThaiKy = ? AND MaBenhNhan = ? AND TrangThai = 'ACTIVE'",
                        profileId, patientId) { it.getInt(1) }.isEmpty())
                    return@transaction BookingResult.NotAllowed("Hồ sơ thai kỳ không hợp lệ.")

                // 2) khung giờ: tồn tại, chưa khóa, còn đủ thời gian trước giờ khám
                val slot = tx.query(
                    "SELECT MaBacSi, ThoiDiemBatDau, BiKhoa, ThoiDiemKetThuc FROM dbo.KhungGioKham WHERE MaKhungGio = ?", slotId
                ) { SlotRow(it.getString("MaBacSi"), it.getUtcMillis("ThoiDiemBatDau") ?: 0L, it.getBoolean("BiKhoa"), it.getUtcMillis("ThoiDiemKetThuc") ?: 0L) }.firstOrNull()
                    ?: return@transaction BookingResult.NotAllowed("Khung giờ không tồn tại.")
                if (slot.locked) return@transaction BookingResult.NotAllowed("Khung giờ này đã bị khóa.")
                val earliest = System.currentTimeMillis() + rules.minBookingHours * 3_600_000L
                if (slot.startUtc < earliest)
                    return@transaction BookingResult.NotAllowed("Cần đặt trước giờ khám tối thiểu ${rules.minBookingHours} giờ.")

                // 2b) chống đặt trùng giờ (hai bác sĩ khác nhau cùng lúc) và đặt tràn lan: tối đa số lịch sắp tới còn hiệu lực
                val overlap = tx.query(
                    """SELECT COUNT(*) FROM dbo.LichKham l JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
                       WHERE h.MaBenhNhan = ? AND l.TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS') AND k.ThoiDiemBatDau < ? AND k.ThoiDiemKetThuc > ?""",
                    patientId, java.sql.Timestamp(slot.endUtc), java.sql.Timestamp(slot.startUtc)) { it.getInt(1) }.first()
                if (overlap > 0) return@transaction BookingResult.NotAllowed("Mẹ đã có một lịch khám trùng giờ này. Hãy chọn khung giờ khác hoặc hủy / dời lịch cũ.")
                val upcoming = tx.query(
                    """SELECT COUNT(*) FROM dbo.LichKham l JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
                       WHERE h.MaBenhNhan = ? AND l.TrangThai IN ('BOOKED','CHECKED_IN') AND k.ThoiDiemBatDau >= SYSUTCDATETIME()""", patientId) { it.getInt(1) }.first()
                if (upcoming >= rules.maxUpcoming)
                    return@transaction BookingResult.NotAllowed("Mẹ đang có ${rules.maxUpcoming} lịch khám sắp tới (tối đa). Hãy khám hoặc hủy bớt lịch trước khi đặt thêm.")

                // 3) bác sĩ có thực hiện dịch vụ; chốt đơn giá lúc đặt
                val price = tx.query(
                    """SELECT d.DonGia FROM dbo.DichVu d JOIN dbo.DichVuBacSi x ON x.MaDichVu = d.MaDichVu
                       WHERE d.MaDichVu = ? AND x.MaBacSi = ? AND d.DangHoatDong = 1 AND x.DangHoatDong = 1""",
                    serviceId, slot.doctorId) { it.getBigDecimal(1) }.firstOrNull()
                    ?: return@transaction BookingResult.NotAllowed("Bác sĩ này không thực hiện dịch vụ đã chọn.")

                // 4) ghi lịch (unique index sẽ ném lỗi nếu khung giờ vừa bị người khác đặt)
                val id = Ids.next("LK")
                val qr = Ids.randomBytes(32)
                tx.execute(
                    """INSERT dbo.LichKham (MaLichKham, MaHoSoThaiKy, MaKhungGio, MaBacSi, MaDichVu, LyDo, DonGiaLucDat,
                                            TrangThai, ChiemCho, MaBamQR, MaNguoiTao, KenhDat)
                       VALUES (?,?,?,?,?,?,?,'BOOKED',1,?,?,?)""",
                    id, profileId, slotId, slot.doctorId, serviceId, reason?.trim()?.ifEmpty { null }, price, qr, actorId, channel
                )
                tx.execute(
                    """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioMoi, TrangThaiMoi, MaNguoiThayDoi)
                       VALUES (?,?,'CREATE',?,'BOOKED',?)""",
                    Ids.next("LS"), id, slotId, actorId
                )
                nhatKy.logIn(tx, actorId, "LichKham", id, "CREATE", newData = mapOf("khung_gio" to slotId, "dich_vu" to serviceId, "kenh" to channel))
                thongBao.createIn(
                    tx, patientId, ThongBaoType.APPOINTMENT, "Đặt lịch thành công",
                    "Lịch khám lúc ${TimeUtil.formatDateTime(slot.startUtc)} đã được xác nhận.",
                    dedupKey = "LK-CONFIRM-$id", lichKhamId = id
                )
                BookingResult.Success(id, Ids.toHex(qr))
            }
        } catch (e: DbException) {
            if (e.kind == DbException.Kind.DUPLICATE) BookingResult.SlotTaken else throw e
        }
    }

    // ------------------------------------------------------------------ xem lịch

    private val selectAppointment = """
        SELECT l.MaLichKham, l.MaHoSoThaiKy, h.TenHoSo, l.MaKhungGio, l.MaBacSi, nd.HoTen AS TenBacSi, ck.Ten AS ChuyenKhoa,
               b.PhongKham, l.MaDichVu, dv.Ten AS TenDichVu, l.DonGiaLucDat, dv.ThoiLuongPhut, l.LyDo, l.TrangThai,
               l.MaBamQR, k.ThoiDiemBatDau, k.ThoiDiemKetThuc, q.SoThuTu,
               (SELECT MAX(q2.SoThuTu) FROM dbo.HangDoiKham q2
                 WHERE q2.MaBacSi = l.MaBacSi AND q2.NgayXepHang = q.NgayXepHang AND q2.TrangThai = 'IN_PROGRESS') AS DangKham
        FROM dbo.LichKham l
        JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
        JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
        JOIN dbo.BacSi b ON b.MaBacSi = l.MaBacSi
        JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = l.MaBacSi
        LEFT JOIN dbo.ChuyenKhoa ck ON ck.MaChuyenKhoa = b.MaChuyenKhoa
        JOIN dbo.DichVu dv ON dv.MaDichVu = l.MaDichVu
        LEFT JOIN dbo.HangDoiKham q ON q.MaLichKham = l.MaLichKham
    """

    private fun java.sql.ResultSet.toAppointment() = Appointment(
        id = getString("MaLichKham"), profileId = getString("MaHoSoThaiKy"),
        profileName = getString("TenHoSo") ?: ("Hồ sơ " + getString("MaHoSoThaiKy")),
        slotId = getString("MaKhungGio"), doctorId = getString("MaBacSi"), doctorName = getString("TenBacSi"),
        specialty = getString("ChuyenKhoa"), room = getString("PhongKham"),
        serviceId = getString("MaDichVu"), serviceName = getString("TenDichVu"),
        price = getBigDecimal("DonGiaLucDat").toLong(), durationMin = getInt("ThoiLuongPhut"),
        reason = getString("LyDo"), status = parse<LichKhamStatus>(getString("TrangThai")),
        qrToken = getBytes("MaBamQR")?.let { Ids.toHex(it) },
        startUtc = getUtcMillis("ThoiDiemBatDau") ?: 0L, endUtc = getUtcMillis("ThoiDiemKetThuc") ?: 0L,
        queueNo = getInt("SoThuTu").let { if (wasNull()) null else it },
        servingNo = getInt("DangKham").let { if (wasNull()) null else it },
    )

    /**
     * Lịch sắp tới và hôm nay của bệnh nhân (chưa hủy, chưa hoàn tất), sớm nhất trước.
     * Chỉ lịch của hồ sơ thuộc bệnh nhân đăng nhập.
     */
    suspend fun upcoming(patientId: String): List<Appointment> = DbHelper.query(
        selectAppointment + """
        WHERE h.MaBenhNhan = ? AND l.TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS') AND k.ThoiDiemBatDau >= ?
        ORDER BY k.ThoiDiemBatDau""",
        patientId, Timestamp(TimeUtil.startOfTodayVn())
    ) { it.toAppointment() }

    suspend fun get(patientId: String, id: String): Appointment? = DbHelper.queryOne(
        selectAppointment + " WHERE h.MaBenhNhan = ? AND l.MaLichKham = ?", patientId, id
    ) { it.toAppointment() }

    // ------------------------------------------------------------------ dời / hủy

    suspend fun reschedule(patientId: String, appointmentId: String, newSlotId: String): ChangeResult {
        val rules = cauHinh.bookingRules()
        return try {
            DbHelper.transaction { tx ->
                tx.lock("DATLICH:$patientId")
                val cur = tx.query(
                    """SELECT l.MaKhungGio, l.TrangThai, k.ThoiDiemBatDau
                       FROM dbo.LichKham l JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
                       JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
                       WHERE l.MaLichKham = ? AND h.MaBenhNhan = ?""", appointmentId, patientId
                ) { Triple(it.getString(1), it.getString(2), it.getUtcMillis("ThoiDiemBatDau") ?: 0L) }.firstOrNull()
                    ?: return@transaction ChangeResult.NotAllowed("Không tìm thấy lịch khám.")
                if (cur.second != "BOOKED") return@transaction ChangeResult.NotAllowed("Lịch này không còn dời được.")
                if (cur.third - System.currentTimeMillis() < rules.rescheduleBeforeHours * 3_600_000L)
                    return@transaction ChangeResult.NotAllowed("Chỉ dời được trước giờ khám ${rules.rescheduleBeforeHours} giờ.")

                val slot = tx.query("SELECT MaBacSi, ThoiDiemBatDau, BiKhoa FROM dbo.KhungGioKham WHERE MaKhungGio = ?", newSlotId) {
                    Triple(it.getString("MaBacSi"), it.getUtcMillis("ThoiDiemBatDau") ?: 0L, it.getBoolean("BiKhoa"))
                }.firstOrNull() ?: return@transaction ChangeResult.NotAllowed("Khung giờ mới không tồn tại.")
                if (slot.third) return@transaction ChangeResult.NotAllowed("Khung giờ mới đã bị khóa.")
                if (slot.second < System.currentTimeMillis() + rules.minBookingHours * 3_600_000L)
                    return@transaction ChangeResult.NotAllowed("Khung giờ mới quá sát giờ khám.")
                val newEnd = tx.query("SELECT ThoiDiemKetThuc FROM dbo.KhungGioKham WHERE MaKhungGio = ?", newSlotId) { it.getUtcMillis("ThoiDiemKetThuc") ?: 0L }.first()
                val clash = tx.query(
                    """SELECT COUNT(*) FROM dbo.LichKham l JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
                       WHERE h.MaBenhNhan = ? AND l.MaLichKham <> ? AND l.TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS') AND k.ThoiDiemBatDau < ? AND k.ThoiDiemKetThuc > ?""",
                    patientId, appointmentId, java.sql.Timestamp(newEnd), java.sql.Timestamp(slot.second)) { it.getInt(1) }.first()
                if (clash > 0) return@transaction ChangeResult.NotAllowed("Khung giờ mới trùng với một lịch khám khác của mẹ.")

                // đổi cả khung giờ và bác sĩ; khóa ngoại (MaBacSi, MaDichVu) bảo đảm bác sĩ mới có thực hiện dịch vụ này
                tx.execute("UPDATE dbo.LichKham SET MaKhungGio = ?, MaBacSi = ? WHERE MaLichKham = ?", newSlotId, slot.first, appointmentId)
                tx.execute(
                    """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioCu, MaKhungGioMoi, TrangThaiCu, TrangThaiMoi, MaNguoiThayDoi)
                       VALUES (?,?,'RESCHEDULE',?,?,'BOOKED','BOOKED',?)""",
                    Ids.next("LS"), appointmentId, cur.first, newSlotId, patientId
                )
                nhatKy.logIn(tx, patientId, "LichKham", appointmentId, "RESCHEDULE",
                    oldData = mapOf("khung_gio" to cur.first), newData = mapOf("khung_gio" to newSlotId))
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

    suspend fun cancel(patientId: String, appointmentId: String, reason: String): ChangeResult {
        if (reason.isBlank()) return ChangeResult.NotAllowed("Vui lòng nhập lý do hủy.")
        val rules = cauHinh.bookingRules()
        return DbHelper.transaction { tx ->
            val cur = tx.query(
                """SELECT l.TrangThai, l.MaKhungGio, k.ThoiDiemBatDau
                   FROM dbo.LichKham l JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
                   JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
                   WHERE l.MaLichKham = ? AND h.MaBenhNhan = ?""", appointmentId, patientId
            ) { Triple(it.getString(1), it.getString(2), it.getUtcMillis("ThoiDiemBatDau") ?: 0L) }.firstOrNull()
                ?: return@transaction ChangeResult.NotAllowed("Không tìm thấy lịch khám.")
            if (cur.first != "BOOKED") return@transaction ChangeResult.NotAllowed("Lịch đã check-in hoặc không còn hủy được.")
            if (cur.third - System.currentTimeMillis() < rules.cancelBeforeHours * 3_600_000L)
                return@transaction ChangeResult.NotAllowed("Chỉ hủy được trước giờ khám ${rules.cancelBeforeHours} giờ.")

            // hủy: nhả chỗ (ChiemCho = 0) để người khác đặt được; giữ nguyên lịch sử
            tx.execute(
                """UPDATE dbo.LichKham SET TrangThai = 'CANCELLED', ChiemCho = 0, MaNguoiHuy = ?, ThoiDiemHuy = SYSUTCDATETIME(), LyDoHuy = ?
                   WHERE MaLichKham = ?""", patientId, reason.trim(), appointmentId
            )
            tx.execute(
                """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioCu, TrangThaiCu, TrangThaiMoi, LyDo, MaNguoiThayDoi)
                   VALUES (?,?,'CANCEL',?,'BOOKED','CANCELLED',?,?)""",
                Ids.next("LS"), appointmentId, cur.second, reason.trim(), patientId
            )
            nhatKy.logIn(tx, patientId, "LichKham", appointmentId, "CANCEL", reason = reason.trim())
            ChangeResult.Success
        }
    }
}
