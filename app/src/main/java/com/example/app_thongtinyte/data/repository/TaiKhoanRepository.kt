package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.AccountStatus
import com.example.app_thongtinyte.core.model.parse
import com.example.app_thongtinyte.core.session.Role
import com.example.app_thongtinyte.data.model.StaffAccount

/**
 * Chủ sở hữu NguoiDung / BenhNhan / BacSi (ghi). AuthRepository chỉ đăng nhập.
 * Hiện có: đọc danh sách nhân sự cho QTV04; cấp/sửa/khóa tài khoản sẽ thêm ở GĐ 3.
 */
class TaiKhoanRepository {

    /** Nhân sự (bác sĩ, lễ tân, quản trị), tìm theo họ tên hoặc số điện thoại. Không bao giờ trả về mật khẩu. */
    suspend fun listStaff(query: String = ""): List<StaffAccount> {
        val like = "%" + query.trim() + "%"                       // theo họ tên
        val likePhone = "%" + query.replace(" ", "") + "%"        // theo SĐT (bỏ khoảng trắng người dùng gõ)
        return DbHelper.query(
            """SELECT MaNguoiDung, HoTen, VaiTro, SoDienThoai, ThuDienTu, TrangThai
               FROM dbo.NguoiDung
               WHERE VaiTro IN ('DOCTOR','RECEPTION','ADMIN') AND (HoTen LIKE ? OR SoDienThoai LIKE ?)
               ORDER BY CASE VaiTro WHEN 'ADMIN' THEN 0 WHEN 'DOCTOR' THEN 1 ELSE 2 END, HoTen""",
            like, likePhone
        ) { rs ->
            StaffAccount(
                rs.getString("MaNguoiDung"), rs.getString("HoTen"), Role.from(rs.getString("VaiTro")),
                rs.getString("SoDienThoai"), rs.getString("ThuDienTu"), parse<AccountStatus>(rs.getString("TrangThai"))
            )
        }
    }
}
