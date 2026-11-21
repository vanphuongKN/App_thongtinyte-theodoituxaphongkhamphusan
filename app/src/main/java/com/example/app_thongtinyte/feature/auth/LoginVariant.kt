package com.example.app_thongtinyte.feature.auth

import android.text.InputType
import androidx.annotation.StringRes
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.session.Role

/** Mô tả màn đăng nhập của từng vai trò (BN01, LT01, BS01, QTV01) – tất cả theo Figma. */
enum class LoginVariant(
    val role: Role,
    @StringRes val breadcrumb: Int,
    @StringRes val title: Int,
    @StringRes val subtitle: Int,
    @StringRes val heroTitle: Int,
    @StringRes val heroSub: Int,
    @StringRes val identifierHint: Int,
    val identifierInputType: Int,
    val showRegister: Boolean,
    val showForgot: Boolean,
    @StringRes val infoTitle: Int?,
    @StringRes val infoBody: Int?,
    /** true = man dang nhap CHUNG: moi vai tro dung mot man, vai tro lay tu tai khoan. */
    val anyRole: Boolean = false,
) {
    GENERAL(
        Role.PATIENT, R.string.login_breadcrumb_general, R.string.login_title_general, R.string.login_sub_general,
        R.string.hero_title_general, R.string.hero_sub_general, R.string.hint_identifier,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        showRegister = true, showForgot = true, infoTitle = R.string.info_general_title, infoBody = R.string.info_general_body, anyRole = true
    ),
    PATIENT(
        Role.PATIENT, R.string.login_breadcrumb_patient, R.string.login_title_patient, R.string.login_sub_patient,
        R.string.hero_title_patient, R.string.hero_sub_patient, R.string.hint_email,
        InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        showRegister = true, showForgot = true, infoTitle = null, infoBody = null
    ),
    RECEPTION(
        Role.RECEPTION, R.string.login_breadcrumb_reception, R.string.login_title_staff, R.string.login_sub_reception,
        R.string.hero_title_reception, R.string.hero_sub_reception, R.string.hint_account,
        InputType.TYPE_CLASS_TEXT,
        showRegister = false, showForgot = false, infoTitle = R.string.info_reception_title, infoBody = R.string.info_reception_body
    ),
    DOCTOR(
        Role.DOCTOR, R.string.login_breadcrumb_doctor, R.string.login_title_doctor, R.string.login_sub_doctor,
        R.string.hero_title_doctor, R.string.hero_sub_doctor, R.string.hint_account,
        InputType.TYPE_CLASS_TEXT,
        showRegister = false, showForgot = true, infoTitle = R.string.info_doctor_title, infoBody = R.string.info_doctor_body
    ),
    ADMIN(
        Role.ADMIN, R.string.admin_breadcrumb, R.string.login_title_staff, R.string.login_sub_admin,
        R.string.hero_title_admin, R.string.hero_sub_admin, R.string.hint_phone,
        InputType.TYPE_CLASS_PHONE,
        showRegister = false, showForgot = false, infoTitle = R.string.info_admin_title, infoBody = R.string.info_admin_body
    );
}
