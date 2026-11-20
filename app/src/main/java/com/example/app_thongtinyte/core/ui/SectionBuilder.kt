package com.example.app_thongtinyte.core.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.databinding.ItemSectionHeaderBinding
import com.example.app_thongtinyte.databinding.ItemTaskRowBinding
import com.google.android.material.card.MaterialCardView

/** Màu ô icon của hàng: hồng (mặc định), xanh bạc hà (trạng thái tốt), vàng (thanh toán / cảnh báo nhẹ). */
enum class Tone(val badge: Int, val tint: Int) {
    PINK(R.drawable.bg_badge_pink, R.color.teal_primary),
    MINT(R.drawable.bg_badge_mint, R.color.mint_text),
    AMBER(R.drawable.bg_badge_amber, R.color.warn_text),
}

/**
 * Dựng nội dung các tab theo bố cục Figma "Materna": tiêu đề mục + liên kết, thẻ trắng chứa hàng,
 * hàng gồm ô icon màu + tiêu đề + mô tả + chip / mũi tên. Dùng chung cho Lịch khám, Thai kỳ, Cá nhân.
 */
class SectionBuilder(private val f: Fragment, val container: ViewGroup) {
    private val ctx get() = f.requireContext()
    fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun clear() = container.removeAllViews()

    fun section(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
        val h = ItemSectionHeaderBinding.inflate(f.layoutInflater, container, false)
        h.secTitle.text = title
        if (action != null) { h.secAction.text = action; h.secAction.visibility = View.VISIBLE; h.secAction.setOnClickListener { onAction?.invoke() } }
        (h.root.layoutParams as LinearLayout.LayoutParams).apply { topMargin = dp(18); bottomMargin = dp(8) }
        container.addView(h.root)
    }

    /** Thẻ trắng rỗng; trả về phần thân để thêm hàng / lưới. */
    fun card(): LinearLayout {
        val card = f.layoutInflater.inflate(R.layout.card_list, container, false) as MaterialCardView
        container.addView(card)
        return card.findViewById(R.id.card_list_body)
    }

    fun row(
        parent: LinearLayout, @DrawableRes icon: Int, title: String, sub: String? = null, tone: Tone = Tone.PINK,
        chip: String? = null, chev: Boolean = true, chipTone: Tone = Tone.PINK, onClick: (() -> Unit)? = null,
    ): ItemTaskRowBinding {
        if (parent.childCount > 0) parent.addView(
            View(ctx).apply { setBackgroundColor(ContextCompat.getColor(ctx, R.color.stroke_soft)) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        )
        val r = ItemTaskRowBinding.inflate(f.layoutInflater, parent, false)
        r.trIcon.setImageResource(icon); r.trIcon.setBackgroundResource(tone.badge)
        r.trIcon.imageTintList = ContextCompat.getColorStateList(ctx, tone.tint)
        r.trTitle.text = title
        r.trSub.text = sub; r.trSub.visibility = if (sub.isNullOrEmpty()) View.GONE else View.VISIBLE
        if (chip != null) {
            r.trChip.text = chip; r.trChip.visibility = View.VISIBLE; r.trChev.visibility = View.GONE
            r.trChip.setBackgroundResource(when (chipTone) { Tone.MINT -> R.drawable.bg_chip_mint; Tone.AMBER -> R.drawable.bg_chip_amber; else -> R.drawable.bg_chip_pink })
            r.trChip.setTextColor(ContextCompat.getColor(ctx, chipTone.tint))
        }
        else r.trChev.visibility = if (chev && onClick != null) View.VISIBLE else View.GONE
        if (onClick != null) r.root.setOnClickListener { onClick() }
        else if (!sub.isNullOrBlank()) r.root.setOnClickListener { f.infoSheet(title, sub, icon) }   // hàng chỉ để xem: bấm hiện thông tin đầy đủ
        else r.root.isClickable = false
        parent.addView(r.root)
        return r
    }

    /** Hàng đơn lẻ trong một thẻ riêng. */
    fun singleRow(@DrawableRes icon: Int, title: String, sub: String? = null, tone: Tone = Tone.PINK, chip: String? = null, onClick: (() -> Unit)? = null) =
        row(card(), icon, title, sub, tone, chip, onClick = onClick)
}
