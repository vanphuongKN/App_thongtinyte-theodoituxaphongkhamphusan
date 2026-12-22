package com.example.app_thongtinyte.feature.patient

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.data.model.Doctor
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.data.model.Service
import com.example.app_thongtinyte.data.model.Slot
import com.example.app_thongtinyte.data.repository.BookingResult
import com.example.app_thongtinyte.data.repository.CauHinhRepository
import com.example.app_thongtinyte.data.repository.DichVuRepository
import com.example.app_thongtinyte.data.repository.HoSoThaiKyRepository
import com.example.app_thongtinyte.data.repository.KhungGioRepository
import com.example.app_thongtinyte.data.repository.LichKhamRepository
import kotlinx.coroutines.launch

data class BookingForm(val service: Service, val doctor: Doctor, val profiles: List<PregnancyProfile>)

/** Trạng thái nút "Xác nhận đặt lịch". */
sealed interface BookingUi {
    data object Idle : BookingUi
    data object Submitting : BookingUi
    data class Done(val result: BookingResult) : BookingUi
    data class Failed(val message: String, val offline: Boolean) : BookingUi
}

/** BN07: nạp dịch vụ + bác sĩ + hồ sơ + khung giờ, giữ lựa chọn khi xoay máy, và thực hiện đặt lịch. */
class Bn07BookingViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val serviceId: String = handle["serviceId"]!!
    private val doctorId: String = handle["doctorId"]!!
    private val patientId get() = SessionManager.get(getApplication()).requireUserId()

    private val dichVu = DichVuRepository()
    private val hoSo = HoSoThaiKyRepository()
    private val khungGio = KhungGioRepository()
    private val lichKham = LichKhamRepository()
    private val cauHinh = CauHinhRepository()

    private val _form = MutableLiveData<UiState<BookingForm>>(UiState.Loading)
    val form: LiveData<UiState<BookingForm>> = _form

    private val _slots = MutableLiveData<List<Slot>>(emptyList())
    val slots: LiveData<List<Slot>> = _slots

    private val _booking = MutableLiveData<BookingUi>(BookingUi.Idle)
    val booking: LiveData<BookingUi> = _booking

    /** Lựa chọn của người dùng – nằm trong ViewModel nên không mất khi xoay máy. */
    var selectedProfileId: String? = null
    var selectedSlotId: String? = null

    init { load() }

    fun load() {
        viewModelScope.launch {
            _form.value = UiState.Loading
            try {
                val service = dichVu.get(serviceId)
                val doctor = dichVu.getDoctor(doctorId)
                if (service == null || doctor == null) {
                    _form.value = UiState.Error("Không tìm thấy dịch vụ hoặc bác sĩ.")
                    return@launch
                }
                val profiles = hoSo.listForPatient(patientId)
                if (selectedProfileId == null || profiles.none { it.id == selectedProfileId })
                    selectedProfileId = (profiles.firstOrNull { it.confirmed } ?: profiles.firstOrNull())?.id
                _form.value = UiState.Content(BookingForm(service, doctor, profiles))
                reloadSlots()
            } catch (e: DbException) {
                _form.value = UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    /** Tải lại hồ sơ (sau khi vừa tạo hồ sơ mới) và chọn hồ sơ đó. */
    fun onProfileCreated(id: String) { selectedProfileId = id; load() }

    fun reloadSlots() {
        viewModelScope.launch {
            try {
                val rules = cauHinh.bookingRules()
                val from = System.currentTimeMillis() + rules.minBookingHours * 3_600_000L
                _slots.value = khungGio.slots(doctorId, from, from + 14 * 86_400_000L)
            } catch (e: DbException) {
                _booking.value = BookingUi.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    /** Tải lại âm thầm khung giờ (màn tự làm mới): khung vừa có máy khác đặt sẽ mờ đi, không phải chờ đến lúc bấm xác nhận. */
    suspend fun refreshSlots() {
        try {
            val rules = cauHinh.bookingRules()
            val from = System.currentTimeMillis() + rules.minBookingHours * 3_600_000L
            val fresh = khungGio.slots(doctorId, from, from + 14 * 86_400_000L)
            if (fresh != _slots.value) _slots.value = fresh
        } catch (_: DbException) { /* giữ danh sách cũ */ }
    }

    fun book(reason: String?) {
        val profile = selectedProfileId ?: return
        val slot = selectedSlotId ?: return
        if (_booking.value is BookingUi.Submitting) return
        _booking.value = BookingUi.Submitting
        viewModelScope.launch {
            _booking.value = try {
                BookingUi.Done(lichKham.book(patientId, profile, slot, serviceId, reason))
            } catch (e: DbException) {
                BookingUi.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    /** Sau khi Fragment đã xử lý kết quả. */
    fun consumeBooking() { _booking.value = BookingUi.Idle }
}
