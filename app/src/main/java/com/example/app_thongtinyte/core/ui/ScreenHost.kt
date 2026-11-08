package com.example.app_thongtinyte.core.ui

import androidx.fragment.app.Fragment

/** Activity co the mo mot Fragment moi (man dang nhap chung va cac Activity theo vai tro deu dung). */
interface ScreenHost {
    fun show(fragment: Fragment, addToBackStack: Boolean = true)
}
