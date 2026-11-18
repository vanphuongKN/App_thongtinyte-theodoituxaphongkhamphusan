package com.example.app_thongtinyte.feature.admin

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.addSheetAction
import com.example.app_thongtinyte.core.ui.showSheet
import com.example.app_thongtinyte.databinding.ViewAdminHeaderBinding

/** Đầu trang của các tab quản trị (mẫu Materna Care ADMIN): khiên, tên ứng dụng + nhãn ADMIN, tên màn và ảnh đại diện mở bảng tài khoản. */
class AdminHeaderView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val b: ViewAdminHeaderBinding

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        b = ViewAdminHeaderBinding.inflate(LayoutInflater.from(context), this)
    }

    fun bind(subtitle: String, onAvatar: () -> Unit) {
        b.ahSubtitle.text = subtitle
        b.ahAvatar.setOnClickListener { onAvatar() }
    }
}

/** Bảng tài khoản quản trị: tên, vai trò và nút Đăng xuất. */
fun Fragment.showAccountSheet() {
    val name = SessionManager.get(requireContext()).current()?.fullName.orEmpty()
    showSheet(name.ifEmpty { getString(R.string.ah_account) }, subtitle = getString(R.string.role_admin), icon = R.drawable.ic_f_user,
        content = { h -> addSheetAction(h, R.string.bn04_logout, danger = true) { (requireActivity() as BaseRoleActivity).logout() } })
}

/** Thanh chọn mục dạng viên thuốc (mẫu: "Lịch làm việc | Biểu giá & Dịch vụ"); mục đang chọn nền hồng đậm chữ trắng. */
class SegmentedView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val tabs = ArrayList<TextView>()
    var onSelect: ((Int) -> Unit)? = null

    init {
        orientation = HORIZONTAL
        setBackgroundResource(R.drawable.bg_seg)
        val p = (4 * resources.displayMetrics.density).toInt()
        setPadding(p, p, p, p)
    }

    fun setItems(labels: List<String>, selected: Int = 0) {
        removeAllViews(); tabs.clear()
        val h = (44 * resources.displayMetrics.density).toInt()
        labels.forEachIndexed { i, label ->
            val tv = TextView(context).apply {
                text = label; gravity = Gravity.CENTER; textSize = 13f; typeface = Typeface.DEFAULT_BOLD; maxLines = 1
                setOnClickListener { select(i); onSelect?.invoke(i) }
            }
            tabs.add(tv); addView(tv, LayoutParams(0, h, 1f))
        }
        select(selected)
    }

    fun setLabel(index: Int, label: String) { tabs.getOrNull(index)?.text = label }

    fun select(index: Int) {
        tabs.forEachIndexed { i, tv ->
            val on = i == index
            tv.setBackgroundResource(if (on) R.drawable.bg_seg_selected else 0)
            tv.setTextColor(if (on) Color.WHITE else ContextCompat.getColor(context, R.color.text_secondary))
        }
    }
}
