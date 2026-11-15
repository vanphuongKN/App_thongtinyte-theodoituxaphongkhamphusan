package com.example.app_thongtinyte.feature.auth

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.Role
import com.example.app_thongtinyte.core.session.Session
import com.example.app_thongtinyte.data.repository.AuthRepository
import com.example.app_thongtinyte.data.repository.LoginResult
import kotlinx.coroutines.launch

/** Trạng thái màn đăng nhập – Fragment chỉ quan sát và hiển thị, không biết SQL. */
sealed interface LoginUiState {
    data object Idle : LoginUiState
    data object Loading : LoginUiState
    data class Success(val session: Session) : LoginUiState
    /** [kind] cho Fragment biết đặt lỗi ở đâu; [offline] = lỗi kết nối (hiện nút Thử lại). */
    data class Error(val kind: Kind, val message: String? = null, val offline: Boolean = false) : LoginUiState
    enum class Kind { CREDENTIALS, LOCKED, ROLE, CONNECTION }
}

/** Dùng chung cho 4 màn đăng nhập; vai trò được phép truyền vào từng lần gọi. */
class LoginViewModel(private val auth: AuthRepository = AuthRepository()) : ViewModel() {

    private val _state = MutableLiveData<LoginUiState>(LoginUiState.Idle)
    val state: LiveData<LoginUiState> = _state

    /** [allowedRole] = null: man dang nhap chung, chap nhan moi vai tro (phan quyen theo tai khoan). */
    fun login(identifier: String, password: String, allowedRole: Role?) {
        if (_state.value is LoginUiState.Loading) return
        _state.value = LoginUiState.Loading
        viewModelScope.launch {
            _state.value = try {
                when (val r = auth.login(identifier, password, allowedRole?.let { setOf(it) } ?: Role.values().toSet())) {
                    is LoginResult.Success -> LoginUiState.Success(r.session)
                    LoginResult.WrongCredentials -> LoginUiState.Error(LoginUiState.Kind.CREDENTIALS)
                    LoginResult.Locked -> LoginUiState.Error(LoginUiState.Kind.LOCKED)
                    LoginResult.WrongRole -> LoginUiState.Error(LoginUiState.Kind.ROLE)
                }
            } catch (e: DbException) {
                LoginUiState.Error(LoginUiState.Kind.CONNECTION, e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    /** Gọi sau khi Fragment đã xử lý kết quả để không lặp lại khi xoay máy. */
    fun consume() { _state.value = LoginUiState.Idle }
}
