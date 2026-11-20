package com.example.app_thongtinyte.core.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.commit
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.databinding.ActivityRoleBinding
import com.example.app_thongtinyte.feature.auth.LoginActivity
import com.example.app_thongtinyte.feature.auth.LoginVariant

/**
 * Khung chung của 4 Activity theo vai trò. Lớp con chỉ khai báo: màn đăng nhập, nhãn tab, và Fragment của từng tab.
 *  - Chưa đăng nhập  -> hiện màn đăng nhập, ẩn thanh tab.
 *  - Đã đăng nhập    -> hiện thanh tab và màn của tab đang chọn.
 * Tab đang chọn được giữ khi xoay máy.
 */
abstract class BaseRoleActivity : AppCompatActivity(), ScreenHost {

    protected lateinit var binding: ActivityRoleBinding

    abstract val loginVariant: LoginVariant
    /** Nhãn tab (tài nguyên chuỗi), theo thứ tự trong Figma. */
    abstract val tabLabels: List<Int>
    /** Icon cho từng tab (cùng thứ tự với [tabLabels]); mặc định không có. */
    open val tabIcons: List<Int> get() = emptyList()
    abstract fun createTab(index: Int): Fragment

    private var selectedTab = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Chua dang nhap -> man dang nhap chung; dang nhap bang vai tro khac -> mo dung man cua vai tro do.
        val session = SessionManager.get(this).current()
        if (session == null) { goToLogin(); return }
        if (session.role != loginVariant.role) { RoleRouter.open(this, session.role); return }
        enableEdgeToEdge()
        binding = ActivityRoleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // hình nền chìm riêng cho từng vai trò (cùng một bộ minh họa)
        binding.watermark.setImageResource(when (loginVariant.role) {
            com.example.app_thongtinyte.core.session.Role.PATIENT -> R.drawable.wm_mom_baby
            com.example.app_thongtinyte.core.session.Role.DOCTOR -> R.drawable.wm_mom_bump
            com.example.app_thongtinyte.core.session.Role.RECEPTION -> R.drawable.wm_baby_sleep
            else -> R.drawable.wm_mom_bump
        })
        binding.tabBar.setTabs(tabLabels.map { getString(it) }, tabIcons) { selectTab(it) }

        val loggedIn = true
        if (savedInstanceState != null) {
            // Fragment đã được hệ thống khôi phục; chỉ phục hồi trạng thái thanh tab.
            selectedTab = savedInstanceState.getInt(KEY_TAB, 0)
            binding.tabBar.select(selectedTab)
            binding.tabBar.visibility = if (loggedIn) View.VISIBLE else View.GONE
        } else {
            selectTab(0)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, selectedTab)
    }

    /** Hàm chuyển Fragment chung (theo bài 7: replace + addToBackStack). */
    override fun show(fragment: Fragment, addToBackStack: Boolean) {
        supportFragmentManager.commit {
            // cho phép tối ưu: pop nhiều màn rồi replace trong một lần, tránh dựng lại Fragment trung gian
            setReorderingAllowed(true)
            replace(R.id.fragment_container, fragment)
            if (addToBackStack) addToBackStack(null)
        }
    }

    fun setTabBarVisible(visible: Boolean) {
        binding.tabBar.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun selectTab(index: Int) {
        selectedTab = index
        binding.tabBar.select(index)
        binding.tabBar.visibility = View.VISIBLE
        supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
        show(createTab(index), addToBackStack = false)
    }

    private fun goToLogin() {
        startActivity(Intent(this, LoginActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        finish()
    }

    /** Gọi từ màn đăng nhập sau khi đăng nhập thành công (phiên đã được lưu). */
    fun onLoggedIn() = selectTab(0)

    fun logout() {
        SessionManager.get(this).clear()
        goToLogin()
    }

    private companion object { const val KEY_TAB = "selected_tab" }
}
