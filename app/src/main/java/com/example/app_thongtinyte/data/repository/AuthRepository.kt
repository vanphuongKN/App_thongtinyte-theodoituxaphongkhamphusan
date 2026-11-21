package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.session.Role
import com.example.app_thongtinyte.core.session.Session
import java.security.MessageDigest

sealed interface LoginResult {
    data class Success(val session: Session) : LoginResult
    data object WrongCredentials : LoginResult   // sai tài khoản hoặc mật khẩu (không tiết lộ cái nào sai)
    data object Locked : LoginResult             // tài khoản bị khóa / chưa kích hoạt
    data object WrongRole : LoginResult          // đúng tài khoản nhưng sai vai trò của màn đăng nhập
}

/**
 * Chủ sở hữu bảng NguoiDung (đăng nhập). Đăng nhập bằng SĐT hoặc email + mật khẩu băm SHA-256 (hex thường).
 * Đây cũng là Repository MẪU: chép cấu trúc này cho Repository khác (SQL ở đây, không đặt ở Fragment).
 */
class AuthRepository {

    /** @param allowedRoles các vai trò được phép dùng màn đăng nhập này (BN01: PATIENT, QTV01: ADMIN...) */
    suspend fun login(identifier: String, password: String, allowedRoles: Set<Role>): LoginResult {
        val id = identifier.trim()
        val row = DbHelper.queryOne(
            """SELECT MaNguoiDung, HoTen, VaiTro, TrangThai, MatKhauBam
               FROM dbo.NguoiDung
               WHERE SoDienThoai = ? OR ThuDienTu = ?""",
            id.replace(" ", ""), id
        ) { rs ->
            Row(rs.getString("MaNguoiDung"), rs.getString("HoTen"), rs.getString("VaiTro"),
                rs.getString("TrangThai"), rs.getString("MatKhauBam"))
        } ?: return LoginResult.WrongCredentials

        // So sánh băm; tài khoản chưa có mật khẩu (INACTIVE, lễ tân tạo hộ) không đăng nhập được.
        val hash = row.hash
        if (hash == null || !hash.equals(sha256Hex(password), ignoreCase = true)) return LoginResult.WrongCredentials
        if (row.status != "ACTIVE") return LoginResult.Locked
        val role = Role.from(row.role) ?: return LoginResult.WrongCredentials
        if (role !in allowedRoles) return LoginResult.WrongRole
        return LoginResult.Success(Session(row.id, row.name, role))
    }

    private class Row(val id: String, val name: String, val role: String, val status: String, val hash: String?)

    companion object {
        fun sha256Hex(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
