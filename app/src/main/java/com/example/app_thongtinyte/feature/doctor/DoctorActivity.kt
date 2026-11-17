package com.example.app_thongtinyte.feature.doctor

import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.feature.auth.LoginVariant

/** Vai trò Bác sĩ: Khám bệnh · Lịch làm · Theo dõi · Yêu cầu. Các tab sẽ thay bằng màn thật ở GĐ 1–2. */
class DoctorActivity : BaseRoleActivity() {
    override val loginVariant = LoginVariant.DOCTOR
    override val tabLabels = listOf(R.string.tab_exam, R.string.tab_schedule, R.string.tab_followup, R.string.tab_requests)
    override val tabIcons = listOf(R.drawable.ic_f_home, R.drawable.ic_f_cal, R.drawable.ic_f_pulse, R.drawable.ic_f_chat)

    override fun createTab(index: Int): Fragment = when (index) {
        0 -> Bs02HomeFragment()
        1 -> Bs03ScheduleFragment()
        2 -> Bs05ProfilesFragment()
        else -> Bs11RequestsFragment()
    }
}
