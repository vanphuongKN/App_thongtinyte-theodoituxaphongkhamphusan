package com.example.app_thongtinyte.feature.patient

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.loadList
import com.example.app_thongtinyte.data.model.Doctor
import com.example.app_thongtinyte.data.model.Service
import com.example.app_thongtinyte.data.repository.DichVuRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** BN06: danh sách dịch vụ, dịch vụ đang chọn, và bác sĩ thực hiện dịch vụ đó. */
class Bn06ServicesViewModel(private val repo: DichVuRepository = DichVuRepository()) : ViewModel() {

    private val _services = MutableLiveData<UiState<List<Service>>>(UiState.Loading)
    val services: LiveData<UiState<List<Service>>> = _services

    private val _selectedId = MutableLiveData<String?>(null)
    val selectedId: LiveData<String?> = _selectedId

    private val _doctors = MutableLiveData<UiState<List<Doctor>>>(UiState.Loading)
    val doctors: LiveData<UiState<List<Doctor>>> = _doctors

    private var doctorsJob: Job? = null

    init { reload() }

    fun reload() {
        viewModelScope.launch {
            _services.value = UiState.Loading
            val st = loadList("Chưa có dịch vụ", "Phòng khám chưa mở dịch vụ nào.") { repo.listActive() }
            _services.value = st
            if (st is UiState.Content) {
                // giữ dịch vụ đang chọn nếu còn, nếu không chọn dịch vụ đầu tiên
                val keep = _selectedId.value?.takeIf { id -> st.data.any { it.id == id } }
                select(keep ?: st.data.first().id, force = true)
            }
        }
    }

    fun select(serviceId: String, force: Boolean = false) {
        if (!force && serviceId == _selectedId.value) return
        _selectedId.value = serviceId
        doctorsJob?.cancel()
        doctorsJob = viewModelScope.launch {
            _doctors.value = UiState.Loading
            _doctors.value = loadList("Chưa có bác sĩ", "Chưa có bác sĩ cho dịch vụ này.") { repo.doctorsFor(serviceId) }
        }
    }

    fun selectedService(): Service? =
        (_services.value as? UiState.Content)?.data?.firstOrNull { it.id == _selectedId.value }

}
