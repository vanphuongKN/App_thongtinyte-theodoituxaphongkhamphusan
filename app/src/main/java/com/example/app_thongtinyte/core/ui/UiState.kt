package com.example.app_thongtinyte.core.ui

import com.example.app_thongtinyte.core.db.DbException

/**
 * Trạng thái chung của một màn tải dữ liệu: đang tải / có dữ liệu / rỗng / lỗi / mất kết nối.
 * ViewModel phát ra [UiState]; Fragment đưa vào [StateView] (xem [StateView.render]).
 */
sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Content<T>(val data: T) : UiState<T>
    data class Empty(val title: String, val message: String? = null) : UiState<Nothing>
    data class Error(val message: String, val offline: Boolean = false) : UiState<Nothing>
}

/** Chạy [block] và đổi kết quả/lỗi thành [UiState]; danh sách rỗng thành [UiState.Empty]. */
suspend fun <T> loadList(emptyTitle: String, emptyMessage: String? = null, block: suspend () -> List<T>): UiState<List<T>> =
    try {
        val items = block()
        if (items.isEmpty()) UiState.Empty(emptyTitle, emptyMessage) else UiState.Content(items)
    } catch (e: DbException) {
        UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
    }
