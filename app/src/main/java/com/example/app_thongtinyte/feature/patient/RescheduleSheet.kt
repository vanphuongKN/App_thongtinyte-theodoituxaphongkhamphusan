package com.example.app_thongtinyte.feature.patient

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.databinding.SheetRescheduleBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.launch

/** Dời lịch: chọn khung giờ mới của cùng bác sĩ. Lỗi (khung kín, quá sát giờ) hiện ngay, lịch cũ được giữ nguyên. */
class RescheduleSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetRescheduleBinding? = null
    private val b get() = _b!!
    private val vm: AppointmentsViewModel by activityViewModels()
    private val appointmentId get() = requireArguments().getString(ARG_ID)!!

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetRescheduleBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val a = (vm.state.value as? UiState.Content)?.data?.firstOrNull { it.id == appointmentId }
        if (a == null) { dismissAllowingStateLoss(); return }
        b.rsCurrent.text = getString(R.string.reschedule_current, AppointmentUi.whenText(a))

        b.slotPicker.onSelectionChanged = { b.btnConfirm.isEnabled = it != null && vm.busy.value != true }
        b.btnConfirm.setOnClickListener {
            val slot = b.slotPicker.selectedSlot ?: return@setOnClickListener
            b.banner.hide()
            vm.reschedule(a.id, slot.id)
        }
        vm.busy.observe(viewLifecycleOwner) { busy ->
            b.btnConfirm.isEnabled = !busy && b.slotPicker.selectedSlot != null
            b.btnConfirm.setText(if (busy) R.string.bn07_confirming else R.string.action_confirm_reschedule)
        }
        vm.outcome.observe(viewLifecycleOwner) { ev ->
            val o = ev?.consume() ?: return@observe
            if (o.kind != ActionOutcome.Kind.RESCHEDULE || o.appointmentId != a.id) return@observe
            when (val r = o.result) {
                ChangeResult.Success -> {
                    vm.announce(Announcement(FeedbackBanner.Type.SUCCESS, getString(R.string.bn08_rescheduled_title), getString(R.string.bn08_rescheduled_message), openAppointmentId = a.id))
                    dismissAllowingStateLoss()
                }
                is ChangeResult.NotAllowed -> { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message); loadSlots(a) }
                null -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_offline_title), o.error.orEmpty())
            }
        }
        loadSlots(a)
    }

    private fun loadSlots(a: com.example.app_thongtinyte.data.model.Appointment) {
        b.state.showLoading()
        b.slotPicker.visibility = View.GONE
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val slots = vm.slotsForReschedule(a)
                b.state.hide()
                b.slotPicker.visibility = View.VISIBLE
                b.slotPicker.setSlots(slots)
            } catch (e: DbException) {
                b.state.showOffline(e.userMessage) { loadSlots(a) }
            }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        private const val ARG_ID = "id"
        fun show(fm: FragmentManager, appointmentId: String) {
            RescheduleSheet().apply { arguments = bundleOf(ARG_ID to appointmentId) }.show(fm, "reschedule")
        }
    }
}
