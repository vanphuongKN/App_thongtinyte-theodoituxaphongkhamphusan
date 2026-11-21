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
import com.example.app_thongtinyte.data.model.Prescription
import com.example.app_thongtinyte.data.model.RxItem
import com.example.app_thongtinyte.data.repository.BenhAnRepository
import com.example.app_thongtinyte.data.repository.DonThuocRepository
import com.example.app_thongtinyte.data.repository.KhamBenhRepository
import com.example.app_thongtinyte.data.repository.RxResult
import kotlinx.coroutines.launch

data class RxData(val case: DoctorCase, val record: BenhAn?, val rx: Prescription?)

sealed interface RxAction {
    data object Saved : RxAction
    data object Issued : RxAction
    data object AdjustStarted : RxAction
    data class Rejected(val message: String) : RxAction
    data class Failed(val message: String, val offline: Boolean, val retry: () -> Unit) : RxAction
}

/** BS08: giữ bản làm việc của đơn (danh sách thuốc) trong ViewModel; "Lưu nháp" ghi toàn bộ xuống DB. */
class Bs08RxViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val appointmentId: String = handle["appointmentId"]!!
    private val doctorId get() = SessionManager.get(getApplication()).requireUserId()
    private val kham = KhamBenhRepository()
    private val benhAn = BenhAnRepository()
    val rxRepo = DonThuocRepository()

    private val _state = MutableLiveData<UiState<RxData>>(UiState.Loading)
    val state: LiveData<UiState<RxData>> = _state

    /** Danh sách thuốc đang soạn (có thể chưa lưu). */
    private val _items = MutableLiveData<List<RxItem>>(emptyList())
    val items: LiveData<List<RxItem>> = _items

    private val _dirty = MutableLiveData(false)
    val dirty: LiveData<Boolean> = _dirty

    private val _action = MutableLiveData<Event<RxAction>?>(null)
    val action: LiveData<Event<RxAction>?> = _action

    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy

    init { load() }

    fun load(keepEditing: Boolean = false) {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val c = kham.case(doctorId, appointmentId)
                if (c == null) UiState.Error("Không tìm thấy ca khám này.")
                else {
                    val rx = rxRepo.current(doctorId, appointmentId)
                    if (!keepEditing || _dirty.value != true) { _items.value = rx?.items.orEmpty(); _dirty.value = false }
                    UiState.Content(RxData(c, benhAn.current(doctorId, appointmentId), rx))
                }
            } catch (e: DbException) {
                UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    fun addItem(item: RxItem) { _items.value = _items.value.orEmpty() + item; _dirty.value = true }
    fun removeItem(index: Int) { _items.value = _items.value.orEmpty().filterIndexed { i, _ -> i != index }; _dirty.value = true }

    fun saveDraft(): Unit = launchAction({ saveDraft() }) {
        when (val x = rxRepo.saveDraft(doctorId, appointmentId, _items.value.orEmpty())) {
            is RxResult.Saved -> { _dirty.value = false; RxAction.Saved }
            is RxResult.NotAllowed -> RxAction.Rejected(x.message)
        }
    }

    /** Lưu nháp rồi phát hành ngay. */
    fun issue(): Unit = launchAction({ issue() }) {
        val saved = rxRepo.saveDraft(doctorId, appointmentId, _items.value.orEmpty())
        if (saved is RxResult.NotAllowed) return@launchAction RxAction.Rejected(saved.message)
        _dirty.value = false
        when (val x = rxRepo.issue(doctorId, appointmentId)) {
            is RxResult.Saved -> RxAction.Issued
            is RxResult.NotAllowed -> RxAction.Rejected(x.message)
        }
    }

    fun startAdjustment(reason: String): Unit = launchAction({ startAdjustment(reason) }) {
        when (val x = rxRepo.startAdjustment(doctorId, appointmentId, reason)) {
            is RxResult.Saved -> RxAction.AdjustStarted
            is RxResult.NotAllowed -> RxAction.Rejected(x.message)
        }
    }

    private fun launchAction(retry: Bs08RxViewModel.() -> Unit, block: suspend () -> RxAction) {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out = try { block() } catch (e: DbException) { RxAction.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION) { retry() } }
            _busy.value = false
            _action.value = Event(out)
            if (out is RxAction.Saved || out is RxAction.Issued || out is RxAction.AdjustStarted) load()
        }
    }
}
