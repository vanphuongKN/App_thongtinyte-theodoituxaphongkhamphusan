package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.databinding.ViewAppBarBinding

/**
 * Đầu màn dùng chung (Figma "Materna").
 * - Có [onBack]: nút tròn quay lại + tiêu đề ở giữa + phụ đề nhỏ (màn con).
 * - Không có [onBack]: logo "an tâm" + nhãn vai trò (phần sau dấu "/" của [breadcrumb]) + ảnh đại diện chữ cái, tiêu đề lớn, phụ đề (tab chính).
 */
class AppBarView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val b: ViewAppBarBinding

    init {
        orientation = VERTICAL
        b = ViewAppBarBinding.inflate(LayoutInflater.from(context), this)
    }

    /** Đặt nội dung; truyền null cho phần không dùng. */
    fun bind(title: String, breadcrumb: String? = null, subtitle: String? = null, onBack: (() -> Unit)? = null) {
        val sub = onBack != null
        b.appBarBackRow.visibility = if (sub) View.VISIBLE else View.GONE
        b.appBarBrandRow.visibility = if (sub) View.GONE else View.VISIBLE
        b.appBarTitle.visibility = if (sub) View.GONE else View.VISIBLE
        b.appBarTitleC.text = title
        b.appBarTitle.text = title
        b.appBarBack.setOnClickListener { onBack?.invoke() }
        b.appBarSubtitle.gravity = if (sub) Gravity.CENTER_HORIZONTAL else Gravity.START
        b.appBarSubtitle.textSize = if (sub) 12f else 14f
        setSubtitle(subtitle)

        // tab chính của nhân viên: nhãn vai trò + chữ cái đầu của tên
        val role = breadcrumb?.substringAfter('/', "")?.trim()?.lowercase().orEmpty()
        b.appBarBreadcrumb.text = role.ifEmpty { context.getString(com.example.app_thongtinyte.R.string.brand_tag) }
        val initial = SessionManager.get(context).current()?.fullName?.trim()?.split(' ')?.lastOrNull()?.take(1)?.uppercase().orEmpty()
        b.appBarAvatar.text = initial
        b.appBarAvatar.visibility = if (initial.isEmpty()) View.GONE else View.VISIBLE
    }

    fun setSubtitle(text: String?) {
        b.appBarSubtitle.text = text
        b.appBarSubtitle.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }
}
