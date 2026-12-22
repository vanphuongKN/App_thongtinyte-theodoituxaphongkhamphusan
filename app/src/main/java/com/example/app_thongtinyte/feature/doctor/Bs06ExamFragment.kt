package com.example.app_thongtinyte.feature.doctor

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.data.model.BenhAn
import com.example.app_thongtinyte.data.model.DoctorCase
import com.example.app_thongtinyte.databinding.DialogCancelBinding
import com.example.app_thongtinyte.databinding.FragmentBs06ExamBinding
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.snackbar.Snackbar

/** BS06 · Ca khám & kết quả: ghi triệu chứng/kết quả/kết luận, lưu nháp, xác nhận, điều chỉnh có phiên bản. */
class Bs06ExamFragment : Fragment() {
    private var _b: FragmentBs06ExamBinding? = null
    private val b get() = _b!!
    private val vm: Bs06ExamViewModel by viewModels()
    private val host get() = requireActivity() as BaseRoleActivity
    private var data: ExamData? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentBs06ExamBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bs06_title), onBack = { parentFragmentManager.popBackStack() })
        bindRow(b.rowRx, RowItem("rx", getString(R.string.bs06_rx_row), getString(R.string.bs06_rx_sub), R.drawable.ic_pill))
        bindRow(b.rowMetrics, RowItem("metrics", getString(R.string.bs06_metrics_row), getString(R.string.bs06_metrics_sub), R.drawable.ic_chart))
        bindRow(b.rowHistory, RowItem("history", getString(R.string.bs13_row), getString(R.string.bs13_row_sub), R.drawable.ic_file))
        b.rowHistory.root.setOnClickListener { data?.let { host.show(Bs13HistoryFragment.newInstance(it.case.appointmentId)) } }
        b.rowRx.root.setOnClickListener { data?.let { host.show(Bs08RxFragment.newInstance(it.case.appointmentId)) } }
        b.rowMetrics.root.setOnClickListener { data?.let { host.show(Bs07MetricsFragment.newInstance(it.case.appointmentId)) } }

        b.etFollowup.setOnClickListener { pickFollowUp() }
        b.btnSaveDraft.setOnClickListener { b.banner.hide(); vm.saveDraft(form()) }
        b.btnSign.setOnClickListener { sign() }
        b.btnAdjust.setOnClickListener { askAdjust() }
        b.btnComplete.setOnClickListener { data?.let { host.show(Bs09CompleteFragment.newInstance(it.case.appointmentId)) } }

        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.content.visibility = if (ok) View.VISIBLE else View.GONE
            if (st is UiState.Content) { data = st.data; render(st.data) }
        }
        vm.busy.observe(viewLifecycleOwner) { busy ->
            b.btnSaveDraft.isEnabled = !busy; b.btnSign.isEnabled = !busy; b.btnAdjust.isEnabled = !busy
            b.btnSaveDraft.setText(if (busy) R.string.bs06_saving else R.string.bs06_save_draft)
        }
        vm.action.observe(viewLifecycleOwner) { ev -> ev?.consume()?.let(::onAction) }
    }

    private fun form() = ExamForm(
        b.etSymptoms.text?.toString().orEmpty(), b.etFindings.text?.toString().orEmpty(),
        b.etConclusion.text?.toString().orEmpty(), b.etAdvice.text?.toString().orEmpty(), vm.followUpDay,
    )

    private fun sign() {
        b.banner.hide()
        val f = form()
        if (f.conclusion.isBlank()) { b.tilConclusion.error = getString(R.string.bs06_conclusion_required); return }
        b.tilConclusion.error = null
        vm.sign(f)
    }

    private fun render(d: ExamData) {
        val c = d.case
        val r = d.record
        b.appBar.setSubtitle("${c.code} · ${c.patientName}")
        val signed = r?.isSigned == true
        b.hero.bind(
            label = getString(R.string.bs06_hero_label, c.code),
            title = getString(R.string.bs06_hero_title),
            info = if (signed) getString(R.string.bs06_hero_sub_signed, r!!.version) else getString(R.string.bs06_hero_sub_draft),
            pill = when { r == null -> getString(R.string.bs06_pill_none); signed -> getString(R.string.bs06_pill_signed); else -> getString(R.string.bs06_pill_draft) },
            dark = false, icon = R.drawable.ic_file,
        )
        bindRow(b.rowStatus, RowItem("st", getString(R.string.bs06_status_label),
            if (signed) getString(R.string.bs06_status_signed) else getString(R.string.bs06_status_draft), R.drawable.ic_file))

        // đổ dữ liệu vào ô nhập MỘT lần (không ghi đè chữ đang gõ khi xoay máy)
        if (!vm.formInitialized) {
            vm.formInitialized = true
            b.etSymptoms.setText(r?.symptoms ?: c.reason.orEmpty())
            b.etFindings.setText(r?.findings.orEmpty())
            b.etConclusion.setText(r?.conclusion.orEmpty())
            b.etAdvice.setText(r?.advice.orEmpty())
            vm.followUpDay = r?.followUpDay
        }
        showFollowUp()

        val inProgress = c.status == LichKhamStatus.IN_PROGRESS
        val editable = inProgress && !signed
        listOf(b.etSymptoms, b.etFindings, b.etConclusion, b.etAdvice).forEach { it.isEnabled = editable }
        b.etFollowup.isEnabled = editable
        b.btnSaveDraft.visibility = if (editable) View.VISIBLE else View.GONE
        b.btnSign.visibility = if (editable) View.VISIBLE else View.GONE
        b.btnAdjust.visibility = if (signed && inProgress) View.VISIBLE else View.GONE
        b.btnComplete.visibility = if (inProgress) View.VISIBLE else View.GONE
        if (!inProgress && c.status != LichKhamStatus.COMPLETED) b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bs06_not_started))
    }

    private fun showFollowUp() {
        b.etFollowup.setText(vm.followUpDay?.let { DateUtil.formatDmy(it) }.orEmpty())
    }

    private fun pickFollowUp() {
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.bs06_followup_pick)
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointForward.now()).build())
            .apply { vm.followUpDay?.let { setSelection(it * 86_400_000L) } }.build()
        picker.addOnPositiveButtonClickListener { millis ->
            vm.followUpDay = Math.floorDiv(millis, 86_400_000L); showFollowUp()
        }
        picker.show(childFragmentManager, "followup")
    }

    private fun askAdjust() {
        val dlg = DialogCancelBinding.inflate(layoutInflater)
        dlg.tilReason.hint = getString(R.string.bs06_adjust_reason)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.bs06_adjust_title).setMessage(R.string.bs06_adjust_note).setView(dlg.root)
            .setNegativeButton(R.string.action_close, null).setPositiveButton(R.string.bs06_adjust, null)
            .create().also { d ->
                d.setOnShowListener {
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val reason = dlg.etReason.text?.toString().orEmpty().trim()
                        if (reason.isEmpty()) dlg.tilReason.error = getString(R.string.bs06_adjust_reason_required)
                        else { d.dismiss(); vm.startAdjustment(reason) }
                    }
                }
            }.show()
    }

    private fun onAction(a: ExamAction) {
        when (a) {
            is ExamAction.Saved -> b.banner.show(FeedbackBanner.Type.INFO, getString(R.string.bs06_saved))
            is ExamAction.Signed -> b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bs06_signed_ok))
            is ExamAction.AdjustStarted -> b.banner.show(FeedbackBanner.Type.INFO, getString(R.string.bs06_adjust_started))
            is ExamAction.Rejected -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), a.message)
            is ExamAction.Failed -> {
                b.banner.show(FeedbackBanner.Type.ERROR, getString(if (a.offline) R.string.state_offline_title else R.string.state_error_title), a.message)
                Snackbar.make(b.root, a.message, Snackbar.LENGTH_INDEFINITE).setAction(R.string.bs06_retry_save) { a.retry() }.show()
            }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        fun newInstance(appointmentId: String) = Bs06ExamFragment().apply { arguments = bundleOf("appointmentId" to appointmentId) }
    }

}
