package com.example.app_thongtinyte.core.session

import android.content.Context
import android.content.SharedPreferences

enum class Role(val label: String) {
    PATIENT("Bệnh nhân"), DOCTOR("Bác sĩ"), RECEPTION("Lễ tân"), ADMIN("Quản trị viên");
    companion object { fun from(s: String?): Role? = values().firstOrNull { it.name == s } }
}

data class Session(val userId: String, val fullName: String, val role: Role)

/**
 * Lưu người đang đăng nhập (SharedPreferences). Mọi Repository lấy mã người dùng từ đây
 * rồi đưa vào WHERE để phân quyền dữ liệu. MaBenhNhan / MaBacSi trùng MaNguoiDung.
 */
class SessionManager private constructor(private val prefs: SharedPreferences) {

    fun save(session: Session) {
        prefs.edit()
            .putString(K_ID, session.userId)
            .putString(K_NAME, session.fullName)
            .putString(K_ROLE, session.role.name)
            .apply()
    }

    fun current(): Session? {
        val id = prefs.getString(K_ID, null) ?: return null
        val role = Role.from(prefs.getString(K_ROLE, null)) ?: return null
        return Session(id, prefs.getString(K_NAME, "").orEmpty(), role)
    }

    /** Mã người dùng, ném lỗi nếu chưa đăng nhập (dùng trong Repository). */
    fun requireUserId(): String = current()?.userId ?: error("Chưa đăng nhập")

    fun clear() = prefs.edit().clear().apply()

    companion object {
        private const val K_ID = "user_id"
        private const val K_NAME = "full_name"
        private const val K_ROLE = "role"

        @Volatile private var instance: SessionManager? = null

        fun get(context: Context): SessionManager = instance ?: synchronized(this) {
            instance ?: SessionManager(
                context.applicationContext.getSharedPreferences("antam_session", Context.MODE_PRIVATE)
            ).also { instance = it }
        }
    }
}
