package com.example.app_thongtinyte.feature.auth

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.RoleRouter
import com.example.app_thongtinyte.core.ui.ScreenHost
import com.example.app_thongtinyte.databinding.ActivityRoleBinding

/**
 * Man dang nhap CHUNG cho moi vai tro: benh nhan, le tan, bac si, quan tri vien deu dang nhap o day;
 * sau khi dang nhap app mo dung man theo vai tro cua tai khoan (phan quyen theo tai khoan).
 */
class LoginActivity : AppCompatActivity(), ScreenHost {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // da dang nhap tu truoc -> vao thang man vai tro
        SessionManager.get(this).current()?.let { RoleRouter.open(this, it.role); return }
        enableEdgeToEdge()
        val binding = ActivityRoleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.tabBar.visibility = View.GONE
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        if (savedInstanceState == null) show(LoginFragment.newInstance(LoginVariant.GENERAL), addToBackStack = false)
    }

    override fun show(fragment: Fragment, addToBackStack: Boolean) {
        supportFragmentManager.commit {
            setReorderingAllowed(true)
            replace(R.id.fragment_container, fragment)
            if (addToBackStack) addToBackStack(null)
        }
    }
}
