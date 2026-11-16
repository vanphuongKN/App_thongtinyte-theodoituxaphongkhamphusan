package com.example.app_thongtinyte.feature.doctor

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.data.model.BenhAn
import com.example.app_thongtinyte.data.model.DoctorCase
import com.example.app_thongtinyte.data.repository.BenhAnRepository
import com.example.app_thongtinyte.data.repository.KhamBenhRepository
import com.example.app_thongtinyte.data.repository.RecordResult
import kotlinx.coroutines.launch

/** Dữ liệu màn BS06: ca khám + phiên bản bệnh án hiện hành (null nếu chưa ghi). */
data class ExamData(val case: DoctorCase, val record: BenhAn?)

/** Nội dung biểu mẫu – giữ lại để "Thử lại lưu" khi mất kết nối mà không mất chữ đã nhập. */
data class ExamForm(val symptoms: String, val findings: String, val conclusion: String, val advice: String, val followUpDay: Long?)

sealed interface ExamAction {
    data class Saved(val record: BenhAn) : ExamAction
    data class Signed(val record: BenhAn) : ExamAction
    data class AdjustStarted(val record: BenhAn) : ExamAction
    data class Rejected(val message: String) : ExamAction
    /** Lỗi kết nối: [retry] chạy lại đúng thao tác vừa thất bại. */
    data class Failed(val message: String, val offline: Boolean, val retry: () -> Unit) : ExamAction
}

class Bs06ExamViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val appointmentId: String = handle["appointmentId"]!!
    private val doctorId get() = SessionManager.get(getApplication()).requireUserId()
    private val kham = KhamBenhRepository()
    private val benhAn = BenhAnRepository()

    private val _state = MutableLiveData<UiState<ExamData>>(UiState.Loading)
    val state: LiveData<UiState<ExamData>> = _state

    private val _action = MutableLiveData<Event<ExamAction>?>(null)
    val action: LiveData<Event<ExamAction>?> = _action

    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy

    /** Đã đổ dữ liệu vào ô nhập chưa (tránh ghi đè chữ đang gõ khi xoay máy). */
    var formInitialized = false
    var followUpDay: Long? = null

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val c = kham.case(doctorId, appointmentId)
                if (c == null) UiState.Error("Không tìm thấy ca khám này.")
                else UiState.Content(ExamData(c, benhAn.current(doctorId, appointmentId)))
            } catch (e: DbException) {
                UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    fun saveDraft(f: ExamForm) = run(f) { benhAn.saveDraft(doctorId, appointmentId, f.symptoms, f.findings, f.conclusion, f.advice, f.followUpDay) }
        .let { }

    /** Lưu nội dung hiện tại rồi xác nhận (ký) ngay – kết luận bắt buộc. */
    fun sign(f: ExamForm) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out: ExamAction = try {
                val saved = benhAn.saveDraft(doctorId, appointmentId, f.symptoms, f.findings, f.conclusion, f.advice, f.followUpDay)
                if (saved is RecordResult.NotAllowed) ExamAction.Rejected(saved.message)
                else when (val s = benhAn.sign(doctorId, appointmentId)) {
                    is RecordResult.Saved -> ExamAction.Signed(s.record)
                    is RecordResult.NotAllowed -> ExamAction.Rejected(s.message)
                }
            } catch (e: DbException) {
                ExamAction.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION) { sign(f) }
            }
            finish(out)
        }
    }

    fun startAdjustment(reason: String) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out: ExamAction = try {
                when (val r = benhAn.startAdjustment(doctorId, appointmentId, reason)) {
                    is RecordResult.Saved -> ExamAction.AdjustStarted(r.record)
                    is RecordResult.NotAllowed -> ExamAction.Rejected(r.message)
                }
            } catch (e: DbException) {
                ExamAction.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION) { startAdjustment(reason) }
            }
            finish(out)
        }
    }

    private fun run(f: ExamForm, op: suspend () -> RecordResult) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out: ExamAction = try {
                when (val r = op()) {
                    is RecordResult.Saved -> ExamAction.Saved(r.record)
                    is RecordResult.NotAllowed -> ExamAction.Rejected(r.message)
                }
            } catch (e: DbException) {
                ExamAction.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION) { saveDraft(f) }
            }
            finish(out)
        }
    }

    private fun finish(out: ExamAction) {
        _busy.value = false
        _action.value = Event(out)
        if (out is ExamAction.Saved || out is ExamAction.Signed || out is ExamAction.AdjustStarted) {
            if (out is ExamAction.AdjustStarted || out is ExamAction.Signed) formInitialized = false
            load()
        }
    }
}
