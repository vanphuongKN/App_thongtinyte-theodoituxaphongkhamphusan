package com.example.app_thongtinyte.feature.reception

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.loadList
import com.example.app_thongtinyte.core.ui.refreshQuietly
import com.example.app_thongtinyte.data.model.CounterAppointment
import com.example.app_thongtinyte.data.model.QueueEntry
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.CheckInResult
import com.example.app_thongtinyte.data.repository.TiepNhanRepository
import kotlinx.coroutines.launch

/** Kết quả một thao tác tại quầy để màn hình hiển thị (check-in hoặc đổi thứ tự). */
sealed interface CounterOutcome {
    data class CheckIn(val appointmentId: String, val result: CheckInResult) : CounterOutcome
    data class Reorder(val result: ChangeResult) : CounterOutcome
    data class Failed(val message: String, val offline: Boolean) : CounterOutcome
}

/**
 * Dùng chung (phạm vi Activity) cho các màn lễ tân: lịch hôm nay, hàng đợi, check-in, điều phối thứ tự.
 * Mã lễ tân đang đăng nhập lấy từ SessionManager và truyền vào mọi thao tác ghi.
 */
class ReceptionViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = TiepNhanRepository()
    private val session = SessionManager.get(app)

    private val _today = MutableLiveData<UiState<List<CounterAppointment>>>(UiState.Loading)
    val today: LiveData<UiState<List<CounterAppointment>>> = _today

    private val _queue = MutableLiveData<UiState<List<QueueEntry>>>(UiState.Loading)
    val queue: LiveData<UiState<List<QueueEntry>>> = _queue

    private val _outcome = MutableLiveData<Event<CounterOutcome>?>(null)
    val outcome: LiveData<Event<CounterOutcome>?> = _outcome

    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy

    val staffName: String get() = session.current()?.fullName?.trim()?.split(" ")?.lastOrNull().orEmpty()
    private val staffId get() = session.requireUserId()

    fun reloadToday() {
        viewModelScope.launch {
            _today.value = UiState.Loading
            _today.value = loadList("Chưa có lịch", "Hôm nay chưa có lịch hẹn.") { repo.today() }
        }
    }

    fun reloadQueue() {
        viewModelScope.launch {
            _queue.value = UiState.Loading
            _queue.value = loadList("Không còn lượt chờ", "Lượt đã hoàn tất không xuất hiện lại trong danh sách chờ.") { repo.queue() }
        }
    }

    fun reloadAll() { reloadToday(); reloadQueue() }

    /** Tải lại âm thầm (màn tự làm mới 5–8 giây/lần và khi quay lại màn): không nháy Loading, không ghi đè bằng lỗi thoáng qua. */
    suspend fun refreshToday() = _today.refreshQuietly("Chưa có lịch", "Hôm nay chưa có lịch hẹn.") { repo.today() }
    suspend fun refreshQueue() = _queue.refreshQuietly("Không còn lượt chờ", "Lượt đã hoàn tất không xuất hiện lại trong danh sách chờ.") { repo.queue() }
    suspend fun refreshAll() { refreshToday(); refreshQueue() }

    fun checkIn(appointmentId: String) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out = try {
                CounterOutcome.CheckIn(appointmentId, repo.checkIn(staffId, appointmentId))
            } catch (e: DbException) {
                CounterOutcome.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION)
            }
            _busy.value = false
            _outcome.value = Event(out)
            if (out is CounterOutcome.CheckIn && out.result is CheckInResult.Success) refreshAll()
        }
    }

    fun setPriority(queueId: String, priority: Int, reason: String) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out = try {
                CounterOutcome.Reorder(repo.setPriority(staffId, queueId, priority, reason))
            } catch (e: DbException) {
                CounterOutcome.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION)
            }
            _busy.value = false
            _outcome.value = Event(out)
            if (out is CounterOutcome.Reorder && out.result is ChangeResult.Success) refreshQueue()
        }
    }
}
