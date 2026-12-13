package com.example.app_thongtinyte.feature.reception

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.CounterAppointment
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.TiepNhanQuayRepository
import com.example.app_thongtinyte.data.repository.TiepNhanRepository
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.data.repository.KhungGioRepository
import com.example.app_thongtinyte.data.model.Slot
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.databinding.DialogCancelBinding
import com.example.app_thongtinyte.databinding.SheetRescheduleBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.example.app_thongtinyte.databinding.FragmentLt04DetailBinding
import kotlinx.coroutines.launch

/** Kết quả một thao tác ngoại lệ: [text] là mã thành công ("reschedule"/"cancel"/"noshow"/"note") hoặc nội dung lỗi. */
data class StaffOutcome(val ok: Boolean, val text: String, val noShow: Boolean = false)

class Lt04ViewModel(app: android.app.Application, handle: SavedStateHandle) : androidx.lifecycle.AndroidViewModel(app) {
    val id: String = handle["id"]!!
    private val repo = TiepNhanRepository()
    private val quay = TiepNhanQuayRepository()
    private val staffId get() = SessionManager.get(getApplication()).requireUserId()
    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy
    private val _outcome = MutableLiveData<Event<StaffOutcome>?>(null)
    val outcome: LiveData<Event<StaffOutcome>?> = _outcome

    private fun act(okText: String, block: suspend () -> ChangeResult) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out = try {
                when (val r = block()) {
                    ChangeResult.Success -> StaffOutcome(true, okText)
                    is ChangeResult.NotAllowed -> StaffOutcome(false, r.message)
                }
            } catch (e: DbException) { StaffOutcome(false, e.userMessage) }
            _busy.value = false
            _outcome.value = Event(out)
            if (out.ok) load()
        }
    }

    fun reschedule(slotId: String, reason: String) = act("reschedule") { quay.reschedule(staffId, id, slotId, reason) }
    fun cancel(reason: String) = act("cancel") { quay.cancel(staffId, id, reason) }
    fun noShow(reason: String) = act("noshow") { quay.markNoShow(staffId, id, reason) }
    fun note(text: String) = act("note") { quay.addSupportNote(staffId, id, text) }

    suspend fun slotsFor(doctorId: String): List<Slot> {
        val from = System.currentTimeMillis() + 3_600_000L
        return KhungGioRepository().slots(doctorId, from, from + 14 * 86_400_000L)
    }
    private val _state = MutableLiveData<UiState<CounterAppointment>>(UiState.Loading)
    val state: LiveData<UiState<CounterAppointment>> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                repo.get(id)?.let { UiState.Content(it) } ?: UiState.Error("Không tìm thấy lịch hẹn này.")
            } catch (e: DbException) {
                UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }
}

/** LT04 · Chi tiết lịch hẹn: thông tin hành chính của lịch, mở tiếp nhận (check-in) nếu đúng ngày và chưa check-in. */
class Lt04DetailFragment : Fragment() {
    private var _b: FragmentLt04DetailBinding? = null
    private val b get() = _b!!
    private val vm: Lt04ViewModel by viewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentLt04DetailBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(title = getString(R.string.lt04_title), onBack = { parentFragmentManager.popBackStack() })
        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.content.visibility = if (ok) View.VISIBLE else View.GONE
            if (st is UiState.Content) render(st.data)
        }
        vm.busy.observe(viewLifecycleOwner) { busy -> listOf(b.btnReschedule, b.btnCancel, b.btnNoshow, b.btnNote, b.btnRebook).forEach { it.isEnabled = !busy } }
        vm.outcome.observe(viewLifecycleOwner) { ev ->
            val o = ev?.consume() ?: return@observe
            if (!o.ok) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), o.text); return@observe }
            b.banner.show(FeedbackBanner.Type.SUCCESS, getString(when (o.text) {
                "reschedule" -> R.string.lt04_done_reschedule; "cancel" -> R.string.lt04_done_cancel
                "noshow" -> R.string.lt04_done_noshow; else -> R.string.lt04_done_note
            }))
        }
        childFragmentManager.setFragmentResultListener(StaffRescheduleSheet.RESULT_KEY, viewLifecycleOwner) { _, bundle ->
            val slotId = bundle.getString(StaffRescheduleSheet.RESULT_SLOT) ?: return@setFragmentResultListener
            askReason(R.string.lt04_reschedule_title, R.string.lt04_reason_hint, R.string.lt04_reschedule) { vm.reschedule(slotId, it) }
        }
        b.btnNote.setOnClickListener { b.banner.hide(); askReason(R.string.lt04_note_title, R.string.lt04_note_hint, R.string.lt04_note_save) { vm.note(it) } }
    }

    /** Hộp nhập lý do bắt buộc cho thao tác ngoại lệ. */
    private fun askReason(title: Int, hint: Int, action: Int, onOk: (String) -> Unit) {
        val dlg = DialogCancelBinding.inflate(layoutInflater)
        dlg.tilReason.hint = getString(hint)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(title).setView(dlg.root)
            .setNegativeButton(R.string.action_close, null).setPositiveButton(action, null).create().also { d ->
                d.setOnShowListener {
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val r = dlg.etReason.text?.toString().orEmpty().trim()
                        if (r.isEmpty()) dlg.tilReason.error = getString(R.string.lt04_reason_required) else { d.dismiss(); onOk(r) }
                    }
                }
            }.show()
    }

    private fun render(a: CounterAppointment) {
        b.appBar.setSubtitle("${a.patientName} · ${a.patientId}")
        val initials = a.patientName.trim().split(" ").filter { it.isNotEmpty() }.let { p -> (p.getOrNull(p.size - 2)?.take(1).orEmpty() + p.lastOrNull()?.take(1).orEmpty()) }.uppercase()
        b.hero.bind(
            label = getString(R.string.lt04_hero_label),
            title = "${a.patientName} · ${a.patientId}",
            info = getString(R.string.lt04_patient_meta, a.profileName, a.serviceName),
            pill = a.status?.label + if (a.late) " · " + getString(R.string.lt04_late) else "",
            dark = false, avatar = initials.ifEmpty { "?" },
        )
        bindRow(b.rowWhen, RowItem("w", "${a.code} · " + getString(R.string.doctor_display_name, a.doctorName), TimeUtil.formatDateTime(a.startUtc), R.drawable.ic_cal))
        bindRow(
            b.rowStatus,
            RowItem("s", getString(R.string.lt04_status), listOfNotNull(a.status?.label, a.queueNo?.let { getString(R.string.lt04_queue_no, it) }).joinToString(" · "), R.drawable.ic_info)
        )
        bindRow(b.rowService, RowItem("v", a.serviceName, listOfNotNull(a.profileName, a.room, formatVnd(a.price)).joinToString(" · "), R.drawable.ic_steth))

        val today = TimeUtil.vnDay(a.startUtc) == TimeUtil.vnDay(System.currentTimeMillis())
        val canCheckIn = a.status == LichKhamStatus.BOOKED && today
        b.btnOpenCheckin.visibility = if (canCheckIn) View.VISIBLE else View.GONE
        b.btnOpenCheckin.setOnClickListener { host.show(Lt07CheckInFragment.newInstance(a.code)) }

        // thao tác ngoại lệ: chỉ lịch chưa check-in; "không đến" chỉ khi đã quá giờ hẹn hôm nay
        val booked = a.status == LichKhamStatus.BOOKED
        val overdue = booked && today && a.startUtc < System.currentTimeMillis()
        b.btnReschedule.visibility = if (booked) View.VISIBLE else View.GONE
        b.btnCancel.visibility = if (booked) View.VISIBLE else View.GONE
        b.btnNoshow.visibility = if (overdue) View.VISIBLE else View.GONE
        b.btnRebook.visibility = if (a.status == LichKhamStatus.NO_SHOW || a.status == LichKhamStatus.CANCELLED) View.VISIBLE else View.GONE
        b.btnReschedule.setOnClickListener { b.banner.hide(); StaffRescheduleSheet.show(childFragmentManager, a.doctorId, a.startUtc) }
        b.btnCancel.setOnClickListener { b.banner.hide(); askReason(R.string.lt04_cancel_title, R.string.lt04_reason_hint, R.string.lt04_cancel) { vm.cancel(it) } }
        b.btnNoshow.setOnClickListener { b.banner.hide(); askReason(R.string.lt04_noshow_title, R.string.lt04_reason_hint, R.string.lt04_noshow) { vm.noShow(it) } }
        b.btnRebook.setOnClickListener { host.show(Lt06BookFragment.newInstance(a.patientId)) }

        // lịch đã check-in / không còn hiệu lực: nhắc quy định ngoại lệ (card vàng như Figma)
        val locked = a.status != LichKhamStatus.BOOKED
        b.rowLocked.root.visibility = if (locked) View.VISIBLE else View.GONE
        bindRow(b.rowLocked, RowItem("l", getString(R.string.lt04_locked_title), getString(R.string.lt04_locked_body), R.drawable.ic_info, warn = true))
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        fun newInstance(id: String) = Lt04DetailFragment().apply { arguments = bundleOf("id" to id) }
    }
}

/** Chọn khung giờ mới (cùng bác sĩ) cho lễ tân dời lịch; trả mã khung giờ, lý do được hỏi sau. */
class StaffRescheduleSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetRescheduleBinding? = null
    private val b get() = _b!!
    private val vm: Lt04ViewModel by viewModels(ownerProducer = { requireParentFragment() })

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetRescheduleBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.rsCurrent.text = getString(R.string.reschedule_current, TimeUtil.formatDateTime(requireArguments().getLong(ARG_START)))
        b.slotPicker.onSelectionChanged = { b.btnConfirm.isEnabled = it != null }
        b.btnConfirm.setOnClickListener {
            val slot = b.slotPicker.selectedSlot ?: return@setOnClickListener
            parentFragmentManager.setFragmentResult(RESULT_KEY, bundleOf(RESULT_SLOT to slot.id))
            dismissAllowingStateLoss()
        }
        load()
    }

    private fun load() {
        b.state.showLoading(); b.slotPicker.visibility = View.GONE
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val slots = vm.slotsFor(requireArguments().getString(ARG_DOCTOR)!!)
                b.state.hide(); b.slotPicker.visibility = View.VISIBLE; b.slotPicker.setSlots(slots)
            } catch (e: DbException) { b.state.showOffline(e.userMessage) { load() } }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        const val RESULT_KEY = "staff_reschedule"
        const val RESULT_SLOT = "slot"
        private const val ARG_DOCTOR = "doctor"
        private const val ARG_START = "start"
        fun show(fm: androidx.fragment.app.FragmentManager, doctorId: String, startUtc: Long) {
            StaffRescheduleSheet().apply { arguments = bundleOf(ARG_DOCTOR to doctorId, ARG_START to startUtc) }.show(fm, "staff_reschedule")
        }
    }
}
