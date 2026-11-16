package com.example.app_thongtinyte.feature.patient

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.loadList
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.data.repository.HoSoThaiKyRepository
import kotlinx.coroutines.launch

/** Hồ sơ thai kỳ của bệnh nhân + hồ sơ đang xem. Dùng chung (phạm vi Activity) cho BN03 và BN05. */
class PregnancyViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = HoSoThaiKyRepository()
    private val session = SessionManager.get(app)

    private val _state = MutableLiveData<UiState<List<PregnancyProfile>>>(UiState.Loading)
    val state: LiveData<UiState<List<PregnancyProfile>>> = _state

    private val _selectedId = MutableLiveData<String?>(null)
    val selectedId: LiveData<String?> = _selectedId

    val firstName: String
        get() = session.current()?.fullName?.trim()?.split(" ")?.lastOrNull().orEmpty()

    fun reload() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            val st = loadList("Chưa có hồ sơ thai kỳ", "Tạo hồ sơ để theo dõi tuổi thai.") { repo.listForPatient(session.requireUserId()) }
            _state.value = st
            if (st is UiState.Content) {
                val keep = _selectedId.value?.takeIf { id -> st.data.any { it.id == id } }
                // mặc định: hồ sơ đã xác nhận mới nhất, nếu không có thì hồ sơ mới nhất
                _selectedId.value = keep ?: (st.data.firstOrNull { it.confirmed } ?: st.data.first()).id
            }
        }
    }

    fun select(id: String) { _selectedId.value = id }

    /** Sau khi tạo hồ sơ mới: tải lại và chuyển sang xem hồ sơ đó. */
    fun onCreated(id: String) { _selectedId.value = id; reload() }

    fun selected(): PregnancyProfile? =
        (_state.value as? UiState.Content)?.data?.firstOrNull { it.id == _selectedId.value }
}
