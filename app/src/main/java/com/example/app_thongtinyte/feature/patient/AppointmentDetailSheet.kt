package com.example.app_thongtinyte.feature.patient

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.util.QrUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.Appointment
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.databinding.DialogCancelBinding
import com.example.app_thongtinyte.databinding.ItemInfoBoxBinding
import com.example.app_thongtinyte.databinding.SheetAppointmentDetailBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment

/** Chi tiết một lịch khám: mã QR check-in, số thứ tự chờ, dời / hủy lịch. */
class AppointmentDetailSheet : BottomSheetDialogFragment() {
    private var _b: SheetAppointmentDetailBinding? = null
    private val b get() = _b!!
    private val vm: AppointmentsViewModel by activityViewModels()
    private val appointmentId get() = requireArguments().getString(ARG_ID)!!

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetAppointmentDetailBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        vm.state.observe(viewLifecycleOwner) { st ->
            b.state.render(st, onRetry = vm::reload)
            b.body.visibility = View.GONE
            if (st is UiState.Content) {
                val a = st.data.firstOrNull { it.id == appointmentId }
                if (a == null) dismissAllowingStateLoss() else show(a)
            }
        }
        vm.busy.observe(viewLifecycleOwner) { busy ->
            b.btnCancel.isEnabled = !busy
            b.btnReschedule.isEnabled = !busy
        }
        vm.outcome.observe(viewLifecycleOwner) { ev ->
            val o = ev?.consume() ?: return@observe
            if (o.kind != ActionOutcome.Kind.CANCEL || o.appointmentId != appointmentId) return@observe
            when (val r = o.result) {
                ChangeResult.Success -> {
                    vm.announce(Announcement(FeedbackBanner.Type.INFO, getString(R.string.bn08_cancelled_title), getString(R.string.bn08_cancelled_message)))
                    dismissAllowingStateLoss()
                }
                is ChangeResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                null -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_offline_title), o.error.orEmpty())
            }
        }
    }

    private fun show(a: Appointment) {
        b.body.visibility = View.VISIBLE
        b.shTitle.text = a.serviceName
        b.shStatus.text = AppointmentUi.statusText(a)

        b.details.removeAllViews()
        fun row(labelRes: Int, value: String) {
            val box = ItemInfoBoxBinding.inflate(layoutInflater, b.details, false)
            box.boxLabel.setText(labelRes); box.boxValue.text = value
            b.details.addView(box.root)
        }
        row(R.string.detail_time, AppointmentUi.whenText(a))
        row(R.string.detail_doctor, AppointmentUi.doctorText(requireContext(), a))
        row(R.string.detail_profile, a.profileName)
        row(R.string.detail_service, "${a.serviceName} · ${formatVnd(a.price)}")
        a.reason?.takeIf { it.isNotBlank() }?.let { row(R.string.detail_reason, it) }

        // QR chỉ hiện khi lịch còn hiệu lực (chưa khám xong / chưa hủy)
        val active = a.status == LichKhamStatus.BOOKED || a.status == LichKhamStatus.CHECKED_IN || a.status == LichKhamStatus.IN_PROGRESS
        b.cardQr.visibility = if (active && a.qrToken != null) View.VISIBLE else View.GONE
        a.qrToken?.let { b.imgQr.setImageBitmap(QrUtil.bitmap(it, 640)) }
        b.qrCaption.text = getString(R.string.detail_qr_caption, AppointmentUi.shortCode(a))

        // thứ tự chờ sau check-in
        if (a.queueNo != null) {
            b.queueInfo.visibility = View.VISIBLE
            b.queueInfo.text = buildString {
                append(getString(R.string.detail_queue, a.queueNo))
                append(" · ")
                append(a.servingNo?.let { getString(R.string.detail_serving, it) } ?: getString(R.string.detail_waiting))
            }
        } else b.queueInfo.visibility = View.GONE

        // dời / hủy chỉ khi chưa check-in
        val editable = a.status == LichKhamStatus.BOOKED
        b.btnReschedule.visibility = if (editable) View.VISIBLE else View.GONE
        b.btnCancel.visibility = if (editable) View.VISIBLE else View.GONE
        b.btnReschedule.setOnClickListener {
            dismissAllowingStateLoss()
            RescheduleSheet.show(parentFragmentManager, a.id)
        }
        b.btnCancel.setOnClickListener { askCancel(a) }
    }

    private fun askCancel(a: Appointment) {
        val dlg = DialogCancelBinding.inflate(layoutInflater)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.cancel_title)
            .setView(dlg.root)
            .setNegativeButton(R.string.cancel_keep, null)
            .setPositiveButton(R.string.cancel_confirm, null)
            .create().also { d ->
                d.setOnShowListener {
                    // tự xử lý nút để giữ hộp thoại khi thiếu lý do
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val reason = dlg.etReason.text?.toString().orEmpty().trim()
                        if (reason.isEmpty()) dlg.tilReason.error = getString(R.string.cancel_reason_required)
                        else { d.dismiss(); vm.cancel(a.id, reason) }
                    }
                }
            }.show()
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        private const val ARG_ID = "id"
        fun show(fm: FragmentManager, appointmentId: String) {
            if (fm.findFragmentByTag("apt_detail") != null) return
            AppointmentDetailSheet().apply { arguments = bundleOf(ARG_ID to appointmentId) }.show(fm, "apt_detail")
        }
    }
}
