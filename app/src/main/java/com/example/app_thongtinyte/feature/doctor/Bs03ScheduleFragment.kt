package com.example.app_thongtinyte.feature.doctor

import android.app.Application
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.applyQuietly
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.Doctor
import com.example.app_thongtinyte.data.model.DoctorCase
import com.example.app_thongtinyte.data.repository.DichVuRepository
import com.example.app_thongtinyte.data.repository.KhamBenhRepository
import com.example.app_thongtinyte.data.repository.LichLamViecRepository
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import kotlinx.coroutines.launch

data class ScheduleData(val doctor: Doctor?, val slotCount: Int, val cases: List<DoctorCase>, val pendingContacts: Int)

class Bs03ViewModel(app: Application) : AndroidViewModel(app) {
    private val doctorId get() = SessionManager.get(getApplication()).requireUserId()
    private val kham = KhamBenhRepository()
    private val lichLam = LichLamViecRepository()
    private val dichVu = DichVuRepository()

    private val _state = MutableLiveData<UiState<ScheduleData>>(UiState.Loading)
    val state: LiveData<UiState<ScheduleData>> = _state

    init { load() }

    /** Tải lại âm thầm (màn tự làm mới): không nháy Loading, lỗi thoáng qua không xóa dữ liệu đang hiển thị. */
    suspend fun refresh() {
        try {
            val shift = kham.todayShift(doctorId)
            _state.applyQuietly(UiState.Content(ScheduleData(dichVu.getDoctor(doctorId), shift.first, kham.scheduleToday(doctorId), lichLam.pendingContactCount(doctorId))))
        } catch (_: DbException) { /* giữ dữ liệu cũ */ }
    }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val shift = kham.todayShift(doctorId)
                UiState.Content(ScheduleData(dichVu.getDoctor(doctorId), shift.first, kham.scheduleToday(doctorId), lichLam.pendingContactCount(doctorId)))
            } catch (e: DbException) {
                UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }
}

/** BS03 · Lịch làm việc (tab "Lịch làm"): khung giờ hôm nay, các lịch hẹn và trạng thái tiếp nhận, lịch đang chờ liên hệ. */
class Bs03ScheduleFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Bs03ViewModel by viewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val now = System.currentTimeMillis()
        val morning = TimeUtil.formatTime(now).substringBefore(":").toInt() < 12
        b.appBar.bind(getString(R.string.bs03_title), getString(R.string.doctor_breadcrumb),
            TimeUtil.formatDate(now) + " · " + if (morning) "Ca sáng" else "Ca chiều")
        b.hero.visibility = View.VISIBLE
        b.btnPrimary.visibility = View.VISIBLE
        b.btnPrimary.setText(R.string.bs03_open_queue)
        b.btnPrimary.setOnClickListener { host.show(Bs04QueueFragment()) }

        vm.state.observe(viewLifecycleOwner) { st ->
            b.container.removeAllViews()
            b.state.render(st, onRetry = vm::load)
            if (st is UiState.Content) render(st.data)
        }
        autoRefresh { vm.refresh() }
    }

    private fun render(d: ScheduleData) {
        val room = d.doctor?.room ?: ""
        b.hero.bind(
            label = getString(R.string.bs03_hero_label),
            title = if (d.slotCount > 0) getString(R.string.bs03_hero_title, "Hôm nay", d.slotCount) else getString(R.string.bs03_hero_none),
            info = getString(R.string.bs03_hero_info, room), dark = false, icon = R.drawable.ic_cal,
        )
        fun row(title: String, sub: String, icon: Int, warn: Boolean = false, onClick: (() -> Unit)? = null) {
            val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
            bindRow(r, RowItem(title, title, sub, icon, warn))
            onClick?.let { r.root.setOnClickListener { it() } }
            b.container.addView(r.root)
        }
        row(getString(R.string.bs03_row_room, room.ifEmpty { "Phòng khám" }), getString(R.string.bs03_row_room_sub, getString(R.string.bs03_hero_info, room).substringBefore(" · "), d.slotCount), R.drawable.ic_cal)
        if (d.cases.isEmpty()) row(getString(R.string.bs03_empty_title), getString(R.string.bs03_empty_message), R.drawable.ic_info)
        d.cases.forEach { c ->
            row(
                getString(R.string.bs03_row_case, c.code, c.patientName),
                getString(R.string.bs03_row_case_sub, TimeUtil.formatTime(c.startUtc), statusText(c)), R.drawable.ic_cal
            ) { if (c.queueStatus != null) host.show(Bs04QueueFragment()) }
        }
        row(getString(R.string.bs03_changes_title),
            if (d.pendingContacts == 0) getString(R.string.bs03_changes_none) else getString(R.string.bs03_changes_some, d.pendingContacts),
            R.drawable.ic_info, warn = d.pendingContacts > 0)
    }

    private fun statusText(c: DoctorCase): String = when {
        c.queueStatus == "WAITING" -> "Đã check-in · số ${c.queueNo}"
        c.queueStatus == "IN_PROGRESS" -> "Đang khám"
        else -> c.status?.label.orEmpty()
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
