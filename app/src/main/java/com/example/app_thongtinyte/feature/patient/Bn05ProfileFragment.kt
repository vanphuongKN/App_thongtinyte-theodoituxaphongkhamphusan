package com.example.app_thongtinyte.feature.patient

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.ChoiceItem
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.PregnancyHeroView
import com.example.app_thongtinyte.core.ui.SectionBuilder
import com.example.app_thongtinyte.core.ui.Tone
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.chooseSheet
import com.example.app_thongtinyte.core.ui.infoSheet
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.databinding.FragmentTabPageBinding

/**
 * BN05 · Thai kỳ (Figma UX 03 · P03): chọn hồ sơ, thẻ thai kỳ, mốc khuyến nghị theo tuần (đã xong / hiện tại / sắp tới),
 * lối vào theo dõi chỉ số, kết quả khám, đơn thuốc và sàng lọc tinh thần.
 */
class Bn05ProfileFragment : Fragment() {
    private var _b: FragmentTabPageBinding? = null
    private val b get() = _b!!
    private val vm: PregnancyViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity
    private lateinit var ui: SectionBuilder

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentTabPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ui = SectionBuilder(this, b.sections)
        b.brand.bind(getString(R.string.bn05_title_short), getString(R.string.bn05_hdr_sub),
            onBell = { host.show(Bn17NotificationsFragment()) }, onAvatar = { host.selectTab(3) })
        parentFragmentManager.setFragmentResultListener(CreateProfileSheet.RESULT_KEY, viewLifecycleOwner) { _, bundle ->
            bundle.getString(CreateProfileSheet.RESULT_ID)?.let { id ->
                vm.onCreated(id)
                b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bn05_created_title), getString(R.string.bn05_created_message))
            }
        }
        vm.state.observe(viewLifecycleOwner) { render() }
        vm.selectedId.observe(viewLifecycleOwner) { render() }
        if (savedInstanceState == null) vm.reload()
    }

    private fun render() {
        if (_b == null) return
        val st = vm.state.value
        ui.clear()
        if (st is UiState.Empty) {
            b.state.showEmpty(getString(R.string.bn05_empty_title), getString(R.string.bn05_empty_message))
            ui.singleRow(R.drawable.ic_f_plus, getString(R.string.bn05_new_profile), getString(R.string.bn05_empty_message)) { CreateProfileSheet().show(parentFragmentManager, "create_profile") }
            return
        }
        b.state.render(st ?: UiState.Loading, onRetry = vm::reload)
        if (st !is UiState.Content) return
        val p = vm.selected() ?: return
        val profiles = st.data

        profileBar(p, profiles)

        val hero = PregnancyHeroView(requireContext())
        hero.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = ui.dp(12) }
        hero.bind(p, home = false)
        b.sections.addView(hero)

        ui.section(getString(R.string.bn05_milestones_title))
        milestones(PregnancyUtil.gestationalAge(p.lmpDay)?.weeks)
        b.sections.addView(TextView(requireContext()).apply {
            setText(R.string.bn05_milestones_note); textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary)); setPadding(ui.dp(4), ui.dp(8), 0, 0)
        })

        ui.section(getString(R.string.bn05_follow_title))
        ui.card().let { c ->
            ui.row(c, R.drawable.ic_f_chart, getString(R.string.bn05_metrics), getString(R.string.bn05_metrics_sub)) { host.show(Bn11TrackingFragment.newInstance(p.id)) }
            ui.row(c, R.drawable.ic_f_file, getString(R.string.bn05_results), getString(R.string.bn05_results_sub), Tone.MINT) { host.show(Bn09ResultsFragment.newInstance(p.id)) }
            ui.row(c, R.drawable.ic_f_pill, getString(R.string.bn05_rx), getString(R.string.bn05_rx_sub), Tone.AMBER) { host.show(Bn10RxFragment.newInstance(p.id)) }
            ui.row(c, R.drawable.ic_f_smile, getString(R.string.bn05_mind), getString(R.string.bn05_mind_sub)) { host.show(Bn11TrackingFragment.newInstance(p.id)) }
            ui.row(c, R.drawable.ic_f_monitor, getString(R.string.moc_title), getString(R.string.moc_subtitle), Tone.MINT) { host.show(Bn16MocFragment.forPatient()) }
        }

        val notes = listOfNotNull(
            p.history?.takeIf { it.isNotBlank() }?.let { getString(R.string.bn05_history_note) + ": " + it },
            p.allergy?.takeIf { it.isNotBlank() }?.let { getString(R.string.bn05_allergy_note) + ": " + it },
        )
        if (notes.isNotEmpty()) {
            ui.section(getString(R.string.bn05_notes_title))
            ui.card().let { c -> notes.forEach { ui.row(c, R.drawable.ic_f_file, it, null, chev = false) } }
        }
    }

    /** Thanh chọn hồ sơ (bấm để đổi nếu có nhiều hồ sơ) + nút thêm hồ sơ. */
    private fun profileBar(p: PregnancyProfile, profiles: List<PregnancyProfile>) {
        val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
        val pill = TextView(requireContext()).apply {
            text = p.name + (if (p.confirmed) "" else " · " + getString(R.string.bn05_unconfirmed)); textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            setBackgroundResource(R.drawable.bg_seg); gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(ui.dp(16), 0, ui.dp(16), 0)
            if (profiles.size > 1) {
                setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.ic_f_chev, 0)
                compoundDrawableTintList = ContextCompat.getColorStateList(context, R.color.text_secondary)
                setOnClickListener {
                    chooseSheet(getString(R.string.bn05_pick_profile), profiles.map { ChoiceItem(it.name, if (it.confirmed) getString(R.string.bn05_confirmed) else getString(R.string.bn05_unconfirmed), R.drawable.ic_baby) }, icon = R.drawable.ic_baby) { i -> vm.select(profiles[i].id) }
                }
            }
        }
        row.addView(pill, LinearLayout.LayoutParams(0, ui.dp(48), 1f))
        row.addView(TextView(requireContext()).apply {
            setText(R.string.bn05_add_profile); textSize = 14f; typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(context, R.color.teal_primary)); gravity = android.view.Gravity.CENTER
            setPadding(ui.dp(16), 0, ui.dp(4), 0)
            // mỗi mẹ chỉ có một thai kỳ đang theo dõi: còn hồ sơ chưa kết thúc thì báo rõ lý do thay vì mở biểu mẫu
            setOnClickListener {
                if (profiles.isNotEmpty()) infoSheet(getString(R.string.bn05_one_active_title), com.example.app_thongtinyte.data.repository.HoSoThaiKyRepository.ACTIVE_EXISTS_MESSAGE, R.drawable.ic_baby)
                else CreateProfileSheet().show(parentFragmentManager, "create_profile")
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ui.dp(48)))
        b.sections.addView(row)
    }

    private fun milestones(weeks: Int?) {
        val c = ui.card()
        MILESTONES.forEach { m ->
            val range = if (m.from == m.to) getString(R.string.bn05_week_single, m.from) else getString(R.string.bn05_week_range, m.from, m.to)
            val state = when { weeks == null -> 2; weeks > m.to -> 0; weeks >= m.from -> 1; else -> 2 }
            val (icon, tone) = when (state) { 0 -> R.drawable.ic_f_check to Tone.MINT; 1 -> R.drawable.ic_f_heart to Tone.PINK; else -> R.drawable.ic_f_cal to Tone.PINK }
            val r = ui.row(c, icon, m.note, range, tone,
                chip = when (state) { 0 -> getString(R.string.bn05_done); 1 -> getString(R.string.bn05_now); else -> null },
                chipTone = if (state == 0) Tone.MINT else Tone.PINK)
            if (state == 2) r.trIcon.alpha = 0.45f
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        /** Mốc theo dõi trong thai kỳ (nội dung chuyên môn lấy theo Figma): (từ tuần, đến tuần, tiêu đề). */
        data class Milestone(val from: Int, val to: Int, val note: String)
        val MILESTONES = listOf(
            Milestone(11, 13, "Siêu âm đo độ mờ da gáy, sàng lọc quý I"),
            Milestone(20, 22, "Siêu âm hình thái học"),
            Milestone(24, 28, "Nghiệm pháp dung nạp đường huyết"),
            Milestone(32, 32, "Siêu âm đánh giá tăng trưởng"),
            Milestone(36, 37, "Xét nghiệm GBS, chuẩn bị sinh"),
        )
    }
}
