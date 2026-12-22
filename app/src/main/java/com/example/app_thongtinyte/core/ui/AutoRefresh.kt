package com.example.app_thongtinyte.core.ui

import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Tự làm mới màn hình để nhiều máy dùng chung CSDL luôn thấy dữ liệu của nhau (lịch hẹn, hàng chờ).
 *
 *  - Chạy [action] NGAY khi màn hiện ra / khi quay lại màn (từ màn khác, từ nền), rồi lặp lại mỗi 5,5–8,5 giây.
 *  - Chỉ chạy khi màn đang hiển thị (STARTED); ẩn đi hoặc app xuống nền thì dừng, không tốn pin / kết nối.
 *  - Mỗi vòng chờ [action] xong mới đếm giờ cho vòng sau nên không bao giờ có hai lần tải chồng nhau.
 *  - [action] chạy trên luồng chính nhưng mọi truy vấn CSDL chạy ở Dispatchers.IO (xem DbHelper), không làm đơ giao diện.
 *
 * Gọi trong onViewCreated. [action] nên dùng [refreshQuietly] để không nháy vòng xoay và không vẽ lại khi dữ liệu không đổi.
 */
fun Fragment.autoRefresh(intervalMs: Long = AUTO_REFRESH_MS, action: suspend () -> Unit) {
    val owner = viewLifecycleOwner
    owner.lifecycleScope.launch {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    action()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // một lần tải lỗi không được làm sập màn hình; vòng sau thử lại
                }
                delay(intervalMs + (-1_500L..1_500L).random())
            }
        }
    }
}

const val AUTO_REFRESH_MS = 7_000L

/**
 * Tải lại một danh sách "âm thầm" cho màn tự làm mới:
 *  - không đặt trạng thái Loading (không nháy vòng xoay) nếu màn đã có nội dung;
 *  - lỗi / mất mạng thoáng qua KHÔNG xóa dữ liệu đang hiển thị;
 *  - chỉ phát trạng thái mới khi dữ liệu thực sự thay đổi (không vẽ lại danh sách, không mất vị trí cuộn).
 */
suspend fun <T> MutableLiveData<UiState<List<T>>>.refreshQuietly(
    emptyTitle: String, emptyMessage: String? = null, block: suspend () -> List<T>,
): Unit = applyQuietly(loadList(emptyTitle, emptyMessage, block))

fun <S> MutableLiveData<UiState<S>>.applyQuietly(fresh: UiState<S>) {
    val cur = value
    val showingData = cur is UiState.Content || cur is UiState.Empty
    when {
        fresh is UiState.Error && showingData -> Unit
        fresh == cur -> Unit
        else -> value = fresh
    }
}
