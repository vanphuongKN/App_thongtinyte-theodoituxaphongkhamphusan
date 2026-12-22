package com.example.app_thongtinyte.feature.patient

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.data.repository.BookingResult
import com.example.app_thongtinyte.databinding.FragmentBn07BookingBinding
import com.google.android.material.chip.Chip

/** BN07 · Đặt lịch khám: chọn hồ sơ, khung giờ trống, lý do → đặt lịch (transaction, sinh QR). */
class Bn07BookingFragment : Fragment() {
    private var _b: FragmentBn07BookingBinding? = null
    private val b get() = _b!!
    private val vm: Bn07BookingViewModel by viewModels()
    private val appointments: AppointmentsViewModel by activityViewModels()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentBn07BookingBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(title = getString(R.string.bn07_title), onBack = { parentFragmentManager.popBackStack() })
        b.btnCreateProfile.setOnClickListener { CreateProfileSheet().show(parentFragmentManager, "create_profile") }
        // Kết quả từ bottom sheet "Tạo hồ sơ" (Fragment Result API – bài 7)
        parentFragmentManager.setFragmentResultListener(CreateProfileSheet.RESULT_KEY, viewLifecycleOwner) { _, bundle ->
            bundle.getString(CreateProfileSheet.RESULT_ID)?.let(vm::onProfileCreated)
        }

        b.slotPicker.onSelectionChanged = { vm.selectedSlotId = it?.id }
        b.btnConfirm.setOnClickListener { submit() }

        vm.form.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.form.visibility = if (ok) View.VISIBLE else View.GONE
            if (st is UiState.Content) renderForm(st.data)
        }
        vm.slots.observe(viewLifecycleOwner) { b.slotPicker.setSlots(it, vm.selectedSlotId) }
        vm.booking.observe(viewLifecycleOwner) { render(it) }
        autoRefresh { vm.refreshSlots() }
    }

    private fun renderForm(f: BookingForm) {
        val doc = f.doctor
        b.appBar.setSubtitle(listOfNotNull(getString(R.string.doctor_display_name, doc.name), doc.room).joinToString(" · "))
        b.docName.text = getString(R.string.doctor_display_name, doc.name)
        b.docMeta.text = listOfNotNull(doc.specialty, doc.room).joinToString(" · ")
        b.docAvatar.text = doc.initials
        b.boxService.boxLabel.setText(R.string.bn07_service_label)
        b.boxService.boxValue.text = "${f.service.name} · ${formatVnd(f.service.price)}"
        renderProfiles(f.profiles)
    }

    private fun renderProfiles(profiles: List<PregnancyProfile>) {
        b.profileChips.removeAllViews()
        b.profileHint.visibility = if (profiles.isEmpty()) View.VISIBLE else View.GONE
        profiles.forEach { p ->
            val status = getString(if (p.confirmed) R.string.bn07_profile_confirmed else R.string.bn07_profile_unconfirmed)
            val chip = layoutInflater.inflate(R.layout.chip_filter, b.profileChips, false) as Chip
            chip.text = getString(R.string.bn07_profile_chip, p.name, status)
            chip.isChecked = p.id == vm.selectedProfileId
            chip.setOnClickListener { vm.selectedProfileId = if (chip.isChecked) p.id else null }
            b.profileChips.addView(chip)
        }
    }

    private fun submit() {
        b.banner.hide()
        when {
            vm.selectedProfileId == null ->
                b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn07_pick_profile))
            vm.selectedSlotId == null ->
                b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn07_pick_slot))
            else -> vm.book(b.etReason.text?.toString())
        }
    }

    private fun render(st: BookingUi) {
        val submitting = st is BookingUi.Submitting
        b.btnConfirm.isEnabled = !submitting
        b.btnConfirm.setText(if (submitting) R.string.bn07_confirming else R.string.bn07_confirm)
        when (st) {
            is BookingUi.Done -> {
                vm.consumeBooking()
                when (val r = st.result) {
                    is BookingResult.Success -> {
                        appointments.announce(
                            Announcement(FeedbackBanner.Type.SUCCESS, getString(R.string.bn08_booked_title),
                                getString(R.string.bn08_booked_message), openAppointmentId = r.appointmentId)
                        )
                        (requireActivity() as BaseRoleActivity).selectTab(1)
                    }
                    BookingResult.SlotTaken -> {
                        b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn07_slot_taken_title), getString(R.string.bn07_slot_taken_message))
                        vm.selectedSlotId = null
                        vm.reloadSlots()
                    }
                    is BookingResult.NotAllowed ->
                        b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.bn07_not_allowed_title), r.message)
                }
            }
            is BookingUi.Failed -> {
                vm.consumeBooking()
                b.banner.show(FeedbackBanner.Type.ERROR, getString(if (st.offline) R.string.state_offline_title else R.string.state_error_title), st.message)
            }
            else -> Unit
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        fun newInstance(serviceId: String, doctorId: String) =
            Bn07BookingFragment().apply { arguments = bundleOf("serviceId" to serviceId, "doctorId" to doctorId) }
    }
}
