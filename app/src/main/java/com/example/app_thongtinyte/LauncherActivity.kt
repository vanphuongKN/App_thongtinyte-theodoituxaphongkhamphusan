package com.example.app_thongtinyte

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.RoleRouter
import com.example.app_thongtinyte.feature.auth.LoginActivity

/** Cua vao cua ung dung: da dang nhap thi vao dung vai tro cua tai khoan, chua thi vao man dang nhap chung. */
class LauncherActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val role = SessionManager.get(this).current()?.role
        if (role != null) RoleRouter.open(this, role)
        else { startActivity(Intent(this, LoginActivity::class.java)); finish() }
    }
}
