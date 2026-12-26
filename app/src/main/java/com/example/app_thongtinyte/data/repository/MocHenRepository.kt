package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.FollowUpStatusPolicy
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getEpochDay

/** Loại lịch hẹn theo dõi thai kỳ. */
enum class MocKind(val code: String, val label: String) {
    ULTRASOUND("ULTRASOUND", "Siêu âm"), LAB("LAB", "Xét nghiệm"), VACCINE("VACCINE", "Tiêm chủng");
    companion object { fun of(code: String) = entries.firstOrNull { it.code == code } ?: LAB }
}

/** Một lịch hẹn siêu âm / xét nghiệm / tiêm chủng. [day] là ngày hẹn (epoch-day, giờ VN). */
data class Moc(
    val id: String, val profileId: String, val kind: MocKind, val title: String, val day: Long, val note: String?,
    val status: String, val createdByDoctor: Boolean, val reminderOn: Boolean, val patientName: String = "",
) {
    val isOpen get() = status == "PENDING"
    val statusLabel get() = when (status) { "PENDING" -> "Sắp tới"; "DONE" -> "Đã thực hiện"; else -> "Đã hủy" }
    /** Số ngày còn lại tính từ [today] (âm = quá hạn). */
    fun daysLeft(today: Long = DateUtil.todayVn()) = day - today
}

sealed interface MocResult {
    data class Done(val moc: Moc) : MocResult
    data class NotAllowed(val message: String) : MocResult
}

/** Chủ sở hữu MocHen. Bệnh nhân chỉ thao tác hồ sơ của mình; bác sĩ chỉ hồ sơ đang phụ trách. Không xóa cứng. */
class MocHenRepository(
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
) {
    private val select = """SELECT m.MaMoc, m.MaHoSoThaiKy, m.Loai, m.TieuDe, m.NgayHen, m.GhiChu, m.TrangThai, m.VaiTroTao, m.DaBatNhac, n.HoTen
        FROM dbo.MocHen m JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = m.MaHoSoThaiKy JOIN dbo.NguoiDung n ON n.MaNguoiDung = h.MaBenhNhan"""

    private fun java.sql.ResultSet.toMoc() = Moc(
        getString(1), getString(2), MocKind.of(getString(3)), getString(4), getEpochDay("NgayHen") ?: 0L, getString(6),
        getString(7), getString(8) == "DOCTOR", getBoolean(9), getString(10),
    )

    private val order = "ORDER BY CASE m.TrangThai WHEN 'PENDING' THEN 0 WHEN 'DONE' THEN 1 ELSE 2 END, CASE WHEN m.TrangThai = 'PENDING' THEN m.NgayHen END ASC, m.NgayHen DESC"

    /** Điều kiện quyền trên hồ sơ `h`: bệnh nhân sở hữu, hoặc bác sĩ đang được phân công. */
    private fun access(role: Role) = when (role) {
        Role.PATIENT -> "h.MaBenhNhan = ?"
        Role.DOCTOR -> "EXISTS (SELECT 1 FROM dbo.PhanCongBacSi p WHERE p.MaHoSoThaiKy = h.MaHoSoThaiKy AND p.MaBacSi = ? AND p.ThoiDiemKetThuc IS NULL)"
    }

    enum class Role { PATIENT, DOCTOR }

    /** Mọi lịch hẹn của bệnh nhân (qua các hồ sơ thai kỳ). */
    suspend fun forPatient(patientId: String): List<Moc> =
        DbHelper.query("$select WHERE h.MaBenhNhan = ? $order", patientId) { it.toMoc() }

    /** Lịch hẹn của một hồ sơ, theo quyền của người xem. */
    suspend fun forProfile(actorId: String, role: Role, profileId: String): List<Moc> =
        DbHelper.query("$select WHERE m.MaHoSoThaiKy = ? AND ${access(role)} $order", profileId, actorId) { it.toMoc() }

    /** Hồ sơ thai kỳ gần nhất còn hoạt động của bệnh nhân (để gắn lịch hẹn mới). */
    suspend fun latestProfile(patientId: String): String? = DbHelper.queryOne(
        "SELECT TOP 1 MaHoSoThaiKy FROM dbo.HoSoThaiKy WHERE MaBenhNhan = ? AND TrangThai = 'ACTIVE' ORDER BY ThoiDiemTao DESC", patientId
    ) { it.getString(1) }

    suspend fun add(actorId: String, role: Role, profileId: String, kind: MocKind, title: String, day: Long, note: String?): MocResult {
        if (title.isBlank()) return MocResult.NotAllowed("Nhập tên lịch hẹn.")
        if (day < DateUtil.todayVn()) return MocResult.NotAllowed("Ngày hẹn phải từ hôm nay trở đi.")
        return DbHelper.transaction { tx ->
            val patient = tx.query("SELECT h.MaBenhNhan FROM dbo.HoSoThaiKy h WHERE h.MaHoSoThaiKy = ? AND ${access(role)}", profileId, actorId) { it.getString(1) }
                .firstOrNull() ?: return@transaction MocResult.NotAllowed("Bạn không có quyền với hồ sơ này.")
            val id = Ids.next("MH")
            tx.execute(
                """INSERT dbo.MocHen (MaMoc, MaHoSoThaiKy, Loai, TieuDe, NgayHen, GhiChu, VaiTroTao, MaNguoiTao)
                   VALUES (?, ?, ?, ?, CAST(? AS DATE), ?, ?, ?)""",
                id, profileId, kind.code, title.trim().take(150), DateUtil.formatIso(day), note?.trim()?.takeIf { it.isNotEmpty() }?.take(500), role.name, actorId
            )
            if (role == Role.DOCTOR)
                thongBao.createIn(tx, patient, ThongBaoType.APPOINTMENT, "Lịch hẹn mới: ${kind.label.lowercase()}", "${title.trim().take(80)} · ${DateUtil.formatDmy(day)}", dedupKey = "MH-NEW-$id")
            MocResult.Done(tx.query("$select WHERE m.MaMoc = ?", id) { it.toMoc() }.first())
        }
    }

    /**
     * Đổi trạng thái lịch hẹn theo dõi: DONE (đã thực hiện) hoặc CANCELLED (hủy).
     * Chỉ cập nhật cột trạng thái của MocHen; không thay đổi kết luận chuyên môn (BenhAn) hay chỉ số y tế (ChiSoThaiKy).
     */
    suspend fun setStatus(actorId: String, role: Role, id: String, status: String): MocResult {
        FollowUpStatusPolicy.validateScope("MocHen")?.let { return MocResult.NotAllowed(it) }
        if (status != "DONE" && status != "CANCELLED") return MocResult.NotAllowed("Trạng thái lịch hẹn không hợp lệ.")
        return DbHelper.transaction { tx ->
            val current = tx.query(
                """SELECT m.TrangThai FROM dbo.MocHen m JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = m.MaHoSoThaiKy
                   WHERE m.MaMoc = ? AND ${access(role)}""", id, actorId
            ) { it.getString(1) }.firstOrNull()
                ?: return@transaction MocResult.NotAllowed("Không thể cập nhật lịch hẹn này (không tồn tại hoặc không thuộc quyền của bạn).")
            FollowUpStatusPolicy.validateMocTransition(current, status)?.let { return@transaction MocResult.NotAllowed(it) }
            val n = if (status == "DONE") {
                tx.execute("UPDATE dbo.MocHen SET TrangThai = 'DONE', ThoiDiemHoanTat = SYSUTCDATETIME() WHERE MaMoc = ? AND TrangThai = 'PENDING'", id)
            } else {
                tx.execute("UPDATE dbo.MocHen SET TrangThai = 'CANCELLED' WHERE MaMoc = ? AND TrangThai = 'PENDING'", id)
            }
            if (n == 0) return@transaction MocResult.NotAllowed("Không thể cập nhật lịch hẹn này (đã được xử lý trước đó).")
            nhatKy.logIn(tx, actorId, "MocHen", id, "STATUS_CHANGE", oldData = mapOf("trang_thai" to current), newData = mapOf("trang_thai" to status))
            MocResult.Done(tx.query("$select WHERE m.MaMoc = ?", id) { it.toMoc() }.first())
        }
    }

    suspend fun setReminder(actorId: String, role: Role, id: String, on: Boolean): Boolean = DbHelper.execute(
        """UPDATE dbo.MocHen m SET DaBatNhac = ? FROM dbo.HoSoThaiKy h
           WHERE h.MaHoSoThaiKy = m.MaHoSoThaiKy AND m.MaMoc = ? AND ${access(role)}""", on, id, actorId
    ) > 0
}
