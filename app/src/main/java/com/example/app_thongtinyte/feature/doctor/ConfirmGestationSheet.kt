package com.example.app_thongtinyte.feature.doctor

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.HoSoBacSiRepository
import com.example.app_thongtinyte.databinding.SheetConfirmGestationBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import kotlinx.coroutines.launch

/** Xác nhận / điều chỉnh tuổi thai: căn cứ + lý do là BẮT BUỘC (lưu lịch sử thay đổi). */
class ConfirmGestationSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetConfirmGestationBinding? = null
    private val b get() = _b!!
    private var lmpDay: Long? = null
    private val repo = HoSoBacSiRepository()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetConfirmGestationBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        lmpDay = savedInstanceState?.getLong("lmp")?.takeIf { it != Long.MIN_VALUE }
            ?: requireArguments().getLong(ARG_LMP, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }
        lmpDay?.let { b.etLmp.setText(DateUtil.formatDmy(it)) }
        b.etLmp.setOnClickListener { pickDate() }
        b.btnSave.setOnClickListener { save() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putLong("lmp", lmpDay ?: Long.MIN_VALUE)
    }

    private fun pickDate() {
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.gest_lmp)
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointBackward.now()).build())
            .apply { lmpDay?.let { setSelection(it * 86_400_000L) } }.build()
        picker.addOnPositiveButtonClickListener { millis ->
            lmpDay = Math.floorDiv(millis, 86_400_000L)
            b.etLmp.setText(DateUtil.formatDmy(lmpDay!!)); b.tilLmp.error = null
        }
        picker.show(childFragmentManager, "gest_lmp")
    }

    private fun save() {
        val basis = b.etBasis.text?.toString().orEmpty().trim()
        val reason = b.etReason.text?.toString().orEmpty().trim()
        b.tilLmp.error = if (lmpDay == null) getString(R.string.gest_err_lmp) else null
        b.tilBasis.error = if (basis.isEmpty()) getString(R.string.gest_err_basis) else null
        b.tilReason.error = if (reason.isEmpty()) getString(R.string.gest_err_reason) else null
        val lmp = lmpDay
        if (lmp == null || basis.isEmpty() || reason.isEmpty()) return
        b.btnSave.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = repo.confirmGestation(SessionManager.get(requireContext()).requireUserId(), requireArguments().getString(ARG_PROFILE)!!, lmp, null, basis, reason)) {
                    ChangeResult.Success -> {
                        parentFragmentManager.setFragmentResult(RESULT_KEY, bundleOf())
                        dismissAllowingStateLoss()
                    }
                    is ChangeResult.NotAllowed -> { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message); b.btnSave.isEnabled = true }
                }
            } catch (e: DbException) {
                b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_offline_title), e.userMessage); b.btnSave.isEnabled = true
            }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        const val RESULT_KEY = "gestation_confirmed"
        private const val ARG_PROFILE = "profile"
        private const val ARG_LMP = "lmp"
        fun show(fm: FragmentManager, profileId: String, lmpDay: Long?) {
            ConfirmGestationSheet().apply {
                arguments = bundleOf(ARG_PROFILE to profileId, ARG_LMP to (lmpDay ?: Long.MIN_VALUE))
            }.show(fm, "confirm_gestation")
        }
    }
}
