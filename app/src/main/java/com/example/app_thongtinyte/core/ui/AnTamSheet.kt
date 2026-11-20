package com.example.app_thongtinyte.core.ui

import android.view.ContextThemeWrapper
import android.view.ViewGroup
import android.widget.ScrollView
import com.example.app_thongtinyte.R
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton

/**
 * Bảng trượt dùng chung: luôn có nút "Quay lại" ở cuối nội dung để người dùng thoát ra không cần vuốt hay nhấn phím Back.
 * Các bảng cần nút này chỉ việc kế thừa lớp này thay cho BottomSheetDialogFragment.
 */
abstract class AnTamSheet : BottomSheetDialogFragment() {
    override fun onStart() {
        super.onStart()
        addBackButton()
    }

    private fun addBackButton() {
        val root = view ?: return
        val container = ((root as? ScrollView)?.getChildAt(0) as? ViewGroup) ?: (root as? ViewGroup) ?: return
        if (container.findViewWithTag<android.view.View>(TAG) != null) return
        val d = resources.displayMetrics.density
        val btn = MaterialButton(ContextThemeWrapper(requireContext(), R.style.Button_Tonal), null, 0).apply {
            tag = TAG
            setText(R.string.sheet_back)
            layoutParams = (container as? android.widget.LinearLayout)?.let {
                android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (12 * d).toInt() }
            } ?: ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnClickListener { dismissAllowingStateLoss() }
        }
        container.addView(btn)
    }

    private companion object { const val TAG = "sheet_back_button" }
}
