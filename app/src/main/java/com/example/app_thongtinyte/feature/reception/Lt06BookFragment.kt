package com.example.app_thongtinyte.feature.reception

import android.app.Application
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.CounterPatient
import com.example.app_thongtinyte.data.model.Doctor
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.data.model.Service
import com.example.app_thongtinyte.data.model.Slot
import com.example.app_thongtinyte.data.repository.BookingResult
import com.example.app_thongtinyte.data.repository.CauHinhRepository
import com.example.app_thongtinyte.data.repository.DichVuRepository
import com.example.app_thongtinyte.data.repository.KhungGioRepository
import com.example.app_thongtinyte.data.repository.LichKhamRepository
import com.example.app_thongtinyte.data.repository.TiepNhanQuayRepository
import com.example.app_thongtinyte.databinding.FragmentLt06BookBinding
import com.example.app_thongtinyte.feature.patient.CreateProfileSheet
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch

data class CounterBookForm(val patient: CounterPatient, val services: List<Service>, val profiles: List<PregnancyProfile>)

class Lt06ViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val patientId: String = handle["patientId"]!!
    private val staffId get() = SessionManager.get(getApplication()).requireUserId()
    private val quay = TiepNhanQuayRepository()
    private val dichVu = DichVuRepository()
    private val khungGio = KhungGioRepository()
    private val lichKham = LichKhamRepository()
    private val cauHinh = CauHinhRepository()

    private val _form = MutableLiveData<UiState<CounterBookForm>>(UiState.Loading)
    val form: LiveData<UiState<CounterBookForm>> = _form
    private val _doctors = MutableLiveData<List<Doctor>>(emptyList())
    val doctors: LiveData<List<Doctor>> = _doctors
    private val _slots = MutableLiveData<List<Slot>>(emptyList())
    val slots: LiveData<List<Slot>> = _slots
    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy
    private val _result = MutableLiveData<Event<Pair<BookingResult?, String?>>?>(null)
    val result: LiveData<Event<Pair<BookingResult?, String?>>?> = _result

    var serviceId: String? = null
    var doctorId: String? = null
    var profileId: String? = null
    var slotId: String? = null
    var channel: String = "COUNTER"

    init { load() }

    fun load() {
        viewModelScope.launch {
            _form.value = UiState.Loading
            try {
                val patient = quay.patient(patientId)
                if (patient == null) { _form.value = UiState.Error("Không tìm thấy bệnh nhân."); return@launch }
                val services = dichVu.listActive()
                val profiles = quay.profilesOf(patientId)
                if (serviceId == null || services.none { it.id == serviceId }) serviceId = services.firstOrNull()?.id
                if (profileId == null || profiles.none { it.id == profileId }) profileId = (profiles.firstOrNull { it.confirmed } ?: profiles.firstOrNull())?.id
                _form.value = UiState.Content(CounterBookForm(patient, services, profiles))
                loadDoctors()
            } catch (e: DbException) {
                _form.value = UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    fun pickService(id: String) { if (id == serviceId) return; serviceId = id; doctorId = null; slotId = null; viewModelScope.launch { loadDoctors() } }
    fun pickDoctor(id: String) { if (id == doctorId) return; doctorId = id; slotId = null; reloadSlots() }

    private suspend fun loadDoctors() {
        val sid = serviceId ?: return
        try {
            val list = dichVu.doctorsFor(sid)
            _doctors.value = list
            if (doctorId == null || list.none { it.id == doctorId }) doctorId = list.firstOrNull()?.id
            reloadSlots()
        } catch (e: DbException) { _result.value = Event(null to e.userMessage) }
    }

    fun reloadSlots() {
        val d = doctorId
        if (d == null) { _slots.value = emptyList(); return }
        viewModelScope.launch {
            try {
                val rules = cauHinh.bookingRules()
                val from = System.currentTimeMillis() + rules.minBookingHours * 3_600_000L
                _slots.value = khungGio.slots(d, from, from + 14 * 86_400_000L)
            } catch (e: DbException) { _result.value = Event(null to e.userMessage) }
        }
    }

    /** Tải lại âm thầm khung giờ của bác sĩ đang chọn (màn tự làm mới), để thấy ngay khung vừa bị máy khác đặt. */
    suspend fun refreshSlots() {
        val d = doctorId ?: return
        try {
            val rules = cauHinh.bookingRules()
            val from = System.currentTimeMillis() + rules.minBookingHours * 3_600_000L
            val fresh = khungGio.slots(d, from, from + 14 * 86_400_000L)
            if (d == doctorId && fresh != _slots.value) _slots.value = fresh
        } catch (_: DbException) { /* giữ danh sách cũ */ }
    }

    fun onProfileCreated(id: String) { profileId = id; load() }

    fun book(reason: String) {
        val profile = profileId ?: return
        val slot = slotId ?: return
        val service = serviceId ?: return
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out = try { lichKham.book(patientId, profile, slot, service, reason, actorId = staffId, channel = channel) to null }
            catch (e: DbException) { null to e.userMessage }
            _busy.value = false
            _result.value = Event(out)
        }
    }
}

/**
 * LT06 · Đặt lịch tại quầy: lễ tân đặt hộ bệnh nhân (kênh điện thoại / tại quầy). Cùng quy tắc với bệnh nhân tự đặt;
 * lý do đặt hộ là bắt buộc để có dấu vết trong nhật ký.
 */
class Lt06BookFragment : Fragment() {
    private var _b: FragmentLt06BookBinding? = null
    private val b get() = _b!!
    private val vm: Lt06ViewModel by viewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentLt06BookBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(title = getString(R.string.lt06_title), onBack = { parentFragmentManager.popBackStack() })
        parentFragmentManager.setFragmentResultListener(CreateProfileSheet.RESULT_KEY, viewLifecycleOwner) { _, bundle ->
            bundle.getString(CreateProfileSheet.RESULT_ID)?.let(vm::onProfileCreated)
        }
        b.btnCreateProfile.setOnClickListener { CreateProfileSheet.forPatient(vm.patientId).show(parentFragmentManager, "create_profile") }
        b.slotPicker.onSelectionChanged = { vm.slotId = it?.id }
        b.btnConfirm.setOnClickListener { submit() }
        renderChannels()

        vm.form.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.form.visibility = if (ok) View.VISIBLE else View.GONE
            if (st is UiState.Content) renderForm(st.data)
        }
        vm.doctors.observe(viewLifecycleOwner) { renderDoctors(it) }
        vm.slots.observe(viewLifecycleOwner) { b.slotPicker.setSlots(it, vm.slotId) }
        autoRefresh { vm.refreshSlots() }
        vm.busy.observe(viewLifecycleOwner) { busy ->
            b.btnConfirm.isEnabled = !busy
            b.btnConfirm.setText(if (busy) R.string.bn07_confirming else R.string.lt06_confirm)
        }
        vm.result.observe(viewLifecycleOwner) { ev -> ev?.consume()?.let { (r, err) -> onResult(r, err) } }
    }

    private fun chip(text: String, checked: Boolean, onClick: () -> Unit): Chip =
        (layoutInflater.inflate(R.layout.chip_filter, null, false) as Chip).apply {
            this.text = text; isChecked = checked; setOnClickListener { onClick() }
        }

    private fun renderForm(f: CounterBookForm) {
        val p = f.patient
        b.appBar.setSubtitle("${p.name} · ${p.id}")
        val initials = p.name.trim().split(" ").filter { it.isNotEmpty() }.let { w -> (w.getOrNull(w.size - 2)?.take(1).orEmpty() + w.lastOrNull()?.take(1).orEmpty()) }.uppercase()
        b.hero.bind(
            label = getString(R.string.lt06_hero_label), title = p.name,
            info = getString(R.string.lt06_hero_info, p.maskedPhone, p.id), pill = null, dark = false, avatar = initials.ifEmpty { "?" },
        )
        b.serviceChips.removeAllViews()
        f.services.forEach { s -> b.serviceChips.addView(chip("${s.name} · ${formatVnd(s.price)}", s.id == vm.serviceId) { vm.pickService(s.id) }) }
        b.profileChips.removeAllViews()
        b.profileHint.visibility = if (f.profiles.isEmpty()) View.VISIBLE else View.GONE
        f.profiles.forEach { pr ->
            val status = getString(if (pr.confirmed) R.string.bn07_profile_confirmed else R.string.bn07_profile_unconfirmed)
            b.profileChips.addView(chip(getString(R.string.bn07_profile_chip, pr.name, status), pr.id == vm.profileId) {
                vm.profileId = if (b.profileChips.checkedChipId == View.NO_ID) null else pr.id
            })
        }
    }

    private fun renderDoctors(list: List<Doctor>) {
        b.doctorChips.removeAllViews()
        list.forEach { d -> b.doctorChips.addView(chip(getString(R.string.doctor_display_name, d.name) + (d.room?.let { " · $it" } ?: ""), d.id == vm.doctorId) { vm.pickDoctor(d.id) }) }
    }

    private fun renderChannels() {
        b.channelChips.removeAllViews()
        b.channelChips.addView(chip(getString(R.string.lt06_channel_counter), vm.channel == "COUNTER") { vm.channel = "COUNTER" })
        b.channelChips.addView(chip(getString(R.string.lt06_channel_phone), vm.channel == "PHONE") { vm.channel = "PHONE" })
    }

    private fun submit() {
        b.banner.hide()
        val reason = b.etReason.text?.toString().orEmpty().trim()
        b.tilReason.error = null
        when {
            vm.profileId == null -> b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn07_pick_profile))
            vm.slotId == null -> b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn07_pick_slot))
            reason.isEmpty() -> b.tilReason.error = getString(R.string.lt06_reason_required)
            else -> vm.book(reason)
        }
    }

    private fun onResult(r: BookingResult?, err: String?) {
        when (r) {
            is BookingResult.Success -> {
                b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.lt06_done_title), getString(R.string.lt06_done_message))
                b.btnConfirm.isEnabled = false
                b.btnConfirm.setText(R.string.lt06_done_button)
                b.btnConfirm.setOnClickListener { host.selectTab(1) }
                b.btnConfirm.isEnabled = true
            }
            BookingResult.SlotTaken -> {
                b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn07_slot_taken_title), getString(R.string.bn07_slot_taken_message))
                vm.slotId = null; vm.reloadSlots()
            }
            is BookingResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.bn07_not_allowed_title), r.message)
            null -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), err.orEmpty())
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        fun newInstance(patientId: String) = Lt06BookFragment().apply { arguments = bundleOf("patientId" to patientId) }
    }
}
