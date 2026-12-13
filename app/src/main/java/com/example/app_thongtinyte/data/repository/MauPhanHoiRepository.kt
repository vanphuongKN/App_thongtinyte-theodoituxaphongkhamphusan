package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.Ids

data class ReplyTemplate(val id: String, val name: String, val group: String, val content: String, val active: Boolean)

/** Mẫu phản hồi hành chính (QTV10) cho lễ tân dùng ở LT12. Mẫu chỉ chứa nội dung hành chính, không chuyên môn. */
class MauPhanHoiRepository(private val nhatKy: NhatKyRepository = NhatKyRepository()) {
    suspend fun all(): List<ReplyTemplate> = DbHelper.query(
        "SELECT MaMau, Ten, Nhom, NoiDung, DangHoatDong FROM dbo.MauPhanHoi ORDER BY DangHoatDong DESC, Nhom, Ten"
    ) { ReplyTemplate(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getBoolean(5)) }

    /** Thêm (id = null) hoặc sửa mẫu; tên, nhóm và nội dung bắt buộc, nội dung tối đa 2000 ký tự, tên không trùng. */
    suspend fun save(adminId: String, id: String?, name: String, group: String, content: String): ChangeResult {
        if (name.isBlank()) return ChangeResult.NotAllowed("Nhập tên mẫu.")
        if (group.isBlank()) return ChangeResult.NotAllowed("Nhập nhóm mẫu.")
        if (content.isBlank()) return ChangeResult.NotAllowed("Nhập nội dung mẫu.")
        if (content.length > 2000) return ChangeResult.NotAllowed("Nội dung tối đa 2000 ký tự.")
        return DbHelper.transaction { tx ->
            if (tx.query("SELECT 1 FROM dbo.MauPhanHoi WHERE Ten = ? AND (? IS NULL OR MaMau <> ?)", name.trim(), id, id) { it.getInt(1) }.isNotEmpty())
                return@transaction ChangeResult.NotAllowed("Đã có mẫu trùng tên.")
            if (id == null) {
                val newId = Ids.next("MPH")
                tx.execute("INSERT dbo.MauPhanHoi (MaMau, Ten, Nhom, NoiDung, MaNguoiCapNhat) VALUES (?,?,?,?,?)", newId, name.trim().take(200), group.trim().take(100), content.trim(), adminId)
                nhatKy.logIn(tx, adminId, "MauPhanHoi", newId, "CREATE")
            } else {
                if (tx.execute("UPDATE dbo.MauPhanHoi SET Ten = ?, Nhom = ?, NoiDung = ?, MaNguoiCapNhat = ?, ThoiDiemCapNhat = SYSUTCDATETIME() WHERE MaMau = ?",
                        name.trim().take(200), group.trim().take(100), content.trim(), adminId, id) == 0) return@transaction ChangeResult.NotAllowed("Không tìm thấy mẫu.")
                nhatKy.logIn(tx, adminId, "MauPhanHoi", id, "UPDATE")
            }
            ChangeResult.Success
        }
    }

    /** Bật / tắt mẫu (không xóa để giữ lịch sử). */
    suspend fun setActive(adminId: String, id: String, active: Boolean): ChangeResult = DbHelper.transaction { tx ->
        if (tx.execute("UPDATE dbo.MauPhanHoi SET DangHoatDong = ?, MaNguoiCapNhat = ?, ThoiDiemCapNhat = SYSUTCDATETIME() WHERE MaMau = ?", active, adminId, id) == 0)
            return@transaction ChangeResult.NotAllowed("Không tìm thấy mẫu.")
        nhatKy.logIn(tx, adminId, "MauPhanHoi", id, if (active) "ENABLE" else "DISABLE")
        ChangeResult.Success
    }
}
