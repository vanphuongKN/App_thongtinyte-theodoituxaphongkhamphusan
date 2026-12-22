package com.example.app_thongtinyte.feature.doctor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.Notice
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.loadList
import com.example.app_thongtinyte.core.ui.refreshQuietly
import com.example.app_thongtinyte.data.model.Doctor
import com.example.app_thongtinyte.data.model.DoctorCase
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.data.repository.DichVuRepository
import com.example.app_thongtinyte.data.repository.HoSoBacSiRepository
import com.example.app_thongtinyte.data.repository.KhamBenhRepository
import com.example.app_thongtinyte.data.repository.StartResult
import kotlinx.coroutines.launch

/** Kết quả bấm "Bắt đầu khám" để màn hình điều hướng hoặc báo lỗi. */
data class StartOutcome(val appointmentId: String, val result: StartResult?, val error: String? = null)

/**
 * Dùng chung (phạm vi Activity) cho các màn bác sĩ: thông tin bác sĩ, ca làm hôm nay, hàng đợi, hồ sơ phụ trách.
 * Mã bác sĩ lấy từ SessionManager và đưa vào mọi truy vấn (bác sĩ chỉ thấy dữ liệu của mình).
 */
class DoctorViewModel(app: Application) : AndroidViewModel(app) {
    private val session = SessionManager.get(app)
    private val kham = KhamBenhRepository()
    private val hoSo = HoSoBacSiRepository()
    private val dichVu = DichVuRepository()

    val doctorId: String get() = session.requireUserId()

    private val _doctor = MutableLiveData<Doctor?>(null)
    val doctor: LiveData<Doctor?> = _doctor

    private val _shift = MutableLiveData<Triple<Int, Long?, Long?>?>(null)
    val shift: LiveData<Triple<Int, Long?, Long?>?> = _shift

    private val _queue = MutableLiveData<UiState<List<DoctorCase>>>(UiState.Loading)
    val queue: LiveData<UiState<List<DoctorCase>>> = _queue

    private val _profiles = MutableLiveData<UiState<List<Pair<PregnancyProfile, String>>>>(UiState.Loading)
    val profiles: LiveData<UiState<List<Pair<PregnancyProfile, String>>>> = _profiles

    private val _notice = MutableLiveData<Event<Notice>?>(null)
    val notice: LiveData<Event<Notice>?> = _notice

    private val _start = MutableLiveData<Event<StartOutcome>?>(null)
    val start: LiveData<Event<StartOutcome>?> = _start

    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy

    fun reloadAll() { reloadInfo(); reloadQueue(); reloadProfiles() }

    fun reloadInfo() {
        viewModelScope.launch {
            runCatching {
                _doctor.value = dichVu.getDoctor(doctorId)
                _shift.value = kham.todayShift(doctorId)
            }
        }
    }

    fun reloadQueue() {
        viewModelScope.launch {
            _queue.value = UiState.Loading
            _queue.value = loadList("Chưa có lượt chờ", "Đợi lễ tân tiếp nhận lượt tiếp theo.") { kham.queue(doctorId) }
        }
    }

    /** Tải lại âm thầm hàng đợi + ca làm (màn tự làm mới): không nháy Loading, lỗi thoáng qua không xóa dữ liệu đang hiển thị. */
    suspend fun refreshQueue() = _queue.refreshQuietly("Chưa có lượt chờ", "Đợi lễ tân tiếp nhận lượt tiếp theo.") { kham.queue(doctorId) }

    suspend fun refreshInfo() {
        try {
            val shift = kham.todayShift(doctorId)
            if (_shift.value != shift) _shift.value = shift
        } catch (_: DbException) { /* giữ dữ liệu cũ */ }
    }

    fun reloadProfiles() {
        viewModelScope.launch {
            _profiles.value = UiState.Loading
            _profiles.value = loadList("Chưa có hồ sơ", "Chưa có hồ sơ được phân công.") { hoSo.accessible(doctorId) }
        }
    }

    fun announce(n: Notice) { _notice.value = Event(n) }

    fun startExam(appointmentId: String) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out = try {
                StartOutcome(appointmentId, kham.startExam(doctorId, appointmentId))
            } catch (e: DbException) {
                StartOutcome(appointmentId, null, e.userMessage)
            }
            _busy.value = false
            _start.value = Event(out)
            if (out.result is StartResult.Started) refreshQueue()
        }
    }
}
