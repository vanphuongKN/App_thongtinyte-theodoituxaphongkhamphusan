package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import androidx.annotation.DrawableRes
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import android.content.res.ColorStateList
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.session.Role
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.databinding.ViewHeroCardBinding

/**
 * Thẻ hero dùng chung cho đầu màn (theo Figma): nền teal ĐẬM (chữ trắng) hoặc teal NHẠT (chữ tối),
 * có nhãn, tiêu đề, dòng thông tin, pill trạng thái và icon tròn hoặc avatar chữ cái.
 */
class HeroCardView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ConstraintLayout(context, attrs) {

    private val b: ViewHeroCardBinding

    init {
        val pad = (18 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        b = ViewHeroCardBinding.inflate(LayoutInflater.from(context), this)
    }

    /**
     * @param dark true = nền teal đậm; false = nền teal nhạt
     * @param art hình mẹ & bé trong banner (null = tự chọn theo tiêu đề); [banner] = false để ẩn banner
     * @param icon icon trong vòng tròn (null = không có); [avatar] = chữ cái trong vòng tròn teal (ưu tiên hơn icon)
     */
    fun bind(
        label: String, title: String, info: String? = null, pill: String? = null,
        dark: Boolean = true, @DrawableRes icon: Int? = null, avatar: String? = null,
        art: MbArt? = null, banner: Boolean = false,
    ) {
        val ctx = context
        if (dark) setBackgroundResource(R.drawable.bg_hero)
        else setBackgroundResource(R.drawable.bg_hero_tint)
        val main = ContextCompat.getColor(ctx, if (dark) R.color.white else R.color.text_primary)
        val sub = ContextCompat.getColor(ctx, if (dark) R.color.teal_tint else R.color.text_secondary)
        val labelColor = ContextCompat.getColor(ctx, if (dark) R.color.teal_tint else R.color.teal_primary)
        b.hcLabel.text = label; b.hcLabel.setTextColor(labelColor)
        b.hcTitle.text = title; b.hcTitle.setTextColor(main)
        b.hcInfo.text = info.orEmpty(); b.hcInfo.setTextColor(sub)
        b.hcInfo.visibility = if (info.isNullOrEmpty()) View.GONE else View.VISIBLE
        b.hcPill.text = pill
        b.hcPill.visibility = if (pill.isNullOrEmpty()) View.GONE else View.VISIBLE

        // banner mẹ & bé: bệnh nhân thấy bản đầy đủ; nhân viên (lễ tân/bác sĩ/quản trị) thấy bản thu gọn để nhường chỗ cho số liệu
        if (banner) {
            val staff = SessionManager.get(ctx).current()?.role.let { it != null && it != Role.PATIENT }
            b.hcBanner.bind(art ?: MbArt.pick(label + title), compact = staff)
            b.hcBanner.visibility = View.VISIBLE
        } else b.hcBanner.visibility = View.GONE

        b.hcAvatar.visibility = View.GONE
        b.hcIcon.visibility = View.GONE
        b.hcBadge.visibility = View.VISIBLE
        when {
            avatar != null -> {
                b.hcAvatar.text = avatar
                // nền đậm: avatar trắng chữ teal (như Figma); nền nhạt: avatar teal chữ trắng
                b.hcAvatar.setBackgroundResource(if (dark) R.drawable.bg_circle_white else R.drawable.bg_circle_teal)
                b.hcAvatar.setTextColor(ContextCompat.getColor(ctx, if (dark) R.color.teal_primary else R.color.white))
                b.hcAvatar.visibility = View.VISIBLE
            }
            icon != null -> {
                b.hcIcon.setImageResource(icon)
                b.hcIcon.setBackgroundResource(if (dark) R.drawable.bg_circle_white_20 else R.drawable.bg_circle_white)
                ImageViewCompat.setImageTintList(
                    b.hcIcon, ColorStateList.valueOf(ContextCompat.getColor(ctx, if (dark) R.color.white else R.color.teal_primary))
                )
                b.hcIcon.visibility = View.VISIBLE
            }
            else -> b.hcBadge.visibility = View.GONE
        }
    }
}
