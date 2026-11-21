package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.model.parse
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.ThongBao
import java.sql.Timestamp

/**
 * Chủ sở hữu bảng ThongBao. Thông báo hiển thị trong ứng dụng (và là nguồn cho nhắc lịch/nhắc thuốc).
 * Nội dung KHÔNG được chứa thông tin bệnh án nhạy cảm (có thể hiện trên màn hình khóa).
 */
class ThongBaoRepository {

    /**
     * Tạo thông báo, **idempotent** theo [dedupKey] (cột KhoaChongTrung UNIQUE): gọi lại cùng khóa không tạo trùng.
     * @return true nếu vừa tạo mới, false nếu đã tồn tại.
     */
    suspend fun create(
        userId: String, type: ThongBaoType, title: String, body: String, dedupKey: String,
        scheduledUtc: Long = System.currentTimeMillis(),
        lichKhamId: String? = null, congViecId: String? = null, yeuCauId: String? = null,
    ): Boolean = try {
        DbHelper.execute(
            """INSERT dbo.ThongBao (MaThongBao, MaNguoiDung, LoaiThongBao, TieuDe, NoiDung, MaLichKham, MaCongViec, MaYeuCau,
                                    ThoiDiemDuKienGui, KhoaChongTrung)
               VALUES (?,?,?,?,?,?,?,?,?,?)""",
            Ids.next("TB"), userId, type.name, title, body, lichKhamId, congViecId, yeuCauId, Timestamp(scheduledUtc), dedupKey
        ) > 0
    } catch (e: DbException) {
        if (e.kind == DbException.Kind.DUPLICATE) false else throw e
    }

    /** Như [create] nhưng chạy BÊN TRONG transaction (đặt lịch + thông báo cùng thành công/cùng hủy). Khóa trùng sẽ ném lỗi. */
    fun createIn(
        tx: DbHelper.Tx, userId: String, type: ThongBaoType, title: String, body: String, dedupKey: String,
        scheduledUtc: Long = System.currentTimeMillis(),
        lichKhamId: String? = null, congViecId: String? = null, yeuCauId: String? = null,
    ) {
        tx.execute(
            """INSERT dbo.ThongBao (MaThongBao, MaNguoiDung, LoaiThongBao, TieuDe, NoiDung, MaLichKham, MaCongViec, MaYeuCau,
                                    ThoiDiemDuKienGui, KhoaChongTrung)
               VALUES (?,?,?,?,?,?,?,?,?,?)""",
            Ids.next("TB"), userId, type.name, title, body, lichKhamId, congViecId, yeuCauId, Timestamp(scheduledUtc), dedupKey
        )
    }

    /** Thông báo đến hạn của người dùng, mới nhất trước. */
    suspend fun listForUser(userId: String, limit: Int = 50): List<ThongBao> = DbHelper.query(
        """SELECT TOP ($limit) MaThongBao, MaNguoiDung, LoaiThongBao, TieuDe, NoiDung, MaLichKham, MaCongViec, MaYeuCau,
                  ThoiDiemDuKienGui, ThoiDiemDaDoc
           FROM dbo.ThongBao
           WHERE MaNguoiDung = ? AND TrangThai <> 'CANCELLED' AND ThoiDiemDuKienGui <= SYSUTCDATETIME()
           ORDER BY ThoiDiemDuKienGui DESC""",
        userId
    ) { rs ->
        ThongBao(
            rs.getString("MaThongBao"), rs.getString("MaNguoiDung"), parse<ThongBaoType>(rs.getString("LoaiThongBao")),
            rs.getString("TieuDe"), rs.getString("NoiDung"), rs.getUtcMillis("ThoiDiemDuKienGui") ?: 0L,
            rs.getUtcMillis("ThoiDiemDaDoc"), rs.getString("MaLichKham"), rs.getString("MaCongViec"), rs.getString("MaYeuCau")
        )
    }

    suspend fun unreadCount(userId: String): Int = DbHelper.queryOne(
        """SELECT COUNT(*) FROM dbo.ThongBao
           WHERE MaNguoiDung = ? AND ThoiDiemDaDoc IS NULL AND TrangThai <> 'CANCELLED' AND ThoiDiemDuKienGui <= SYSUTCDATETIME()""",
        userId
    ) { it.getInt(1) } ?: 0

    /** Đánh dấu đã đọc; điều kiện MaNguoiDung đảm bảo người dùng chỉ sửa thông báo của chính mình. */
    suspend fun markRead(id: String, userId: String): Boolean = DbHelper.execute(
        "UPDATE dbo.ThongBao SET ThoiDiemDaDoc = SYSUTCDATETIME() WHERE MaThongBao = ? AND MaNguoiDung = ? AND ThoiDiemDaDoc IS NULL",
        id, userId
    ) > 0

    suspend fun markAllRead(userId: String): Int = DbHelper.execute(
        "UPDATE dbo.ThongBao SET ThoiDiemDaDoc = SYSUTCDATETIME() WHERE MaNguoiDung = ? AND ThoiDiemDaDoc IS NULL",
        userId
    )
}
