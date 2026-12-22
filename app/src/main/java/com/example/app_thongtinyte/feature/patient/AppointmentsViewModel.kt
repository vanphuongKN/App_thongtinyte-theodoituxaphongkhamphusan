package com.example.app_thongtinyte.feature.patient

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.loadList
import com.example.app_thongtinyte.core.ui.refreshQuietly
import com.example.app_thongtinyte.data.model.Appointment
import com.example.app_thongtinyte.data.model.Slot
import com.example.app_thongtinyte.data.repository.BookingRules
import com.example.app_thongtinyte.data.repository.CauHinhRepository
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.KhungGioRepository
import com.example.app_thongtinyte.data.repository.LichKhamRepository
import kotlinx.coroutines.launch

/** Thông báo đầu màn BN08 sau một thao tác (đặt / dời / hủy). [openAppointmentId] != null => mở chi tiết lịch đó. */
data class Announcement(
    val type: FeedbackBanner.Type, val title: String, val message: String?, val openAppointmentId: String? = null,
)

/** Kết quả một thao tác dời / hủy để bottom sheet xử lý (đóng sheet hoặc hiện lỗi). */
data class ActionOutcome(val kind: Kind, val appointmentId: String, val result: ChangeResult?, val error: String? = null) {
    enum class Kind { CANCEL, RESCHEDULE }
}

/**
 * Dùng chung (phạm vi Activity) cho BN03 Trang chủ, BN07 Đặt lịch, BN08 Lịch khám và các bottom sheet.
 * Giữ danh sách lịch sắp tới, quy định đặt/hủy/dời, và thông báo kết quả thao tác.
 */
class AppointmentsViewModel(app: Application) : AndroidViewModel(app) {
    private val session = SessionManager.get(app)
    private val repo = LichKhamRepository()
    private val slotsRepo = KhungGioRepository()
    private val cauHinh = CauHinhRepository()

    private val _state = MutableLiveData<UiState<List<Appointment>>>(UiState.Loading)
    val state: LiveData<UiState<List<Appointment>>> = _state

    private val _rules = MutableLiveData<BookingRules?>(null)
    val rules: LiveData<BookingRules?> = _rules

    private val _announcement = MutableLiveData<Event<Announcement>?>(null)
    val announcement: LiveData<Event<Announcement>?> = _announcement

    private val _outcome = MutableLiveData<Event<ActionOutcome>?>(null)
    val outcome: LiveData<Event<ActionOutcome>?> = _outcome

    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy

    private val patientId get() = session.requireUserId()

    fun reload() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = loadList(
                emptyTitle = "Chưa có lịch khám",
                emptyMessage = "Đặt lịch khám để nhận mã QR check-in."
            ) { repo.upcoming(patientId) }
            runCatching { _rules.value = cauHinh.bookingRules() }
        }
    }

    /** Tải lại âm thầm lịch sắp tới (màn tự làm mới): thấy ngay số thứ tự / trạng thái do lễ tân và bác sĩ cập nhật. */
    suspend fun refresh() = _state.refreshQuietly("Chưa có lịch khám", "Đặt lịch khám để nhận mã QR check-in.") { repo.upcoming(patientId) }

    fun announce(a: Announcement) { _announcement.value = Event(a) }

    /** Khung giờ để dời lịch của [a] (cùng bác sĩ), từ lúc đủ điều kiện đến 14 ngày tới. */
    suspend fun slotsForReschedule(a: Appointment): List<Slot> {
        val rules = _rules.value ?: cauHinh.bookingRules().also { _rules.postValue(it) }
        val from = System.currentTimeMillis() + rules.minBookingHours * 3_600_000L
        return slotsRepo.slots(a.doctorId, from, from + 14 * 86_400_000L)
    }

    fun reschedule(appointmentId: String, newSlotId: String) = act(ActionOutcome.Kind.RESCHEDULE, appointmentId) {
        repo.reschedule(patientId, appointmentId, newSlotId)
    }

    fun cancel(appointmentId: String, reason: String) = act(ActionOutcome.Kind.CANCEL, appointmentId) {
        repo.cancel(patientId, appointmentId, reason)
    }

    private fun act(kind: ActionOutcome.Kind, id: String, block: suspend () -> ChangeResult) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val outcome = try {
                ActionOutcome(kind, id, block())
            } catch (e: DbException) {
                ActionOutcome(kind, id, null, error = e.userMessage)
            }
            _busy.value = false
            _outcome.value = Event(outcome)
            if (outcome.result is ChangeResult.Success) reload()
        }
    }
}
