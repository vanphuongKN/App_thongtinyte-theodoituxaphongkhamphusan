package com.example.app_thongtinyte.core.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R

/** Một ô nhập của [formDialog]. */
data class FormField(@StringRes val hint: Int, val initial: String = "", val kind: Kind = Kind.TEXT, val required: Boolean = true) {
    enum class Kind { TEXT, MULTILINE, NUMBER, PHONE, EMAIL, PASSWORD }
}

/** Bảng nhập nhiều ô (giao diện bảng trượt đồng bộ với app); kiểm tra ô bắt buộc ngay trên bảng. */
fun Fragment.formDialog(
    @StringRes title: Int, fields: List<FormField>, @StringRes positive: Int, message: String? = null,
    @DrawableRes icon: Int = R.drawable.ic_file, validate: ((List<String>) -> String?)? = null, onOk: (List<String>) -> Unit,
) = formSheet(getString(title), fields, positive, message = message, icon = icon, validate = validate, onOk = onOk)
