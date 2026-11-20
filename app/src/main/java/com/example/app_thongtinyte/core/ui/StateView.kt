package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.databinding.ViewStateBinding

/**
 * Lớp phủ trạng thái dùng chung. Đặt đè lên danh sách/nội dung; [render] tự ẩn khi có dữ liệu.
 *
 * ```
 * vm.state.observe(viewLifecycleOwner) { st -> stateView.render(st, onRetry = vm::reload); list.isVisible = st is UiState.Content }
 * ```
 */
class StateView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    private val b = ViewStateBinding.inflate(LayoutInflater.from(context), this)

    init { visibility = GONE }

    fun showLoading() = show(loading = true)

    fun showEmpty(title: String, message: String? = null) =
        show(iconRes = R.drawable.ic_list, title = title, message = message)

    fun showError(message: String, onRetry: (() -> Unit)? = null) =
        show(iconRes = R.drawable.ic_info, title = context.getString(R.string.state_error_title), message = message, onRetry = onRetry)

    /** Mất kết nối: có nút Thử lại (không tạo dữ liệu trùng vì chỉ đọc lại). */
    fun showOffline(message: String, onRetry: (() -> Unit)? = null) =
        show(iconRes = R.drawable.ic_phone, title = context.getString(R.string.state_offline_title), message = message, onRetry = onRetry)

    fun hide() { visibility = GONE }

    /** Đưa [UiState] vào view. Trả về true nếu đang có nội dung (view tự ẩn). */
    fun render(state: UiState<*>, onRetry: (() -> Unit)? = null): Boolean {
        when (state) {
            UiState.Loading -> showLoading()
            is UiState.Content<*> -> hide()
            is UiState.Empty -> showEmpty(state.title, state.message)
            is UiState.Error -> if (state.offline) showOffline(state.message, onRetry) else showError(state.message, onRetry)
        }
        return state is UiState.Content<*>
    }

    private fun show(
        loading: Boolean = false, iconRes: Int = R.drawable.ic_info,
        title: String? = null, message: String? = null, onRetry: (() -> Unit)? = null,
    ) {
        visibility = VISIBLE
        b.stateProgress.visibility = if (loading) VISIBLE else GONE
        b.stateMessageBox.visibility = if (loading) GONE else VISIBLE
        if (loading) return
        b.stateIcon.setImageResource(iconRes)
        b.stateTitle.text = title
        b.stateMessage.text = message.orEmpty()
        b.stateMessage.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
        b.stateRetry.visibility = if (onRetry != null) View.VISIBLE else View.GONE
        b.stateRetry.setOnClickListener { onRetry?.invoke() }
    }
}
