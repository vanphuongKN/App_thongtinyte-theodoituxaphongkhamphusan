package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.getUtcMillis

/** Lịch cần liên hệ vì khung giờ bị khóa (QTV07 → LT13). Chỉ thông tin hành chính. */
data class ContactItem(
    val id: String, val appointmentId: String, val patientName: String, val phone: String, val doctorName: String,
    val startUtc: Long, val reason: String, val status: String, val channel: String?, val result: String?,
) { val appointmentCode: String get() = "CK" + appointmentId.takeLast(5) }

/** Lễ tân liên hệ bệnh nhân có lịch bị ảnh hưởng, rồi dời lịch ở LT04; lịch cũ được giữ cho đến khi bệnh nhân đồng ý đổi. */
class LienHeRepository(private val nhatKy: NhatKyRepository = NhatKyRepository()) {
    companion object { val CHANNELS = listOf("PHONE" to "Gọi điện", "SMS" to "Tin nhắn", "IN_PERSON" to "Trực tiếp", "OTHER" to "Khác") }

    suspend fun list(onlyPending: Boolean): List<ContactItem> = DbHelper.query(
        """SELECT c.MaLienHe, c.MaLichKham, nd.HoTen, nd.SoDienThoai, bs.HoTen, k.ThoiDiemBatDau, c.LyDo, c.TrangThai, c.KenhLienHe, c.KetQuaLienHe
           FROM dbo.LienHeLichKham c JOIN dbo.LichKham l ON l.MaLichKham = c.MaLichKham JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
           JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan JOIN dbo.NguoiDung bs ON bs.MaNguoiDung = l.MaBacSi
           WHERE (? = 0 OR c.TrangThai = 'PENDING') ORDER BY CASE c.TrangThai WHEN 'PENDING' THEN 0 ELSE 1 END, k.ThoiDiemBatDau""", if (onlyPending) 1 else 0
    ) { ContactItem(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getUtcMillis("ThoiDiemBatDau") ?: 0L, it.getString(7), it.getString(8), it.getString(9), it.getString(10)) }

    /** Ghi nhận đã liên hệ: kênh và kết quả bắt buộc. */
    suspend fun complete(staffId: String, id: String, channel: String, result: String): ChangeResult {
        if (channel !in CHANNELS.map { it.first }) return ChangeResult.NotAllowed("Chọn kênh liên hệ.")
        if (result.isBlank()) return ChangeResult.NotAllowed("Nhập kết quả liên hệ.")
        return DbHelper.transaction { tx ->
            val n = tx.execute(
                "UPDATE dbo.LienHeLichKham SET TrangThai = 'DONE', KenhLienHe = ?, KetQuaLienHe = ?, MaNguoiLienHe = ?, ThoiDiemLienHe = SYSUTCDATETIME() WHERE MaLienHe = ? AND TrangThai = 'PENDING'",
                channel, result.trim().take(500), staffId, id
            )
            if (n == 0) return@transaction ChangeResult.NotAllowed("Mục này đã được xử lý hoặc không tồn tại.")
            nhatKy.logIn(tx, staffId, "LienHeLichKham", id, "CONTACT_DONE", reason = result.trim().take(500), newData = mapOf("kenh" to channel))
            ChangeResult.Success
        }
    }
}
