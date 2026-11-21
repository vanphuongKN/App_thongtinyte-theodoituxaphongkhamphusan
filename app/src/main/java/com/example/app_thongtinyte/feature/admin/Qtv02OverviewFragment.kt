package com.example.app_thongtinyte.feature.admin

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.SectionBuilder
import com.example.app_thongtinyte.core.ui.Tone
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.WeekBar
import com.example.app_thongtinyte.core.ui.WeeklyBarChartView
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.repository.AdminOverview
import com.example.app_thongtinyte.data.repository.QuanTriRepository
import com.example.app_thongtinyte.databinding.FragmentAdminOverviewBinding
import com.example.app_thongtinyte.databinding.ItemAlertRowBinding
import com.example.app_thongtinyte.databinding.ItemKpiTileBinding
import com.example.app_thongtinyte.databinding.ItemUtilCellBinding
import com.example.app_thongtinyte.feature.reception.Lt13ContactFragment
import kotlinx.coroutines.launch

/**
 * QTV02 · Tổng quan (mẫu Materna Care ADMIN, giữ nguyên chức năng): chọn kỳ Hôm nay / Tuần này / Tháng này,
 * 4 ô số liệu, biểu đồ thu ròng 8 tuần (bấm cột xem chi tiết tuần), việc cần xử lý và lối tắt quản lý nhanh.
 */
class Qtv02OverviewFragment : Fragment() {
    private var _b: FragmentAdminOverviewBinding? = null
    private val b get() = _b!!
    private val host get() = requireActivity() as BaseRoleActivity
    private lateinit var ui: SectionBuilder
    private var period = 2   // 0 hôm nay, 1 tuần này, 2 tháng này
    private var selectedWeek = -1

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentAdminOverviewBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ui = SectionBuilder(this, b.sections)
        period = savedInstanceState?.getInt("period") ?: 2
        b.header.bind(getString(R.string.ov_header_sub)) { showAccountSheet() }
        b.segment.setItems(listOf(getString(R.string.ov_p_today), getString(R.string.ov_p_week), getString(R.string.ov_p_month)), period)
        b.segment.onSelect = { i -> period = i; load() }
    }

    override fun onResume() { super.onResume(); load() }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("period", period) }

    /** Mốc bắt đầu của kỳ đang chọn (UTC): 0h hôm nay, 0h thứ Hai tuần này hoặc 0h ngày 1 của tháng (giờ VN). */
    private fun periodStartUtc(): Long {
        val today = DateUtil.todayVn()
        val day = when (period) {
            0 -> today
            1 -> Math.floorDiv(today + 3, 7L) * 7 - 3
            else -> DateUtil.fromEpochDay(today).let { (y, m, _) -> DateUtil.epochDay(y, m, 1) }
        }
        return day * 86_400_000L - 7 * 3_600_000L
    }

    private fun load() {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val data = QuanTriRepository().overview(periodStartUtc(), System.currentTimeMillis() + 86_400_000L)
                val weeks = loadRevenueWeeks()
                b.state.hide()
                render(data, weeks)
            } catch (e: DbException) {
                ui.clear()
                b.state.render(UiState.Error(e.userMessage, e.kind == DbException.Kind.CONNECTION), onRetry = ::load)
            }
        }
    }

    private fun kpi(row: LinearLayout, label: Int, @DrawableRes icon: Int, value: String, sub: String, progress: Int, last: Boolean, tone: Tone = Tone.PINK, valueColor: Int? = null) {
        val t = ItemKpiTileBinding.inflate(layoutInflater, row, false)
        t.kpLabel.setText(label); t.kpIcon.setImageResource(icon); t.kpValue.text = value; t.kpSub.text = sub
        t.kpIcon.setBackgroundResource(tone.badge); t.kpIcon.imageTintList = ContextCompat.getColorStateList(requireContext(), tone.tint)
        valueColor?.let { t.kpValue.setTextColor(ContextCompat.getColor(requireContext(), it)) }
        t.kpBar.setProgress(progress.coerceIn(0, 100), false)
        t.kpBar.setIndicatorColor(ContextCompat.getColor(requireContext(), if (tone == Tone.MINT) R.color.mint_text else R.color.teal_primary))
        (t.root.layoutParams as LinearLayout.LayoutParams).marginEnd = if (last) 0 else ui.dp(12)
        row.addView(t.root)
    }

    private fun render(d: AdminOverview, weeks: List<WeekData>) {
        if (_b == null) return
        ui.clear()

        // 4 ô số liệu (2 x 2)
        fun row(): LinearLayout = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = ui.dp(12) }
        }
        val r1 = row(); val r2 = row()
        val keep = if (d.collected > 0) (d.net * 100 / d.collected).toInt() else 0
        kpi(r1, R.string.ov_k_revenue, R.drawable.ic_f_card, shortMillions(d.net), getString(R.string.ov_k_revenue_sub, shortMillions(d.collected), shortMillions(d.refunded)), keep, false)
        kpi(r1, R.string.ov_visits, R.drawable.ic_f_pulse, d.visits.toString(), getString(R.string.ov_k_visits_sub), if (d.visits > 0) 100 else 0, true, Tone.MINT)
        kpi(r2, R.string.ov_new_patients, R.drawable.ic_f_user, d.newPatients.toString(), getString(R.string.ov_k_new_sub), if (d.newPatients > 0) 100 else 0, false, Tone.MINT)
        val allRefunds = d.reconciledRefunds + d.pendingRefunds
        kpi(r2, R.string.ov_k_refund, R.drawable.ic_f_swap, getString(R.string.ov_k_refund_value, d.reconciledRefunds), getString(R.string.ov_k_refund_sub, d.pendingRefunds), if (allRefunds > 0) d.reconciledRefunds * 100 / allRefunds else 0, true, Tone.AMBER, R.color.teal_primary)
        b.sections.addView(r1); b.sections.addView(r2)

        // biểu đồ xu hướng
        val card = layoutInflater.inflate(R.layout.card_weekly_chart, b.sections, false)
        card.findViewById<TextView>(R.id.chart_title).setText(R.string.ov_chart_title)
        card.findViewById<TextView>(R.id.chart_chip).setText(R.string.ov_chart_hint)
        card.findViewById<TextView>(R.id.chart_value).text = millionsText(weeks.sumOf { it.net })
        val chart = card.findViewById<WeeklyBarChartView>(R.id.chart)
        chart.bars = weeks.map { WeekBar(it.label, it.collected, it.refunded) }
        chart.selected = selectedWeek
        chart.onSelect = { i -> selectedWeek = i; host.show(Qtv02WeekFragment.newInstance(weeks[i].no)) }
        (card.layoutParams as ViewGroup.MarginLayoutParams).topMargin = 0
        b.sections.addView(card)

        alerts(d)
        quick()
    }

    /** Thẻ "Cần xử lý": mỗi việc có số đếm và nút đi tới màn xử lý. */
    private fun alerts(d: AdminOverview) {
        data class A(@DrawableRes val icon: Int, val title: Int, val sub: String, val count: Int, val action: Int, val tone: Tone, val go: () -> Unit)
        val all = listOf(
            A(R.drawable.ic_f_swap, R.string.ov_refund_title, getString(R.string.ov_refund_sub, d.reconciledRefunds, d.pendingRefunds), d.reconciledRefunds, R.string.ov_a_review, Tone.AMBER) { host.selectTab(3) },
            A(R.drawable.ic_f_user, R.string.ov_assign_title, getString(R.string.ov_assign_sub, d.pendingAssign), d.pendingAssign, R.string.ov_a_detail, Tone.PINK) { host.show(Qtv08AssignFragment()) },
            A(R.drawable.ic_f_phone, R.string.ov_contact_title, getString(R.string.ov_contact_sub, d.pendingContacts), d.pendingContacts, R.string.ov_a_detail, Tone.MINT) { host.show(Lt13ContactFragment.newInstance(readOnly = true)) },
            A(R.drawable.ic_f_shield, R.string.ov_locked_title, getString(R.string.ov_locked_sub, d.lockedAccounts), d.lockedAccounts, R.string.ov_a_detail, Tone.PINK) { host.selectTab(1) },
        ).filter { it.count > 0 }

        val wrap = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundResource(R.drawable.bg_alert_panel); setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(14) }
        }
        val head = layoutInflater.inflate(R.layout.view_alert_head, wrap, false)
        head.findViewById<TextView>(R.id.ah_count).text = if (all.isEmpty()) getString(R.string.ov_none_chip) else getString(R.string.ov_items_chip, all.size)
        wrap.addView(head)
        if (all.isEmpty()) wrap.addView(TextView(requireContext()).apply {
            setText(R.string.ov_none_msg); textSize = 13f; setTextColor(ContextCompat.getColor(context, R.color.text_secondary)); setPadding(ui.dp(4), ui.dp(10), 0, ui.dp(4))
        })
        all.forEach { a ->
            val r = ItemAlertRowBinding.inflate(layoutInflater, wrap, false)
            r.alIcon.setImageResource(a.icon); r.alIcon.setBackgroundResource(a.tone.badge); r.alIcon.imageTintList = ContextCompat.getColorStateList(requireContext(), a.tone.tint)
            r.alTitle.setText(a.title); r.alSub.text = a.sub; r.alCount.text = a.count.toString()
            r.alAction.setText(a.action); r.alAction.setOnClickListener { a.go() }
            wrap.addView(r.root)
        }
        b.sections.addView(wrap)
    }

    /** Quản lý nhanh: mọi chức năng vận hành vẫn mở được từ đây. */
    private fun quick() {
        ui.section(getString(R.string.ov_quick))
        data class Q(@DrawableRes val icon: Int, val label: Int, val tone: Tone, val go: () -> Unit)
        val items = listOf(
            Q(R.drawable.ic_f_user, R.string.ov_q_staff, Tone.PINK) { host.selectTab(1) },
            Q(R.drawable.ic_f_card, R.string.ov_q_services, Tone.AMBER) { host.show(Qtv05ServicesFragment()) },
            Q(R.drawable.ic_f_pill, R.string.ov_q_meds, Tone.MINT) { host.show(Qtv11CatalogFragment()) },
            Q(R.drawable.ic_f_cal, R.string.ov_q_shift, Tone.PINK) { host.selectTab(2) },
            Q(R.drawable.ic_f_swap, R.string.ov_q_assign, Tone.PINK) { host.show(Qtv08AssignFragment()) },
            Q(R.drawable.ic_f_chat, R.string.ov_q_templates, Tone.MINT) { host.show(Qtv10TemplatesFragment()) },
            Q(R.drawable.ic_f_file, R.string.ov_q_audit, Tone.AMBER) { host.show(Qtv13AuditFragment.newInstance("")) },
            Q(R.drawable.ic_f_tool, R.string.ov_q_settings, Tone.PINK) { host.show(Qtv12RulesFragment()) },
        )
        val body = ui.card()
        items.chunked(4).forEach { rowItems ->
            val r = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { q ->
                val cell = ItemUtilCellBinding.inflate(layoutInflater, r, false)
                cell.ucIcon.setImageResource(q.icon); cell.ucIcon.setBackgroundResource(q.tone.badge)
                cell.ucIcon.imageTintList = ContextCompat.getColorStateList(requireContext(), q.tone.tint)
                cell.ucLabel.setText(q.label)
                cell.root.setOnClickListener { q.go() }
                r.addView(cell.root)
            }
            body.addView(r)
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
