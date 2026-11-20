package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.databinding.ViewBrandHeaderBinding

/** Đầu trang của các tab chính: logo "an tâm", chuông (chấm hồng khi có thông báo chưa đọc), ảnh đại diện, tiêu đề + mô tả. */
class BrandHeaderView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val b: ViewBrandHeaderBinding

    init {
        orientation = VERTICAL
        b = ViewBrandHeaderBinding.inflate(LayoutInflater.from(context), this)
        b.brandTag.setText(R.string.brand_tag)
    }

    /** [tag] thay dòng "chăm sóc mẹ & bé" (ví dụ "lễ tân"); [onBell] / [onAvatar] null thì ẩn nút. */
    fun bind(title: String, subtitle: String? = null, tag: String? = null, onBell: (() -> Unit)? = null, onAvatar: (() -> Unit)? = null, avatarText: String? = null) {
        b.brandTitle.text = title
        b.brandSubtitle.text = subtitle
        b.brandSubtitle.visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (tag != null) b.brandTag.text = tag
        b.btnBell.visibility = if (onBell == null) View.GONE else View.VISIBLE
        b.btnBell.setOnClickListener { onBell?.invoke() }
        // có avatarText (nhân viên): vòng tròn chữ cái; không thì ảnh đại diện
        val letter = !avatarText.isNullOrEmpty()
        b.btnAvatarText.visibility = if (letter) View.VISIBLE else View.GONE
        b.btnAvatarText.text = avatarText
        b.btnAvatarText.setOnClickListener { onAvatar?.invoke() }
        b.btnAvatar.visibility = if (onAvatar == null && !letter || letter) View.GONE else View.VISIBLE
        b.btnAvatar.setOnClickListener { onAvatar?.invoke() }
    }

    fun setTitle(title: String) { b.brandTitle.text = title }
    fun setSubtitle(subtitle: String?) { b.brandSubtitle.text = subtitle; b.brandSubtitle.visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE }
    fun setUnread(count: Int) { b.bellDot.visibility = if (count > 0) View.VISIBLE else View.GONE }
}
