package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.NhatKy
import org.json.JSONObject
import java.sql.Timestamp

/**
 * Chủ sở hữu bảng NhatKyHeThong (nhật ký hoạt động, QTV13 và QTV02).
 *
 * QUY TẮC: nhật ký mà ADMIN đọc được TUYỆT ĐỐI không chứa mật khẩu, token, hay nội dung chuyên môn
 * (chẩn đoán, đơn thuốc, tin nhắn). Chỉ ghi mã đối tượng, hành động, lý do, và các trường nghiệp vụ không nhạy cảm.
 */
class NhatKyRepository {

    /** Ghi một dòng nhật ký (hàm độc lập, tự mở kết nối). */
    suspend fun log(
        actorId: String?, objectName: String, objectId: String, action: String,
        reason: String? = null, oldData: Map<String, Any?>? = null, newData: Map<String, Any?>? = null,
    ) {
        DbHelper.execute(INSERT_SQL, *params(actorId, objectName, objectId, action, reason, oldData, newData))
    }

    /** Ghi nhật ký BÊN TRONG một transaction – cùng thành công/cùng hủy với thao tác nghiệp vụ. */
    fun logIn(
        tx: DbHelper.Tx, actorId: String?, objectName: String, objectId: String, action: String,
        reason: String? = null, oldData: Map<String, Any?>? = null, newData: Map<String, Any?>? = null,
    ) {
        tx.execute(INSERT_SQL, *params(actorId, objectName, objectId, action, reason, oldData, newData))
    }

    /** Nhật ký mới nhất, lọc theo người thao tác (tên) hoặc mã đối tượng. */
    suspend fun recent(limit: Int = 50, filter: String? = null): List<NhatKy> {
        val like = "%" + (filter?.trim().orEmpty()) + "%"
        return DbHelper.query(
            """SELECT TOP ($limit) k.MaNhatKy, k.MaNguoiThucHien, n.HoTen, k.TenDoiTuong, k.MaDoiTuong,
                      k.HanhDong, k.LyDo, k.ThoiDiemTao
               FROM dbo.NhatKyHeThong k
               LEFT JOIN dbo.NguoiDung n ON n.MaNguoiDung = k.MaNguoiThucHien
               WHERE (? = '%%' OR n.HoTen LIKE ? OR k.MaDoiTuong LIKE ? OR k.TenDoiTuong LIKE ? OR k.HanhDong LIKE ?)
               ORDER BY k.ThoiDiemTao DESC""",
            like, like, like, like, like
        ) { rs ->
            NhatKy(
                rs.getString("MaNhatKy"), rs.getString("MaNguoiThucHien"), rs.getString("HoTen"),
                rs.getString("TenDoiTuong"), rs.getString("MaDoiTuong"), rs.getString("HanhDong"),
                rs.getString("LyDo"), rs.getUtcMillis("ThoiDiemTao") ?: 0L
            )
        }
    }

    private fun params(
        actorId: String?, objectName: String, objectId: String, action: String,
        reason: String?, oldData: Map<String, Any?>?, newData: Map<String, Any?>?,
    ): Array<Any?> = arrayOf(
        Ids.next("NK"), actorId, objectName, objectId, action, reason,
        oldData?.let { JSONObject(it).toString() }, newData?.let { JSONObject(it).toString() },
        Timestamp(System.currentTimeMillis())
    )

    private companion object {
        const val INSERT_SQL =
            """INSERT dbo.NhatKyHeThong
               (MaNhatKy, MaNguoiThucHien, TenDoiTuong, MaDoiTuong, HanhDong, LyDo, DuLieuCu, DuLieuMoi, ThoiDiemTao)
               VALUES (?,?,?,?,?,?,?,?,?)"""
    }
}
