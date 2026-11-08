package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import androidx.constraintlayout.widget.ConstraintLayout
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.databinding.ViewPregnancyHeroBinding

/** Thẻ thai kỳ nền teal đậm, dùng chung BN03 (Trang chủ) và BN05 (Hồ sơ thai kỳ). */
class PregnancyHeroView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : ConstraintLayout(context, attrs) {

    private val b: ViewPregnancyHeroBinding

    init {
        setBackgroundResource(R.drawable.bg_card_pink)
        elevation = 6 * resources.displayMetrics.density
        val pad = (18 * resources.displayMetrics.density).toInt()
        setPadding(pad, pad, pad, pad)
        b = ViewPregnancyHeroBinding.inflate(LayoutInflater.from(context), this)
    }

    /** @param home true: nhãn "THAI KỲ CỦA BẠN" (BN03); false: "HỒ SƠ THAI KỲ" (BN05). */
    fun bind(p: PregnancyProfile, home: Boolean) {
        // BN03: ảnh thai phụ; BN05: ảnh sơ sinh (Figma UX 03)
        b.heroPhoto.setImageResource(if (home) R.drawable.ph_hero else R.drawable.ph_baby)
        val age = PregnancyUtil.gestationalAge(p.lmpDay)
        if (age == null) {
            b.heroAge.text = context.getString(R.string.preg_no_lmp)
            b.heroAge.textSize = 20f
            b.heroChip.text = ""
            b.heroChip.visibility = GONE
            b.heroDue.text = ""
            b.heroProgress.progress = 0
            return
        }
        b.heroAge.textSize = 30f
        b.heroAge.text = context.getString(R.string.preg_week, age.weeks)
        b.heroChip.visibility = VISIBLE
        b.heroChip.text = context.getString(R.string.preg_trimester, PregnancyUtil.trimester(age))
        b.heroProgress.progress = age.totalDays.coerceIn(0, PregnancyUtil.FULL_TERM_DAYS)

        val due = p.dueDay ?: p.lmpDay?.let(PregnancyUtil::dueDate)
        b.heroDue.text = when {
            due == null -> ""
            home -> {
                val left = PregnancyUtil.daysToDue(due)
                if (left >= 0) context.getString(R.string.preg_week_days, age.days, left, DateUtil.formatDmy(due))
                else context.getString(R.string.preg_due_overdue, DateUtil.formatDmy(due), -left)
            }
            p.confirmed -> context.getString(R.string.preg_due_confirmed, DateUtil.formatDmy(due))
            else -> context.getString(R.string.preg_due_unconfirmed, DateUtil.formatDmy(due))
        }
    }

    private fun shortCode(id: String) = if (id.length > 8) id.takeLast(6) else id
}
