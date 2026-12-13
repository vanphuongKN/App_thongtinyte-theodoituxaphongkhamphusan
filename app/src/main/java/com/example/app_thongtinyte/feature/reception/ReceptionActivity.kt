package com.example.app_thongtinyte.feature.reception

import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.feature.auth.LoginVariant

/** Vai trò Lễ tân: Tiếp nhận · Lịch khám · Hàng đợi · Yêu cầu. Các tab sẽ thay bằng màn thật ở GĐ 1–2. */
class ReceptionActivity : BaseRoleActivity() {
    override val loginVariant = LoginVariant.RECEPTION
    override val tabLabels = listOf(R.string.tab_reception, R.string.tab_appointments, R.string.tab_queue, R.string.tab_requests)
    override val tabIcons = listOf(R.drawable.ic_f_home, R.drawable.ic_f_cal, R.drawable.ic_f_list, R.drawable.ic_f_card)

    override fun createTab(index: Int): Fragment = when (index) {
        0 -> Lt02HomeFragment()
        1 -> Lt03ScheduleFragment()
        2 -> Lt08QueueFragment()
        else -> Lt11RequestsFragment()
    }
}
