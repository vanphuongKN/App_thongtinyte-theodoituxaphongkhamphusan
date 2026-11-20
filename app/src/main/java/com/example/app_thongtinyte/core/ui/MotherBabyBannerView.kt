package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.databinding.ViewMbBannerBinding

/** Bộ ảnh / minh họa "mẹ & bé" thống nhất tông xanh ngọc - đào của AN TÂM. */
enum class MbArt(@DrawableRes val image: Int, @StringRes val tagline: Int) {
    PHOTO(R.drawable.art_photo_baby, R.string.mb_tag_photo),
    BUMP(R.drawable.art_mom_bump, R.string.mb_tag_bump),
    HUG(R.drawable.art_mom_baby, R.string.mb_tag_hug),
    SLEEP(R.drawable.art_baby_sleep, R.string.mb_tag_sleep);

    companion object {
        /** Chọn hình theo "hạt giống" (tiêu đề màn) để mỗi màn một hình, ổn định giữa các lần mở. */
        fun pick(seed: String): MbArt = values()[Math.floorMod(seed.hashCode(), values().size)]
    }
}

/**
 * Banner mẹ & bé nằm trong thẻ hero. [compact] (vai trò nhân viên): thu nhỏ để nhường chỗ cho số liệu và thao tác.
 * Không nhận chạm để không che nút hay vùng cuộn.
 */
class MotherBabyBannerView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    private val b: ViewMbBannerBinding

    init {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
        setBackgroundResource(R.drawable.bg_banner)
        val pad = (12 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        b = ViewMbBannerBinding.inflate(LayoutInflater.from(context), this)
        isClickable = false; isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun bind(art: MbArt, compact: Boolean) {
        val d = resources.displayMetrics.density
        b.mbArt.setImageResource(art.image)
        b.mbTagline.setText(art.tagline)
        b.mbKicker.visibility = if (compact) View.GONE else View.VISIBLE
        b.mbTagline.textSize = if (compact) 12f else 15f
        b.mbTagline.maxLines = 2
        (b.mbArt.layoutParams as LayoutParams).apply { width = ((if (compact) 62 else 124) * d).toInt(); height = ((if (compact) 44 else 88) * d).toInt() }
        val pad = ((if (compact) 8 else 12) * d).toInt()
        setPadding(pad, pad, pad, pad)
    }
}
