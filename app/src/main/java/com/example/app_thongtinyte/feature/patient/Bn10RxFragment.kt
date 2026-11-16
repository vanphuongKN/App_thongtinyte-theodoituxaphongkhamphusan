package com.example.app_thongtinyte.feature.patient

import android.Manifest
import android.app.Application
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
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
import com.example.app_thongtinyte.core.notify.MedicineReminder
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.KetQuaBenhNhanRepository
import com.example.app_thongtinyte.data.repository.PatientRx
import com.example.app_thongtinyte.data.repository.PatientRxItem
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import kotlinx.coroutines.launch

class Bn10ViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val profileId: String = handle["profileId"]!!
    private val patientId get() = SessionManager.get(getApplication()).requireUserId()
    val repo = KetQuaBenhNhanRepository()
    private val _state = MutableLiveData<UiState<List<PatientRx>>>(UiState.Loading)
    val state: LiveData<UiState<List<PatientRx>>> = _state
    private val _message = MutableLiveData<Event<Pair<FeedbackBanner.Type, String>>?>(null)
    val message: LiveData<Event<Pair<FeedbackBanner.Type, String>>?> = _message

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val list = repo.prescriptions(patientId, profileId)
                // đặt lại báo thức theo dữ liệu thật mỗi lần mở màn
                MedicineReminder.apply(getApplication(), list.flatMap { it.items })
                UiState.Content(list)
            } catch (e: DbException) { UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION) }
        }
    }

    fun setReminders(item: PatientRxItem, times: List<String>) {
        viewModelScope.launch {
            try {
                when (val r = repo.setReminders(patientId, item.itemId, times)) {
                    ChangeResult.Success -> {
                        _message.value = Event(FeedbackBanner.Type.SUCCESS to (if (times.isEmpty()) "off" else "on"))
                        load()
                    }
                    is ChangeResult.NotAllowed -> _message.value = Event(FeedbackBanner.Type.ERROR to r.message)
                }
            } catch (e: DbException) { _message.value = Event(FeedbackBanner.Type.ERROR to e.userMessage) }
        }
    }
}

/** BN10 · Đơn thuốc & lời nhắc: đơn đã phát hành, bật/tắt giờ nhắc uống (báo thức trên máy), đơn cũ không tự dùng lại. */
class Bn10RxFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Bn10ViewModel by viewModels()
    private var pendingEnable: Pair<PatientRxItem, List<String>>? = null

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingEnable?.let { (item, times) -> vm.setReminders(item, times) }
        pendingEnable = null
        if (!granted) b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn10_no_notif))
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bn10_title), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE
        b.btnPrimary.visibility = View.GONE; b.btnSecondary.visibility = View.GONE; b.btnFourth.visibility = View.GONE
        b.btnThird.visibility = View.VISIBLE
        b.btnThird.setText(R.string.bn10_back)
        b.btnThird.setBackgroundTintList(androidx.core.content.ContextCompat.getColorStateList(requireContext(), R.color.teal_tint))
        b.btnThird.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.teal_primary))
        b.btnThird.setOnClickListener { parentFragmentManager.popBackStack() }
        MedicineReminder.ensureChannel(requireContext())

        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.container.removeAllViews()
            if (ok && st is UiState.Content) render(st.data)
            else if (!ok) b.hero.visibility = View.GONE
        }
        vm.message.observe(viewLifecycleOwner) { ev ->
            val (type, text) = ev?.consume() ?: return@observe
            when (text) {
                "on" -> b.banner.show(type, getString(R.string.bn10_on))
                "off" -> b.banner.show(type, getString(R.string.bn10_off))
                else -> b.banner.show(type, getString(R.string.state_error_title), text)
            }
        }
    }

    private fun row(title: String, sub: String, warn: Boolean = false, onClick: (() -> Unit)? = null) {
        val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
        bindRow(r, RowItem(title, title, sub, R.drawable.ic_pill, warn))
        onClick?.let { c -> r.root.setOnClickListener { c() } }
        b.container.addView(r.root)
    }

    private fun render(list: List<PatientRx>) {
        val today = DateUtil.todayVn()
        val now = TimeUtil.formatTime(System.currentTimeMillis()).let { it.substring(0, 2).toInt() * 60 + it.substring(3, 5).toInt() }
        val current = list.filter { it.isCurrent(today) }
        val old = list.filter { !it.isCurrent(today) }
        val next = vm.repo.nextReminder(current.flatMap { it.items }, today, now)

        b.hero.visibility = View.VISIBLE
        b.hero.bind(
            getString(R.string.bn10_hero_label),
            if (next != null) getString(R.string.bn10_hero_next, next) else getString(R.string.bn10_hero_none),
            getString(R.string.bn10_hero_sub), dark = false, icon = R.drawable.ic_pill,
        )
        b.appBar.setSubtitle(vm.profileId)

        if (current.isEmpty()) row(getString(R.string.bn10_no_new_title), getString(R.string.bn10_no_new_sub))
        current.forEach { rx ->
            row(getString(R.string.bn10_rx_title, rx.code, DateUtil.formatDmy(TimeUtil.vnDay(rx.issuedUtc ?: 0L))), getString(R.string.bn10_rx_sub, getString(R.string.doctor_display_name, rx.doctorName), rx.version))
            rx.items.filter { it.endDay >= today }.forEach { item ->
                val days = (item.endDay - item.startDay + 1).toInt()
                val sub = getString(R.string.bn10_item_sub, item.dose, item.instructions, days) + "\n" +
                    if (item.reminders.isEmpty()) getString(R.string.bn10_reminder_off) else getString(R.string.bn10_reminder_on, item.reminders.joinToString(" · "))
                row(getString(R.string.bs08_item_title, item.name, item.strength), sub, warn = false) { askReminder(item) }
            }
        }
        old.forEach { rx ->
            row(getString(R.string.bn10_rx_title, rx.code, DateUtil.formatDmy(TimeUtil.vnDay(rx.issuedUtc ?: 0L))), getString(R.string.bn10_old_sub))
        }
    }

    private fun askReminder(item: PatientRxItem) {
        val on = item.reminders.isNotEmpty()
        val labels = arrayOf(getString(R.string.bn10_enable_default, item.defaultTimes.joinToString(" · ")), getString(R.string.bn10_disable))
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(item.name).setItems(if (on) labels else arrayOf(labels[0])) { _, i ->
            if (i == 0) enable(item, item.defaultTimes) else vm.setReminders(item, emptyList())
        }.setNegativeButton(R.string.action_close, null).show()
    }

    private fun enable(item: PatientRxItem, times: List<String>) {
        if (Build.VERSION.SDK_INT >= 33 &&
            androidx.core.content.ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            pendingEnable = item to times
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else vm.setReminders(item, times)
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object { fun newInstance(profileId: String) = Bn10RxFragment().apply { arguments = bundleOf("profileId" to profileId) } }
}
