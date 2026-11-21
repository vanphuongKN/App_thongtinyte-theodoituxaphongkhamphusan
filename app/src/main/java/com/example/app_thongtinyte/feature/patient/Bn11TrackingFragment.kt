package com.example.app_thongtinyte.feature.patient

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.HeroCardView
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.Metric
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.data.repository.EpdsResult
import com.example.app_thongtinyte.data.repository.HoSoThaiKyRepository
import com.example.app_thongtinyte.data.repository.TheoDoiRepository
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMetricBarBinding
import kotlinx.coroutines.launch

data class TrackingData(val profile: PregnancyProfile?, val metrics: List<Metric>, val epds: EpdsResult?, val tasks: List<com.example.app_thongtinyte.data.repository.CareTask>)

class Bn11ViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val profileId: String = handle["profileId"]!!
    val patientId get() = SessionManager.get(getApplication()).requireUserId()
    val repo = TheoDoiRepository()
    private val _state = MutableLiveData<UiState<TrackingData>>(UiState.Loading)
    val state: LiveData<UiState<TrackingData>> = _state

    fun load() {
        viewModelScope.launch {
            if (_state.value !is UiState.Content) _state.value = UiState.Loading
            _state.value = try {
                val profile = HoSoThaiKyRepository().listForPatient(patientId).firstOrNull { it.id == profileId }
                UiState.Content(TrackingData(profile, repo.metrics(patientId, profileId), repo.latestEpds(patientId, profileId), com.example.app_thongtinyte.data.repository.CongViecRepository().forPatient(patientId, profileId)))
            } catch (e: DbException) { UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION) }
        }
    }
}

/** BN11 · Theo dõi thai kỳ: biểu đồ cân nặng thai theo số đo bác sĩ đã kiểm chứng + sàng lọc sức khỏe tinh thần (EPDS). */
class Bn11TrackingFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Bn11ViewModel by viewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bn11_title), subtitle = vm.profileId + " · " + getString(R.string.bn11_subtitle), onBack = { parentFragmentManager.popBackStack() })
        listOf(b.btnSecondary, b.btnThird, b.btnFourth).forEach { it.visibility = View.GONE }
        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.container.removeAllViews()
            b.btnPrimary.visibility = if (ok) View.VISIBLE else View.GONE
            b.hero.visibility = if (ok) View.VISIBLE else View.GONE
            if (ok && st is UiState.Content) render(st.data)
        }
    }

    override fun onResume() { super.onResume(); vm.load() }   // quay lại từ bài sàng lọc → làm mới điểm gần nhất

    private var lastData: TrackingData? = null
    private var kind: com.example.app_thongtinyte.core.util.MetricKind? = null

    private fun render(d: TrackingData) {
        lastData = d
        val latest = d.metrics.lastOrNull { it.weightG != null }
        val age = PregnancyUtil.gestationalAge(d.profile?.lmpDay)
        b.hero.bind(
            getString(R.string.bn11_hero_label),
            getString(R.string.bn11_hero_title, latest?.weightG?.let { "~" + it.toInt() + " g" } ?: getString(R.string.bn11_no_weight), age?.weeks?.toString() ?: "—"),
            getString(R.string.bn11_hero_sub), dark = true, icon = R.drawable.ic_baby,
        )

        addMetricCard(d)
        val ctx = requireContext(); val dp = resources.displayMetrics.density

        // việc theo dõi do bác sĩ giao
        d.tasks.forEach { t ->
            val sub = t.statusLabel + " · " + getString(R.string.bn11_task_due, TimeUtil.formatDateTime(t.dueUtc)) + "\n" + t.guide + (t.note?.let { "\n" + it } ?: "")
            b.container.addView(com.example.app_thongtinyte.databinding.ItemMenuRowBinding.inflate(layoutInflater, b.container, false).also { r ->
                com.example.app_thongtinyte.core.ui.bindRow(r, com.example.app_thongtinyte.core.ui.RowItem(t.id, t.title, sub, R.drawable.ic_file, warn = t.status == "PENDING" && t.note != null))
                if (t.status == "PENDING") r.root.setOnClickListener { askReport(t) }
            }.root)
        }
        b.container.addView(note(getString(R.string.bn11_source_title), getString(R.string.bn11_source_body)))

        // EPDS
        val epdsLine = d.epds?.let { getString(R.string.bn11_epds_last, TimeUtil.formatDayMonth(it.doneUtc), it.score) } ?: getString(R.string.bn11_epds_never)
        b.container.addView(HeroCardView(ctx).apply {
            layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (12 * dp).toInt() }
            bind(getString(R.string.bn11_epds_label), getString(R.string.bn11_epds_title), getString(R.string.bn11_epds_body, epdsLine), dark = true, icon = R.drawable.ic_shield)
        })
        b.btnPrimary.setText(R.string.bn11_epds_start)
        b.btnPrimary.setOnClickListener { host.show(EpdsFragment.newInstance(vm.profileId)) }
    }

    /** Thẻ theo dõi chỉ số: chọn loại chỉ số (chỉ hiện loại đã có số đo), biểu đồ đường theo tuổi thai, giá trị mới nhất và mức thay đổi. */
    private fun addMetricCard(d: TrackingData) {
        val ctx = requireContext(); val dp = resources.displayMetrics.density
        val kinds = com.example.app_thongtinyte.core.util.MetricKind.entries.filter { it.hasData(d.metrics) }
        val card = com.google.android.material.card.MaterialCardView(ctx, null, 0).apply {
            setCardBackgroundColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.surface))
            radius = resources.getDimension(R.dimen.radius_card); cardElevation = 0f
            strokeColor = androidx.core.content.ContextCompat.getColor(ctx, R.color.stroke_soft); strokeWidth = dp.toInt()
            layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (12 * dp).toInt() }
        }
        val inner = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; val pd = (16 * dp).toInt(); setPadding(pd, pd, pd, pd) }
        card.addView(inner); b.container.addView(card)
        if (kinds.isEmpty()) {
            inner.addView(TextView(ctx).apply { text = getString(R.string.bn11_no_metrics); setTextAppearance(R.style.Text_Subtitle) })
            return
        }
        val sel = kind?.takeIf { it in kinds } ?: kinds.first()
        kind = sel

        // chọn loại chỉ số
        val chips = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        kinds.forEach { k ->
            val on = k == sel
            chips.addView(TextView(ctx).apply {
                text = k.label; textSize = 12f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                setBackgroundResource(if (on) R.drawable.bg_chip_pink else R.drawable.bg_chip_grey)
                setTextColor(androidx.core.content.ContextCompat.getColor(ctx, if (on) R.color.teal_primary else R.color.text_secondary))
                setPadding((12 * dp).toInt(), (6 * dp).toInt(), (12 * dp).toInt(), (6 * dp).toInt())
                setOnClickListener { kind = k; b.container.removeAllViews(); lastData?.let { render(it) } }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = (8 * dp).toInt() })
        }
        inner.addView(android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; addView(chips) })

        val list = d.metrics.filter { sel.value(it) != null }
        val last = list.last()
        // giá trị mới nhất + mức thay đổi so với lần đo đầu
        val first = list.first()
        val delta = if (list.size > 1 && sel.second == null) (sel.value(last)!! - sel.value(first)!!) else null
        inner.addView(TextView(ctx).apply {
            text = sel.label + " (" + sel.unit + ")"; setTextAppearance(R.style.Text_Subtitle); setPadding(0, (12 * dp).toInt(), 0, 0)
        })
        inner.addView(TextView(ctx).apply {
            text = sel.format(last).orEmpty() + (delta?.let { "   " + (if (it >= 0) "+" else "−") + com.example.app_thongtinyte.core.util.MetricKind.number(kotlin.math.abs(it), sel.decimals) } ?: "")
            textSize = 26f; setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_primary))
        })
        inner.addView(com.example.app_thongtinyte.core.ui.LineChartView(ctx).apply {
            decimals = sel.decimals
            points = list.map { m -> com.example.app_thongtinyte.core.ui.LinePoint("T" + m.ageDays / 7, sel.value(m)!!, sel.second?.invoke(m)) }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (6 * dp).toInt() }
        })
        val hint = if (sel.second != null) getString(R.string.bn11_bp_legend) else getString(R.string.bn11_chart_note, TimeUtil.formatDayMonth(last.measuredUtc))
        inner.addView(TextView(ctx).apply { text = hint; setTextAppearance(R.style.Text_Subtitle); textSize = 11f; setPadding(0, (8 * dp).toInt(), 0, 0) })

        // các chỉ số khác của lần đo mới nhất
        val others = com.example.app_thongtinyte.core.util.MetricKind.entries.filter { it != sel && it.hasData(d.metrics) }
        if (others.isNotEmpty()) {
            val latest = d.metrics.last()
            val summary = others.mapNotNull { k -> d.metrics.lastOrNull { k.value(it) != null }?.let { m -> k.label + " " + k.format(m) + " " + k.unit } }.joinToString(" · ")
            inner.addView(TextView(ctx).apply { text = getString(R.string.bn11_latest_others, summary); setTextAppearance(R.style.Text_Subtitle); setPadding(0, (8 * dp).toInt(), 0, 0) })
            if (latest.measuredUtc <= 0) Unit
        }
    }

    private fun askReport(t: com.example.app_thongtinyte.data.repository.CareTask) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(t.title).setMessage(getString(R.string.bn11_report_msg))
            .setNegativeButton(R.string.action_close, null).setPositiveButton(R.string.bn11_report_ok) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        when (val r = com.example.app_thongtinyte.data.repository.CongViecRepository().report(vm.patientId, t.id)) {
                            is com.example.app_thongtinyte.data.repository.TaskResult.Done -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bn11_reported)); vm.load() }
                            is com.example.app_thongtinyte.data.repository.TaskResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                        }
                    } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
                }
            }.show()
    }

    private fun note(title: String, body: String): View = com.example.app_thongtinyte.databinding.ItemMenuRowBinding.inflate(layoutInflater, b.container, false).also {
        com.example.app_thongtinyte.core.ui.bindRow(it, com.example.app_thongtinyte.core.ui.RowItem("note", title, body, R.drawable.ic_info))
    }.root

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object { fun newInstance(profileId: String) = Bn11TrackingFragment().apply { arguments = bundleOf("profileId" to profileId) } }
}

/**
 * Bài sàng lọc EPDS 10 câu, mỗi lần một câu. Câu 10 có điểm → lưu cảnh báo khẩn, báo bác sĩ phụ trách và
 * hiện màn khẩn kèm nút gọi phòng khám. Kết quả chỉ bệnh nhân và bác sĩ phụ trách xem; không thay thế chẩn đoán.
 */
class EpdsFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val repo = TheoDoiRepository()
    private val profileId get() = requireArguments().getString("profileId")!!
    private var index = 0
    private var answers = IntArray(10) { -1 }
    private var saving = false
    private var done: EpdsResult? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        savedInstanceState?.let { index = it.getInt("i"); answers = it.getIntArray("a") ?: answers }
        b.appBar.bind(getString(R.string.epds_title), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE
        b.state.hide()
        render()
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("i", index); outState.putIntArray("a", answers) }

    private fun render() {
        b.container.removeAllViews(); b.banner.hide()
        done?.let { renderDone(it); return }
        val questions = resources.getStringArray(R.array.epds_questions)
        val options = resources.getStringArray(resources.getIdentifier("epds_q${index + 1}", "array", requireContext().packageName))
        b.appBar.setSubtitle(getString(R.string.epds_progress, index + 1, 10))
        b.hero.bind(getString(R.string.epds_hero_label, index + 1), questions[index], getString(R.string.epds_hero_sub), dark = false, icon = R.drawable.ic_shield)

        val group = RadioGroup(requireContext()).apply { orientation = RadioGroup.VERTICAL }
        options.forEachIndexed { i, text ->
            group.addView(RadioButton(requireContext()).apply {
                id = View.generateViewId(); this.text = text; textSize = 15f; tag = i
                setPadding(16, 24, 16, 24); isChecked = answers[index] == i
            })
        }
        group.setOnCheckedChangeListener { g, checkedId -> answers[index] = g.findViewById<View>(checkedId).tag as Int; b.btnPrimary.isEnabled = true }
        b.container.addView(group)

        b.btnPrimary.visibility = View.VISIBLE
        b.btnPrimary.isEnabled = answers[index] >= 0 && !saving
        b.btnPrimary.setText(if (index == 9) R.string.epds_finish else R.string.epds_next)
        b.btnPrimary.setOnClickListener { if (index == 9) finish() else { index++; render() } }
        b.btnSecondary.visibility = if (index > 0) View.VISIBLE else View.GONE
        b.btnSecondary.setText(R.string.epds_prev)
        b.btnSecondary.setOnClickListener { index--; render() }
        b.btnThird.visibility = View.GONE; b.btnFourth.visibility = View.GONE
    }

    private fun finish() {
        if (saving || answers.any { it < 0 }) return
        saving = true; b.btnPrimary.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val r = repo.saveEpds(SessionManager.get(requireContext()).requireUserId(), profileId, answers.toList())
                saving = false
                if (r == null) { b.btnPrimary.isEnabled = true; b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), getString(R.string.epds_not_yours)); return@launch }
                done = r; render()
            } catch (e: DbException) {
                saving = false; b.btnPrimary.isEnabled = true
                b.banner.show(FeedbackBanner.Type.ERROR, getString(if (e.kind == DbException.Kind.CONNECTION) R.string.state_offline_title else R.string.state_error_title), e.userMessage)
            }
        }
    }

    private fun renderDone(r: EpdsResult) {
        b.appBar.setSubtitle(getString(R.string.epds_done_subtitle))
        b.btnSecondary.visibility = View.GONE; b.btnThird.visibility = View.GONE; b.btnFourth.visibility = View.GONE
        if (r.urgent) {
            b.hero.bind(getString(R.string.epds_urgent_label), getString(R.string.epds_urgent_title), getString(R.string.epds_urgent_body), dark = true, icon = R.drawable.ic_phone)
            b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.epds_urgent_banner_title), getString(R.string.epds_urgent_banner_body))
            b.btnPrimary.setText(R.string.epds_call)
            b.btnPrimary.setOnClickListener { call() }
            b.btnSecondary.visibility = View.VISIBLE
            b.btnSecondary.setText(R.string.epds_back)
            b.btnSecondary.setOnClickListener { parentFragmentManager.popBackStack() }
        } else {
            b.hero.bind(getString(R.string.epds_done_label), getString(R.string.epds_done_title, r.score), getString(R.string.epds_done_body), dark = false, icon = R.drawable.ic_shield)
            b.btnPrimary.setText(R.string.epds_back)
            b.btnPrimary.setOnClickListener { parentFragmentManager.popBackStack() }
        }
        b.btnPrimary.isEnabled = true; b.btnPrimary.visibility = View.VISIBLE
    }

    private fun call() {
        viewLifecycleOwner.lifecycleScope.launch {
            val phone = try { repo.clinicPhone() } catch (e: DbException) { "" }
            if (phone.isBlank()) { b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.epds_no_phone)); return@launch }
            startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.replace(" ", ""))))
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object { fun newInstance(profileId: String) = EpdsFragment().apply { arguments = bundleOf("profileId" to profileId) } }
}
