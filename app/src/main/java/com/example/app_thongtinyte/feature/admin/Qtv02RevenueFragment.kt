package com.example.app_thongtinyte.feature.admin

import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.SectionBuilder
import com.example.app_thongtinyte.core.ui.Tone
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.repository.HoanPhiRepository
import com.example.app_thongtinyte.databinding.ItemMoveRowBinding

/** Một tuần (thứ Hai → Chủ nhật, giờ VN) với các lần thu / hoàn trong tuần. [no] là số thứ tự tuần trong 8 tuần (1..8). */
data class WeekData(val no: Int, val startDay: Long, val moves: List<HoanPhiRepository.Movement>) {
    val collected: Long get() = moves.filter { !it.refund }.sumOf { it.amount }
    val refunded: Long get() = -moves.filter { it.refund }.sumOf { it.amount }
    val net: Long get() = collected - refunded
    val label: String get() = "T$no"
    fun range() = DateUtil.formatDmy(startDay).substring(0, 5) + " – " + DateUtil.formatDmy(startDay + 6).substring(0, 5)
}

/** 8 tuần gần nhất (tuần hiện tại là T8); tuần bắt đầu thứ Hai (01/01/1970 là thứ Năm nên thứ Hai gần nhất là ngày -3). */
suspend fun loadRevenueWeeks(): List<WeekData> {
    val repo = HoanPhiRepository()
    val thisWeek = Math.floorDiv(DateUtil.todayVn() + 3, 7L) * 7 - 3
    val first = thisWeek - 7 * 7
    val moves = repo.movementsSince(first * 86_400_000L - 7 * 3_600_000L)
    return (0..7).map { i -> val s = first + 7L * i; WeekData(i + 1, s, moves.filter { TimeUtil.vnDay(it.whenUtc) in s..(s + 6) }) }
}

/** "90,6 triệu đồng" cho số lớn; dưới 1 triệu thì in đủ. */
fun millionsText(v: Long): String =
    if (kotlin.math.abs(v) >= 1_000_000) ("%.1f".format(v / 1_000_000.0)).replace('.', ',').removeSuffix(",0") + " triệu đồng" else formatVnd(v)

/** "14,1 tr" gọn cho ô số liệu. */
fun shortMillions(v: Long): String =
    if (kotlin.math.abs(v) >= 1_000_000) ("%.1f".format(v / 1_000_000.0)).replace('.', ',').removeSuffix(",0") + " tr" else formatVnd(v)

/**
 * QTV02 · Chi tiết tuần (Figma S6): tuần, tổng thu / hoàn / thu ròng, lọc Tất cả · Thu · Hoàn, từng lần thu hoặc hoàn.
 * Thu ròng = thu − khoản hoàn ĐÃ thực hiện (khớp vw_BienDongThuChi).
 */
class Qtv02WeekFragment : PageFragment<WeekData>() {
    override val titleRes = R.string.rev_week_screen
    override val reloadOnResume = false
    private var filter = 0   // 0 tất cả, 1 thu, 2 hoàn
    private var week: WeekData? = null

    override fun subtitle(data: WeekData?) = data?.let { getString(R.string.rev_week_title_full, it.no) } ?: ""

    override fun loader(): suspend (Context, Bundle) -> WeekData = { _, args ->
        val no = args.getInt("no", 8)
        loadRevenueWeeks().first { it.no == no }
    }

    override fun render(data: WeekData, p: PageScope) {
        week = data
        build()
    }

    private fun build() {
        val w = week ?: return
        val ui = SectionBuilder(this, b.container)
        ui.clear()
        b.appBar.bind(getString(R.string.rev_week_screen_title, w.label), null, null) { parentFragmentManager.popBackStack() }

        // thẻ tổng: tuần + ô Thu / Hoàn + thu ròng
        val card = layoutInflater.inflate(R.layout.card_week_summary, b.container, false)
        card.findViewById<TextView>(R.id.ws_range).text = getString(R.string.rev_week_range, w.no, w.range())
        card.findViewById<TextView>(R.id.ws_in).text = shortMillions(w.collected)
        card.findViewById<TextView>(R.id.ws_out).text = shortMillions(w.refunded)
        card.findViewById<TextView>(R.id.ws_net).text = millionsText(w.net)
        b.container.addView(card)

        // bộ lọc
        val chips = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL; setPadding(ui.dp(4), ui.dp(14), 0, ui.dp(10)) }
        listOf(R.string.rev_f_all, R.string.rev_f_in, R.string.rev_f_out).forEachIndexed { i, res ->
            chips.addView(TextView(requireContext()).apply {
                setText(res); textSize = 12f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                val on = i == filter
                setBackgroundResource(if (on) R.drawable.bg_chip_pink else R.drawable.bg_chip_grey)
                setTextColor(ContextCompat.getColor(context, if (on) R.color.teal_primary else R.color.text_secondary))
                setPadding(ui.dp(14), ui.dp(6), ui.dp(14), ui.dp(6))
                setOnClickListener { filter = i; build() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = ui.dp(8) })
        }
        b.container.addView(chips)

        // danh sách
        val moves = w.moves.filter { filter == 0 || (filter == 1 && !it.refund) || (filter == 2 && it.refund) }.sortedByDescending { it.whenUtc }
        val body = ui.card()
        if (moves.isEmpty()) ui.row(body, R.drawable.ic_f_file, getString(R.string.rev_week_none), null, Tone.PINK)
        moves.forEach { m ->
            if (body.childCount > 0) body.addView(View(requireContext()).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.stroke_soft)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ui.dp(1)))
            val r = ItemMoveRowBinding.inflate(layoutInflater, body, false)
            r.mvIcon.setImageResource(if (m.refund) R.drawable.ic_f_swap else R.drawable.ic_f_card)
            r.mvIcon.setBackgroundResource(if (m.refund) R.drawable.bg_badge_red else R.drawable.bg_badge_mint)
            r.mvIcon.imageTintList = ContextCompat.getColorStateList(requireContext(), if (m.refund) R.color.danger else R.color.mint_text)
            r.mvTitle.text = (if (m.refund) getString(R.string.rev_refund) else getString(R.string.rev_payment)) + " · " + m.invoiceNo + " · " + m.patientName
            r.mvSub.text = TimeUtil.formatDayMonth(m.whenUtc) + " · " + TimeUtil.formatTime(m.whenUtc)
            r.mvAmount.text = (if (m.refund) "−" else "+") + formatVnd(kotlin.math.abs(m.amount)).replace(" đ", "đ")
            r.mvAmount.setTextColor(ContextCompat.getColor(requireContext(), if (m.refund) R.color.danger else R.color.mint_text))
            body.addView(r.root)
        }

        b.container.addView(TextView(requireContext()).apply {
            setText(R.string.rev_note); textSize = 12f; setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_f_shield, 0, 0, 0); compoundDrawablePadding = ui.dp(8)
            compoundDrawableTintList = ContextCompat.getColorStateList(context, R.color.teal_primary); setPadding(ui.dp(8), ui.dp(14), 0, ui.dp(6))
        })
        val back = layoutInflater.inflate(R.layout.btn_outline, b.container, false) as com.google.android.material.button.MaterialButton
        back.setText(R.string.rev_back_overview)
        back.setOnClickListener { parentFragmentManager.popBackStack() }
        (back.layoutParams as ViewGroup.MarginLayoutParams).topMargin = ui.dp(10)
        b.container.addView(back)
    }

    companion object { fun newInstance(no: Int) = Qtv02WeekFragment().apply { arguments = bundleOf("no" to no) } }
}
