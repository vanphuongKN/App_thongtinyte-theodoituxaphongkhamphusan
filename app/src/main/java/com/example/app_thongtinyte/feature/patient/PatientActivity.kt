package com.example.app_thongtinyte.feature.patient

import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.feature.auth.LoginVariant

/** Vai trò Bệnh nhân: Trang chủ · Lịch khám · Thai kỳ · Cá nhân. Các tab sẽ thay bằng màn thật ở GĐ 1–3. */
class PatientActivity : BaseRoleActivity() {
    override val loginVariant = LoginVariant.PATIENT
    override val tabLabels = listOf(R.string.tab_home, R.string.tab_appointments, R.string.tab_pregnancy, R.string.tab_profile)
    override val tabIcons = listOf(R.drawable.ic_f_home, R.drawable.ic_f_cal, R.drawable.ic_f_heart, R.drawable.ic_f_user)

    override fun createTab(index: Int): Fragment = when (index) {
        0 -> Bn03HomeFragment()
        1 -> Bn08AppointmentsFragment()
        2 -> Bn05ProfileFragment()
        else -> Bn04ProfileFragment()
    }
}
