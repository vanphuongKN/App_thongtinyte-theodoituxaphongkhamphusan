package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getEpochDay
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.CaseFile

/** Kết quả khám ĐÃ XÁC NHẬN nhìn từ bệnh nhân (BN09). Bản nháp không bao giờ lộ ra. */
data class PatientResult(
    val appointmentId: String, val doctorName: String, val startUtc: Long, val signedUtc: Long?, val version: Int,
    val symptoms: String?, val findings: String?, val conclusion: String, val advice: String?, val followUpDay: Long?,
    val adjustReason: String?, val files: List<CaseFile>,
) { val code: String get() = "CK" + appointmentId.takeLast(5) }

/** Ca khám đã diễn ra nhưng bác sĩ chưa xác nhận kết quả. */
data class PendingResult(val appointmentId: String, val startUtc: Long) { val code: String get() = "CK" + appointmentId.takeLast(5) }

data class PatientResults(val results: List<PatientResult>, val pending: List<PendingResult>)

/** Một thuốc trong đơn đã phát hành, kèm giờ nhắc uống đã bật (HH:mm). */
data class PatientRxItem(
    val itemId: String, val name: String, val strength: String, val dose: String, val instructions: String,
    val startDay: Long, val endDay: Long, val timesPerDay: Int?, val reminders: List<String>,
) {
    fun activeOn(day: Long) = day in startDay..endDay
    /** Giờ nhắc mặc định theo số lần uống mỗi ngày. */
    val defaultTimes: List<String> get() = when (timesPerDay ?: 1) {
        1 -> listOf("08:00"); 2 -> listOf("08:00", "20:00"); 3 -> listOf("07:00", "13:00", "20:00")
        else -> listOf("06:00", "12:00", "18:00", "22:00")
    }
}

data class PatientRx(
    val id: String, val appointmentId: String, val version: Int, val issuedUtc: Long?, val doctorName: String,
    val adjustReason: String?, val items: List<PatientRxItem>,
) {
    val code: String get() = if (id.startsWith("DT-")) "DT-" + id.removePrefix("DT-").takeLast(5) else "DT" + id.takeLast(5)
    fun isCurrent(today: Long) = items.any { it.endDay >= today }
}

/**
 * Phần "kết quả sau khám" của BỆNH NHÂN: chỉ đọc dữ liệu thuộc hồ sơ thai kỳ của chính họ, chỉ bản đã xác nhận
 * (bệnh án SIGNED, đơn ISSUED, tệp được bác sĩ cho phép xem), và quản lý giờ nhắc uống thuốc của mình.
 */
class KetQuaBenhNhanRepository(private val nhatKy: NhatKyRepository = NhatKyRepository()) {

    suspend fun results(patientId: String, profileId: String): PatientResults {
        val signed = DbHelper.query(
            """SELECT b.MaBenhAn, l.MaLichKham, nd.HoTen, k.ThoiDiemBatDau, b.ThoiDiemKy, b.SoPhienBan, b.TrieuChung, b.KetQuaKham,
                      b.KetLuan, b.LoiKhuyen, b.NgayHenTaiKham, b.LyDoDieuChinh
               FROM dbo.BenhAn b
               JOIN dbo.LichKham l ON l.MaLichKham = b.MaLichKham
               JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
               JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
               JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = l.MaBacSi
               WHERE h.MaBenhNhan = ? AND h.MaHoSoThaiKy = ? AND b.TrangThai = 'SIGNED'
               ORDER BY k.ThoiDiemBatDau DESC""", patientId, profileId
        ) { arrayOf<Any?>(it.getString(1), it.getString(2), it.getString(3), it.getUtcMillis("ThoiDiemBatDau"), it.getUtcMillis("ThoiDiemKy"),
            it.getInt(6), it.getString(7), it.getString(8), it.getString(9), it.getString(10), it.getEpochDay("NgayHenTaiKham"), it.getString(12)) }

        val results = signed.map { r ->
            val files = DbHelper.query(
                """SELECT t.MaTep, t.TenTep, t.KieuNoiDungTep, t.DungLuongByte, t.ChoPhepBenhNhanXem, t.ThoiDiemTaiLen
                   FROM dbo.TepDinhKem t JOIN dbo.BenhAn b ON b.MaBenhAn = t.MaBenhAn
                   WHERE b.MaLichKham = ? AND t.ChoPhepBenhNhanXem = 1 ORDER BY t.ThoiDiemTaiLen""", r[1] as String
            ) { CaseFile(it.getString(1), it.getString(2), it.getString(3), it.getLong(4), true, it.getUtcMillis("ThoiDiemTaiLen") ?: 0L) }
            PatientResult(r[1] as String, r[2] as String, r[3] as Long, r[4] as Long?, r[5] as Int, r[6] as String?, r[7] as String?,
                (r[8] as String?).orEmpty(), r[9] as String?, r[10] as Long?, r[11] as String?, files)
        }
        val pending = DbHelper.query(
            """SELECT l.MaLichKham, k.ThoiDiemBatDau FROM dbo.LichKham l
               JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
               WHERE h.MaBenhNhan = ? AND h.MaHoSoThaiKy = ? AND l.TrangThai IN ('IN_PROGRESS','COMPLETED')
                 AND NOT EXISTS (SELECT 1 FROM dbo.BenhAn b WHERE b.MaLichKham = l.MaLichKham AND b.TrangThai = 'SIGNED')
               ORDER BY k.ThoiDiemBatDau DESC""", patientId, profileId
        ) { PendingResult(it.getString(1), it.getUtcMillis("ThoiDiemBatDau") ?: 0L) }
        return PatientResults(results, pending)
    }

    /** Nội dung tệp (tối đa 2 MB) nếu tệp thuộc ca của chính bệnh nhân và được phép xem; ngược lại null. */
    suspend fun fileBytes(patientId: String, fileId: String): ByteArray? = DbHelper.queryOne(
        """SELECT t.NoiDung FROM dbo.TepDinhKem t JOIN dbo.BenhAn b ON b.MaBenhAn = t.MaBenhAn
           JOIN dbo.LichKham l ON l.MaLichKham = b.MaLichKham JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
           WHERE t.MaTep = ? AND t.ChoPhepBenhNhanXem = 1 AND h.MaBenhNhan = ?""", fileId, patientId
    ) { it.getBytes(1) }

    /** Các đơn ĐÃ PHÁT HÀNH (phiên bản hiện hành) của hồ sơ, mới nhất trước. */
    suspend fun prescriptions(patientId: String, profileId: String): List<PatientRx> {
        val heads = DbHelper.query(
            """SELECT d.MaDonThuoc, l.MaLichKham, d.SoPhienBan, d.ThoiDiemPhatHanh, nd.HoTen, d.LyDoDieuChinh
               FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn
               JOIN dbo.LichKham l ON l.MaLichKham = b.MaLichKham
               JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
               JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = d.MaBacSi
               WHERE h.MaBenhNhan = ? AND h.MaHoSoThaiKy = ? AND d.TrangThai = 'ISSUED'
               ORDER BY d.ThoiDiemPhatHanh DESC""", patientId, profileId
        ) { arrayOf<Any?>(it.getString(1), it.getString(2), it.getInt(3), it.getUtcMillis("ThoiDiemPhatHanh"), it.getString(5), it.getString(6)) }
        return heads.map { h ->
            val items = DbHelper.query(
                """SELECT c.MaChiTietDonThuoc, c.TenThuocLucKe, c.HamLuongLucKe, c.LieuDung, c.HuongDanSuDung, c.NgayBatDau, c.NgayKetThuc, c.SoLanMoiNgay
                   FROM dbo.ChiTietDonThuoc c WHERE c.MaDonThuoc = ? ORDER BY c.MaChiTietDonThuoc""", h[0] as String
            ) { rs ->
                val id = rs.getString(1)
                arrayOf<Any?>(id, rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getEpochDay("NgayBatDau") ?: 0L,
                    rs.getEpochDay("NgayKetThuc") ?: 0L, rs.getInt(8).let { v -> if (rs.wasNull()) null else v })
            }.map { r ->
                val times = DbHelper.query(
                    "SELECT CONVERT(VARCHAR(5), GioNhac, 108) FROM dbo.NhacUongThuoc WHERE MaChiTietDonThuoc = ? AND DaBat = 1 ORDER BY GioNhac", r[0] as String
                ) { it.getString(1) }
                PatientRxItem(r[0] as String, r[1] as String, r[2] as String, r[3] as String, r[4] as String, r[5] as Long, r[6] as Long, r[7] as Int?, times)
            }
            PatientRx(h[0] as String, h[1] as String, h[2] as Int, h[3] as Long?, h[4] as String, h[5] as String?, items)
        }
    }

    /**
     * Đặt giờ nhắc uống của một thuốc (thay toàn bộ giờ cũ; danh sách rỗng = tắt nhắc).
     * Chỉ làm được với thuốc trong đơn đã phát hành của chính bệnh nhân.
     */
    suspend fun setReminders(patientId: String, itemId: String, times: List<String>): ChangeResult {
        if (times.any { !Regex("^([01][0-9]|2[0-3]):[0-5][0-9]$").matches(it) }) return ChangeResult.NotAllowed("Giờ nhắc không hợp lệ.")
        return DbHelper.transaction { tx ->
            val ok = tx.query(
                """SELECT 1 FROM dbo.ChiTietDonThuoc c JOIN dbo.DonThuoc d ON d.MaDonThuoc = c.MaDonThuoc AND d.TrangThai = 'ISSUED'
                   JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn JOIN dbo.LichKham l ON l.MaLichKham = b.MaLichKham
                   JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
                   WHERE c.MaChiTietDonThuoc = ? AND h.MaBenhNhan = ?""", itemId, patientId
            ) { it.getInt(1) }
            if (ok.isEmpty()) return@transaction ChangeResult.NotAllowed("Không tìm thấy thuốc trong đơn của bạn.")
            tx.execute("DELETE FROM dbo.NhacUongThuoc WHERE MaChiTietDonThuoc = ?", itemId)
            times.distinct().forEach { t ->
                tx.execute("INSERT dbo.NhacUongThuoc (MaNhacThuoc, MaChiTietDonThuoc, GioNhac) VALUES (?,?,?)", Ids.next("NT"), itemId, "$t:00")
            }
            nhatKy.logIn(tx, patientId, "NhacUongThuoc", itemId, if (times.isEmpty()) "REMINDER_OFF" else "REMINDER_ON", newData = mapOf("gio" to times.joinToString(",")))
            ChangeResult.Success
        }
    }

    /** Lần uống tiếp theo (giờ VN, dạng "HH:mm") trong các thuốc còn hạn có bật nhắc, tính từ [nowMinutes] phút trong ngày. */
    fun nextReminder(items: List<PatientRxItem>, today: Long, nowMinutes: Int): String? {
        val times = items.filter { it.activeOn(today) }.flatMap { it.reminders }.distinct().sorted()
        if (times.isEmpty()) return null
        fun min(t: String) = t.substring(0, 2).toInt() * 60 + t.substring(3, 5).toInt()
        return times.firstOrNull { min(it) >= nowMinutes } ?: times.first()
    }

    @Suppress("unused") private val keepDate = DateUtil
}
