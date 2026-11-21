package com.example.app_thongtinyte.feature.patient

import com.example.app_thongtinyte.core.ui.showSheet
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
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
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.CaseFile
import com.example.app_thongtinyte.data.repository.KetQuaBenhNhanRepository
import com.example.app_thongtinyte.data.repository.PatientResult
import com.example.app_thongtinyte.data.repository.PatientResults
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class Bn09ViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val profileId: String = handle["profileId"]!!
    val patientId get() = SessionManager.get(getApplication()).requireUserId()
    val repo = KetQuaBenhNhanRepository()
    private val _state = MutableLiveData<UiState<PatientResults>>(UiState.Loading)
    val state: LiveData<UiState<PatientResults>> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try { UiState.Content(repo.results(patientId, profileId)) }
            catch (e: DbException) { UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION) }
        }
    }
}

/** BN09 · Kết quả khám: chỉ kết quả bác sĩ đã xác nhận, kèm tệp được phép xem; lối tắt sang đơn thuốc và theo dõi. */
class Bn09ResultsFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Bn09ViewModel by viewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bn09_title), subtitle = getString(R.string.bn09_subtitle), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE
        b.hero.bind(getString(R.string.bn09_hero_label), getString(R.string.bn09_hero_title), getString(R.string.bn09_hero_sub), dark = false, icon = R.drawable.ic_file)
        listOf(b.btnPrimary, b.btnSecondary, b.btnThird, b.btnFourth).forEach { it.visibility = View.GONE }
        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.container.removeAllViews()
            if (ok && st is UiState.Content) render(st.data)
        }
    }

    private fun row(title: String, sub: String, icon: Int, warn: Boolean = false, onClick: (() -> Unit)? = null) {
        val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
        bindRow(r, RowItem(title, title, sub, icon, warn))
        onClick?.let { c -> r.root.setOnClickListener { c() } }
        b.container.addView(r.root)
    }

    private fun render(d: PatientResults) {
        d.pending.forEach { p -> row(getString(R.string.bn09_pending_title, TimeUtil.formatDayMonth(p.startUtc)), getString(R.string.bn09_pending_sub), R.drawable.ic_cal, warn = true) }
        if (d.results.isEmpty() && d.pending.isEmpty()) row(getString(R.string.bn09_none_title), getString(R.string.bn09_none_sub), R.drawable.ic_file)
        d.results.forEach { r ->
            val sub = getString(R.string.bn09_result_sub, getString(R.string.doctor_display_name, r.doctorName)) +
                if (r.adjustReason != null) " · " + getString(R.string.bn09_adjusted, r.version) else ""
            row(getString(R.string.bn09_result_title, TimeUtil.formatDayMonth(r.startUtc), r.code), sub, R.drawable.ic_file) { showDetail(r) }
        }
        row(getString(R.string.bn09_rx_row), getString(R.string.bn09_rx_sub), R.drawable.ic_pill) { host.show(Bn10RxFragment.newInstance(vm.profileId)) }
        row(getString(R.string.bn09_ask_row), getString(R.string.bn09_ask_sub), R.drawable.ic_chat) { host.show(Bn14RequestsFragment.newInstance(vm.profileId)) }
        row(getString(R.string.bn09_chart_row), getString(R.string.bn09_chart_sub, vm.profileId), R.drawable.ic_baby) { host.show(Bn11TrackingFragment.newInstance(vm.profileId)) }
    }

    /**
     * Chi tiết một kết quả khám dạng bảng trượt: kết luận nổi bật, kết quả thăm khám, hướng dẫn của bác sĩ,
     * ngày tái khám (kèm số ngày còn lại) và tệp được phép xem; nút "Hỏi bác sĩ" ở cuối.
     */
    private fun showDetail(r: PatientResult) {
        val ctx = requireContext()
        fun block(h: com.example.app_thongtinyte.core.ui.SheetHandle, icon: Int, label: String, body: String, bg: Int, accent: Int) {
            val v = layoutInflater.inflate(R.layout.card_result_block, h.content, false)
            v.setBackgroundResource(bg)
            val c = androidx.core.content.ContextCompat.getColor(ctx, accent)
            v.findViewById<android.widget.ImageView>(R.id.rb_icon).apply { setImageResource(icon); imageTintList = android.content.res.ColorStateList.valueOf(c) }
            v.findViewById<android.widget.TextView>(R.id.rb_label).apply { text = label.uppercase(); setTextColor(c) }
            v.findViewById<android.widget.TextView>(R.id.rb_body).text = body
            h.content.addView(v)
        }
        val who = getString(R.string.doctor_display_name, r.doctorName)
        showSheet(
            getString(R.string.bn09_sheet_title, TimeUtil.formatDayMonth(r.startUtc)),
            subtitle = "$who · ${r.code} · ${getString(R.string.bn09_confirmed)}", icon = R.drawable.ic_f_file,
            primary = R.string.bn09_ask_doctor,
            content = { h ->
                block(h, R.drawable.ic_f_check, getString(R.string.bn09_d_conclusion), r.conclusion, R.drawable.bg_tile_mint, R.color.mint_text)
                r.findings?.takeIf { it.isNotBlank() }?.let { block(h, R.drawable.ic_f_pulse, getString(R.string.bn09_d_findings), it, R.drawable.bg_card_tile, R.color.teal_primary) }
                r.advice?.takeIf { it.isNotBlank() }?.let { block(h, R.drawable.ic_f_heart, getString(R.string.bn09_d_advice), it, R.drawable.bg_badge_soft, R.color.teal_primary) }
                r.followUpDay?.let { day ->
                    val left = day - DateUtil.todayVn()
                    val row = com.example.app_thongtinyte.databinding.ItemTaskRowBinding.inflate(layoutInflater, h.content, false)
                    row.trIcon.setImageResource(R.drawable.ic_f_cal); row.trIcon.setBackgroundResource(R.drawable.bg_badge_amber)
                    row.trIcon.imageTintList = androidx.core.content.ContextCompat.getColorStateList(ctx, R.color.warn_text)
                    row.trTitle.text = getString(R.string.bn09_d_followup); row.trSub.text = DateUtil.formatDmy(day)
                    row.trChip.visibility = View.VISIBLE; row.trChev.visibility = View.GONE
                    row.trChip.text = when { left > 1 -> getString(R.string.moc_in_days, left); left == 1L -> getString(R.string.moc_tomorrow); left == 0L -> getString(R.string.moc_today); else -> getString(R.string.bn09_followup_past) }
                    row.trChip.setBackgroundResource(R.drawable.bg_chip_amber); row.trChip.setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.warn_text))
                    row.root.isClickable = false
                    h.content.addView(row.root)
                }
                r.adjustReason?.let { block(h, R.drawable.ic_f_swap, getString(R.string.bn09_adjusted_label, r.version), it, R.drawable.bg_badge_amber, R.color.warn_text) }
                if (r.files.isNotEmpty()) {
                    val title = android.widget.TextView(ctx).apply {
                        text = getString(R.string.bn09_files, r.files.size); textSize = 13f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                        setTextColor(androidx.core.content.ContextCompat.getColor(ctx, R.color.text_primary)); setPadding(0, (14 * resources.displayMetrics.density).toInt(), 0, 0)
                    }
                    h.content.addView(title)
                    r.files.forEach { f ->
                        val row = com.example.app_thongtinyte.databinding.ItemTaskRowBinding.inflate(layoutInflater, h.content, false)
                        row.trIcon.setImageResource(R.drawable.ic_f_file)
                        row.trTitle.text = f.name
                        row.trSub.text = if (f.size >= 1048576) "%.1f MB".format(f.size / 1048576.0) else "%.1f KB".format(f.size / 1024.0)
                        row.root.setOnClickListener { open(f) }
                        h.content.addView(row.root)
                    }
                }
            },
            onPrimary = { h -> h.dismiss(); host.show(Bn14RequestsFragment.newInstance(vm.profileId)) },
        )
    }

    /** Tải nội dung tệp (kiểm quyền ở repository) về bộ nhớ tạm rồi mở bằng ứng dụng xem tệp của máy. */
    private fun open(f: CaseFile) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val bytes = vm.repo.fileBytes(vm.patientId, f.id)
                if (bytes == null) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), getString(R.string.bn09_file_missing)); return@launch }
                val ctx = requireContext()
                val file = withContext(Dispatchers.IO) {
                    File(ctx.cacheDir, "results").apply { mkdirs() }.let { dir -> File(dir, f.id + "_" + f.name.replace(Regex("[^A-Za-z0-9._-]"), "_")).also { it.writeBytes(bytes) } }
                }
                val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
                try {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, f.mime.ifBlank { "*/*" }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), f.name))
                } catch (e: ActivityNotFoundException) {
                    b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn09_no_viewer))
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object { fun newInstance(profileId: String) = Bn09ResultsFragment().apply { arguments = bundleOf("profileId" to profileId) } }
}
