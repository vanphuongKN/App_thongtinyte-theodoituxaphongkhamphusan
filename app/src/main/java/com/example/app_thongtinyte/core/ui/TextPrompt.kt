package com.example.app_thongtinyte.core.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R

/** Bảng nhập một đoạn văn bản BẮT BUỘC (lý do, ghi chú, nội dung trả lời); không đóng khi để trống. */
fun Fragment.promptText(
    @StringRes title: Int, @StringRes hint: Int, @StringRes positive: Int, message: String? = null, initial: String = "",
    @DrawableRes icon: Int = R.drawable.ic_chat, onOk: (String) -> Unit,
) = formSheet(getString(title), listOf(FormField(hint, initial, FormField.Kind.MULTILINE)), positive, message = message, icon = icon, onOk = { onOk(it[0]) })
