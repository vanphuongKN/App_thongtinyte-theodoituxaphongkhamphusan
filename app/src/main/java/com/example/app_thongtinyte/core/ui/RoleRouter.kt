package com.example.app_thongtinyte.core.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import com.example.app_thongtinyte.core.session.Role
import com.example.app_thongtinyte.feature.admin.AdminActivity
import com.example.app_thongtinyte.feature.doctor.DoctorActivity
import com.example.app_thongtinyte.feature.patient.PatientActivity
import com.example.app_thongtinyte.feature.reception.ReceptionActivity

/** Chọn Activity theo vai trò. */
object RoleRouter {
    fun activityFor(role: Role): Class<out Activity> = when (role) {
        Role.PATIENT -> PatientActivity::class.java
        Role.RECEPTION -> ReceptionActivity::class.java
        Role.DOCTOR -> DoctorActivity::class.java
        Role.ADMIN -> AdminActivity::class.java
    }

    fun intentFor(context: Context, role: Role): Intent =
        Intent(context, activityFor(role)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)

    /** Mở màn của [role] và đóng màn hiện tại. */
    fun open(from: Activity, role: Role) {
        from.startActivity(intentFor(from, role))
        from.finish()
    }
}
