package com.example.app_thongtinyte.feature.admin

import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.feature.auth.LoginVariant

/** Vai trò Quản trị viên: Tổng quan · Quản lý · Hoàn phí · Cài đặt. */
class AdminActivity : BaseRoleActivity() {
    override val loginVariant = LoginVariant.ADMIN
    override val tabLabels = listOf(R.string.tab_overview, R.string.tab_staff, R.string.tab_sched, R.string.tab_refund)
    override val tabIcons = listOf(R.drawable.ic_f_chart, R.drawable.ic_f_user, R.drawable.ic_f_cal, R.drawable.ic_f_card)

    override fun createTab(index: Int): Fragment = when (index) {
        0 -> Qtv02OverviewFragment()
        1 -> Qtv04StaffFragment()
        2 -> AdminScheduleTabFragment()
        else -> AdminRefundTabFragment()
    }
}
