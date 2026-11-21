package com.example.app_thongtinyte.feature.patient

import android.app.Application
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.DateUtil.todayVn
import com.example.app_thongtinyte.data.repository.HoSoThaiKyRepository
import com.example.app_thongtinyte.databinding.SheetCreateProfileBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import kotlinx.coroutines.launch

/** Trạng thái lưu hồ sơ. */
sealed interface ProfileSaveUi {
    data object Idle : ProfileSaveUi
    data object Saving : ProfileSaveUi
    data class Saved(val id: String) : ProfileSaveUi
    data class Failed(val message: String) : ProfileSaveUi
}

class CreateProfileViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = HoSoThaiKyRepository()
    private val _ui = MutableLiveData<Event<ProfileSaveUi>>(Event(ProfileSaveUi.Idle))
    val ui: LiveData<Event<ProfileSaveUi>> = _ui
    private val _saving = MutableLiveData(false)
    val saving: LiveData<Boolean> = _saving

    /** Ngày kinh cuối đã chọn (epoch day) – giữ khi xoay máy. */
    var lmpDay: Long? = null

    fun save(name: String, history: String?, allergy: String?, note: String?, forPatientId: String? = null) {
        if (_saving.value == true) return
        _saving.value = true
        viewModelScope.launch {
            val res = try {
                SessionManager.get(getApplication()).requireUserId().let { me ->
                    ProfileSaveUi.Saved(repo.create(forPatientId ?: me, name, lmpDay, history, allergy, note, actorId = me))
                }
            } catch (e: DbException) {
                ProfileSaveUi.Failed(e.userMessage)
            }
            _saving.value = false
            _ui.value = Event(res)
        }
    }
}

/** Bottom sheet tạo hồ sơ thai kỳ. Trả kết quả bằng Fragment Result API (khóa [RESULT_KEY], mã hồ sơ [RESULT_ID]). */
class CreateProfileSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetCreateProfileBinding? = null
    private val b get() = _b!!
    private val vm: CreateProfileViewModel by viewModels()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetCreateProfileBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        vm.lmpDay?.let { b.etLmp.setText(DateUtil.formatDmy(it)) }
        b.etLmp.setOnClickListener { pickDate() }
        b.tilLmp.setEndIconOnClickListener { pickDate() }
        b.btnSave.setOnClickListener { submit() }

        vm.saving.observe(viewLifecycleOwner) {
            b.btnSave.isEnabled = !it
            b.btnSave.setText(if (it) R.string.profile_saving else R.string.profile_save)
        }
        vm.ui.observe(viewLifecycleOwner) { ev ->
            when (val st = ev.consume()) {
                is ProfileSaveUi.Saved -> {
                    parentFragmentManager.setFragmentResult(RESULT_KEY, bundleOf(RESULT_ID to st.id))
                    dismiss()
                }
                is ProfileSaveUi.Failed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), st.message)
                else -> Unit
            }
        }
    }

    private fun pickDate() {
        val constraints = CalendarConstraints.Builder().setValidator(DateValidatorPointBackward.now()).build()
        val picker = MaterialDatePicker.Builder.datePicker()
            .setTitleText(R.string.profile_pick_date)
            .setCalendarConstraints(constraints)
            .apply { vm.lmpDay?.let { setSelection(it * 86_400_000L) } }
            .build()
        // MaterialDatePicker trả về nửa đêm UTC của ngày được chọn => chia cho 86 400 000 ra đúng epoch day
        picker.addOnPositiveButtonClickListener { millis ->
            vm.lmpDay = Math.floorDiv(millis, 86_400_000L)
            b.etLmp.setText(DateUtil.formatDmy(vm.lmpDay!!))
            b.tilLmp.error = null
        }
        picker.show(childFragmentManager, "lmp_picker")
    }

    private fun submit() {
        val name = b.etName.text?.toString().orEmpty().trim()
        val lmp = vm.lmpDay
        val daysAgo = lmp?.let { todayVn() - it }
        b.tilName.error = if (name.isEmpty()) getString(R.string.profile_error_name) else null
        b.tilLmp.error = when {
            lmp == null -> getString(R.string.profile_error_lmp)
            daysAgo!! < 0 -> getString(R.string.profile_error_lmp_future)
            daysAgo > 45 * 7 -> getString(R.string.profile_error_lmp_old)
            else -> null
        }
        if (b.tilName.error != null || b.tilLmp.error != null) return
        vm.save(
            name, b.etHistory.text?.toString(), b.etAllergy.text?.toString(), b.etNote.text?.toString(),
            forPatientId = arguments?.getString(ARG_PATIENT),
        )
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        const val RESULT_KEY = "profile_created"
        const val RESULT_ID = "id"
        const val ARG_PATIENT = "patientId"
        /** Lễ tân tạo hồ sơ thai kỳ cho bệnh nhân khác (LT05/LT06). */
        fun forPatient(patientId: String) = CreateProfileSheet().apply { arguments = bundleOf(ARG_PATIENT to patientId) }
    }
}
