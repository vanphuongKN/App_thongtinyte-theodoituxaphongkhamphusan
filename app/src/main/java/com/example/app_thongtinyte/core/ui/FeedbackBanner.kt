package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import android.content.res.ColorStateList
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.databinding.ViewFeedbackBinding

/**
 * Khối thông báo đầu màn, dùng chung mọi màn (thay cho các lớp "État / feedbackShow" trong Figma).
 * Ví dụ: `banner.show(FeedbackBanner.Type.WARNING, "Khung giờ đã kín", "Vui lòng chọn khung khác")`.
 */
class FeedbackBanner @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    enum class Type(val bg: Int, val fg: Int, val icon: Int) {
        INFO(R.color.teal_tint, R.color.teal_primary, R.drawable.ic_info),
        SUCCESS(R.color.teal_primary, R.color.white, R.drawable.ic_info),
        WARNING(R.color.warn_bg, R.color.warn_text, R.drawable.ic_info),
        ERROR(R.color.danger_bg, R.color.danger, R.drawable.ic_info),
    }

    private val b: ViewFeedbackBinding

    init {
        orientation = HORIZONTAL
        val pad = (14 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        b = ViewFeedbackBinding.inflate(LayoutInflater.from(context), this)
        visibility = GONE
    }

    fun show(type: Type, title: String, message: String? = null) {
        val fg = ContextCompat.getColor(context, type.fg)
        background = GradientDrawable().apply {
            cornerRadius = resources.getDimension(R.dimen.radius_card)
            setColor(ContextCompat.getColor(context, type.bg))
        }
        ImageViewCompat.setImageTintList(b.feedbackIcon, ColorStateList.valueOf(fg))
        b.feedbackIcon.setImageResource(type.icon)
        b.feedbackTitle.text = title
        b.feedbackTitle.setTextColor(fg)
        b.feedbackMessage.text = message
        b.feedbackMessage.setTextColor(fg)
        b.feedbackMessage.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
        visibility = VISIBLE
    }

    fun hide() { visibility = GONE }
}
