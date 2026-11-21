package com.example.app_thongtinyte.feature.admin

import android.app.Application
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.example.app_thongtinyte.core.ui.promptText
import androidx.fragment.app.Fragment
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
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.Doctor
import com.example.app_thongtinyte.data.model.WorkSlot
import com.example.app_thongtinyte.data.repository.DichVuRepository
import com.example.app_thongtinyte.data.repository.GenerateResult
import com.example.app_thongtinyte.data.repository.LichLamViecRepository
import com.example.app_thongtinyte.data.repository.LockResult
import com.example.app_thongtinyte.databinding.DialogCancelBinding
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import kotlinx.coroutines.launch

data class ShiftData(val doctors: List<Doctor>, val slots: List<WorkSlot>)

class Qtv07ViewModel(app: Application) : AndroidViewModel(app) {
    private val adminId get() = SessionManager.get(getApplication()).requireUserId()
    private val dichVu = DichVuRepository()
    private val repo = LichLamViecRepository()

    private val _state = MutableLiveData<UiState<ShiftData>>(UiState.Loading)
    val state: LiveData<UiState<ShiftData>> = _state
    private val _message = MutableLiveData<Event<Pair<FeedbackBanner.Type, String>>?>(null)
    val message: LiveData<Event<Pair<FeedbackBanner.Type, String>>?> = _message
    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy

    var doctorId: String? = null
    var day: Long = DateUtil.todayVn() + 1
    var startMin = 8 * 60
    var endMin = 12 * 60
    var length = 30

    private var doctors: List<Doctor> = emptyList()

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            try {
                if (doctors.isEmpty()) doctors = dichVu.allDoctors()
                if (doctorId == null || doctors.none { it.id == doctorId }) doctorId = doctors.firstOrNull()?.id
                _state.value = UiState.Content(ShiftData(doctors, doctorId?.let { repo.slotsOfDay(it, day) }.orEmpty()))
            } catch (e: DbException) {
                _state.value = UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    fun generate() {
        val d = doctorId ?: return
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            try {
                when (val r = repo.generate(adminId, d, day, startMin, endMin, length)) {
                    is GenerateResult.Done -> _message.value = Event(FeedbackBanner.Type.SUCCESS to "Đã lập ${r.created} khung giờ" + if (r.skipped > 0) " · bỏ qua ${r.skipped} khung trùng ca đã có." else ".")
                    is GenerateResult.NotAllowed -> _message.value = Event(FeedbackBanner.Type.ERROR to r.message)
                }
            } catch (e: DbException) { _message.value = Event(FeedbackBanner.Type.ERROR to e.userMessage) }
            _busy.value = false
            load()
        }
    }

    fun lock(slotId: String, reason: String) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            try {
                when (val r = repo.lock(adminId, slotId, reason)) {
                    is LockResult.Done -> _message.value = Event(FeedbackBanner.Type.SUCCESS to
                        if (r.affected.isEmpty()) "Đã khóa khung giờ." else "Đã khóa khung giờ. ${r.affected.size} lịch hẹn được giao lễ tân liên hệ: " + r.affected.joinToString { it.patientName })
                    is LockResult.NotAllowed -> _message.value = Event(FeedbackBanner.Type.ERROR to r.message)
                }
            } catch (e: DbException) { _message.value = Event(FeedbackBanner.Type.ERROR to e.userMessage) }
            _busy.value = false
            load()
        }
    }
}

/** QTV07 · Thiết lập ca làm: lập khung giờ cho bác sĩ theo ngày / giờ / độ dài, và khóa khung (lý do bắt buộc). */
class Qtv07ShiftFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Qtv07ViewModel by viewModels()
    private var data: ShiftData? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.qtv07_title), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE
        b.hero.bind(getString(R.string.qtv07_hero_label), getString(R.string.qtv07_hero_title), getString(R.string.qtv07_hero_sub), dark = false, icon = R.drawable.ic_cal)
        b.btnPrimary.setText(R.string.qtv07_save)
        b.btnPrimary.setOnClickListener { b.banner.hide(); vm.generate() }
        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.container.removeAllViews()
            b.btnPrimary.visibility = View.GONE
            if (st is UiState.Content) { data = st.data; render(st.data) }
        }
        vm.busy.observe(viewLifecycleOwner) { b.btnPrimary.isEnabled = !it }
        vm.message.observe(viewLifecycleOwner) { ev ->
            val (type, text) = ev?.consume() ?: return@observe
            b.banner.show(type, if (type == FeedbackBanner.Type.ERROR) getString(R.string.state_error_title) else getString(R.string.qtv07_done_title), text)
        }
    }

    private fun label(text: String) = android.widget.TextView(requireContext()).apply {
        this.text = text; setTextAppearance(R.style.Text_Body); setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, (12 * resources.displayMetrics.density).toInt(), 0, (6 * resources.displayMetrics.density).toInt())
    }

    private fun chips(items: List<Pair<String, String>>, selected: String?, onPick: (String) -> Unit): ChipGroup =
        ChipGroup(requireContext()).apply {
            isSingleSelection = true; isSelectionRequired = true
            items.forEach { (id, text) ->
                addView((layoutInflater.inflate(R.layout.chip_filter, this, false) as Chip).apply {
                    this.text = text; isChecked = id == selected; setOnClickListener { onPick(id) }
                })
            }
        }

    private fun row(title: String, sub: String, icon: Int, warn: Boolean = false, onClick: (() -> Unit)? = null) {
        val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
        bindRow(r, RowItem(title, title, sub, icon, warn))
        onClick?.let { c -> r.root.setOnClickListener { c() } }
        b.container.addView(r.root)
    }

    private fun hhmm(min: Int) = "%02d:%02d".format(min / 60, min % 60)

    private fun render(d: ShiftData) {
        b.container.addView(label(getString(R.string.qtv07_doctor)))
        b.container.addView(chips(d.doctors.map { it.id to getString(R.string.doctor_display_name, it.name) }, vm.doctorId) { vm.doctorId = it; vm.load() })
        row(getString(R.string.qtv07_date), DateUtil.formatDmy(vm.day), R.drawable.ic_cal) { pickDate() }
        row(getString(R.string.qtv07_start), hhmm(vm.startMin), R.drawable.ic_cal) { pickTime(vm.startMin) { vm.startMin = it; vm.load() } }
        row(getString(R.string.qtv07_end), hhmm(vm.endMin), R.drawable.ic_cal) { pickTime(vm.endMin) { vm.endMin = it; vm.load() } }
        b.container.addView(label(getString(R.string.qtv07_length)))
        b.container.addView(chips(listOf(15, 20, 30, 45, 60).map { it.toString() to getString(R.string.qtv07_minutes, it) }, vm.length.toString()) { vm.length = it.toInt() })

        b.container.addView((layoutInflater.inflate(R.layout.item_primary_button, b.container, false) as com.google.android.material.button.MaterialButton).apply {
            setText(R.string.qtv07_save); isEnabled = vm.busy.value != true
            setOnClickListener { b.banner.hide(); vm.generate() }
        })
        b.container.addView(label(getString(R.string.qtv07_slots_title, DateUtil.formatDmy(vm.day))))
        if (d.slots.isEmpty()) row(getString(R.string.qtv07_no_slots), getString(R.string.qtv07_no_slots_sub), R.drawable.ic_info)
        d.slots.forEach { s ->
            val sub = when {
                s.locked -> getString(R.string.qtv07_slot_locked, s.lockReason.orEmpty())
                s.bookedCount > 0 -> getString(R.string.qtv07_slot_booked, s.bookedCount)
                else -> getString(R.string.qtv07_slot_free)
            }
            row(TimeUtil.formatRange(s.startUtc, s.endUtc), sub, R.drawable.ic_cal, warn = s.locked || s.bookedCount > 0) { if (!s.locked) askLock(s) }
        }
    }

    private fun pickDate() {
        val p = MaterialDatePicker.Builder.datePicker().setTitleText(R.string.qtv07_date)
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointForward.now()).build())
            .setSelection(vm.day * 86_400_000L).build()
        p.addOnPositiveButtonClickListener { vm.day = Math.floorDiv(it, 86_400_000L); vm.load() }
        p.show(childFragmentManager, "shift_date")
    }

    private fun pickTime(current: Int, onPick: (Int) -> Unit) {
        val p = MaterialTimePicker.Builder().setTimeFormat(TimeFormat.CLOCK_24H).setHour(current / 60).setMinute(current % 60).build()
        p.addOnPositiveButtonClickListener { onPick(p.hour * 60 + p.minute) }
        p.show(childFragmentManager, "shift_time")
    }

    /** Khóa khung giờ: lý do bắt buộc; nếu đã có lịch hẹn thì cảnh báo trước (lịch được giao lễ tân liên hệ, không tự hủy). */
    private fun askLock(s: WorkSlot) {
        val msg = if (s.bookedCount > 0) getString(R.string.qtv07_lock_warn, s.bookedCount) else getString(R.string.qtv07_lock_note)
        promptText(R.string.qtv07_lock_title_plain, R.string.qtv07_lock_reason, R.string.qtv07_lock, message = msg, icon = R.drawable.ic_cal) { r ->
            b.banner.hide(); vm.lock(s.id, r)
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
