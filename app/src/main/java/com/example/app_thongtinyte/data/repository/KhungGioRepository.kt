package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.Slot
import java.sql.Timestamp

/** Chủ sở hữu KhungGioKham (khung giờ làm việc của bác sĩ). Hiện chỉ đọc; QTV07 sinh khung giờ ở GĐ 1 sau. */
class KhungGioRepository {

    /**
     * Khung giờ của [doctorId] trong khoảng [fromUtc, toUtc), kèm cờ còn trống.
     * "Trống" = chưa khóa (BiKhoa = 0) và chưa có lịch nào đang chiếm chỗ (LichKham.ChiemCho = 1).
     * Khung hết chỗ vẫn trả về với available = false để màn hình hiển thị là đã khóa.
     */
    suspend fun slots(doctorId: String, fromUtc: Long, toUtc: Long): List<Slot> = DbHelper.query(
        """SELECT k.MaKhungGio, k.MaBacSi, k.ThoiDiemBatDau, k.ThoiDiemKetThuc,
                  CASE WHEN k.BiKhoa = 0 AND NOT EXISTS
                       (SELECT 1 FROM dbo.LichKham l WHERE l.MaKhungGio = k.MaKhungGio AND l.ChiemCho = 1)
                       THEN 1 ELSE 0 END AS Trong
           FROM dbo.KhungGioKham k
           WHERE k.MaBacSi = ? AND k.ThoiDiemBatDau >= ? AND k.ThoiDiemBatDau < ?
           ORDER BY k.ThoiDiemBatDau""",
        doctorId, Timestamp(fromUtc), Timestamp(toUtc)
    ) { rs ->
        Slot(rs.getString("MaKhungGio"), rs.getString("MaBacSi"),
            rs.getUtcMillis("ThoiDiemBatDau") ?: 0L, rs.getUtcMillis("ThoiDiemKetThuc") ?: 0L,
            rs.getInt("Trong") == 1)
    }
}
