package com.example.app_thongtinyte.core.ui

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
        // R.style.Button_Tonal là style, không phải theme: truyền qua ContextThemeWrapper không áp được màu → chữ trùng nền.
        // Nên gán trực tiếp các thuộc tính tương đương style đó.
        val btn = MaterialButton(requireContext()).apply {
            tag = TAG
            setText(R.string.sheet_back)
            isAllCaps = false
            backgroundTintList = android.content.res.ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(context, R.color.teal_tint))
            setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.teal_primary))
            cornerRadius = resources.getDimensionPixelSize(R.dimen.radius_button)
            minimumHeight = resources.getDimensionPixelSize(R.dimen.button_height)
            minHeight = resources.getDimensionPixelSize(R.dimen.button_height)
            layoutParams = (container as? android.widget.LinearLayout)?.let {
                android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (12 * d).toInt() }
            } ?: ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setOnClickListener { dismissAllowingStateLoss() }
        }
        container.addView(btn)
    }

    private companion object { const val TAG = "sheet_back_button" }
}
