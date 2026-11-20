package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import com.example.app_thongtinyte.R

/**
 * Thanh tab dạng viên thuốc theo Figma "Materna": nền trắng bo tròn, mỗi tab có icon nét mảnh phía trên chữ,
 * tab đang chọn có nền hồng nhạt và chữ hồng đậm. Dùng chung cho cả 4 vai trò.
 */
class RoleTabBar @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private class Tab(val root: LinearLayout, val icon: ImageView, val label: TextView)

    private val tabs = ArrayList<Tab>()
    private var onSelected: ((Int) -> Unit)? = null
    var selectedIndex: Int = -1
        private set

    init {
        orientation = HORIZONTAL
        setBackgroundResource(R.drawable.bg_tab_bar)
        elevation = 8 * resources.displayMetrics.density
        val pad = (6 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
    }

    /** [icons] (tùy chọn) cùng số lượng với [labels]; thiếu thì tab chỉ có chữ. */
    fun setTabs(labels: List<String>, icons: List<Int> = emptyList(), onSelected: (Int) -> Unit) {
        this.onSelected = onSelected
        removeAllViews(); tabs.clear()
        val d = resources.displayMetrics.density
        labels.forEachIndexed { i, label ->
            val root = LinearLayout(context).apply {
                orientation = VERTICAL; gravity = Gravity.CENTER
                isClickable = true; isFocusable = true; contentDescription = label
                layoutParams = LayoutParams(0, (if (icons.isEmpty()) 44 else 56).times(d).toInt(), 1f)
                setOnClickListener { if (selectedIndex != i) onSelected(i) }
            }
            val icon = ImageView(context).apply {
                @DrawableRes val res = icons.getOrNull(i)
                if (res != null) setImageResource(res) else visibility = GONE
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                layoutParams = LayoutParams((20 * d).toInt(), (20 * d).toInt())
            }
            val tv = TextView(context).apply {
                text = label; gravity = Gravity.CENTER; textSize = 11f; maxLines = 1
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (2 * d).toInt() }
            }
            root.addView(icon); root.addView(tv)
            tabs.add(Tab(root, icon, tv)); addView(root)
        }
        select(0)
    }

    /** Chỉ đổi giao diện; việc chuyển màn do Activity quyết định qua callback. */
    fun select(index: Int) {
        selectedIndex = index
        tabs.forEachIndexed { i, t ->
            val on = i == index
            t.root.setBackgroundResource(if (on) R.drawable.bg_tab_selected else 0)
            val color = ContextCompat.getColor(context, if (on) R.color.teal_primary else R.color.text_secondary)
            t.label.setTextColor(color)
            ImageViewCompat.setImageTintList(t.icon, android.content.res.ColorStateList.valueOf(color))
        }
    }
}
