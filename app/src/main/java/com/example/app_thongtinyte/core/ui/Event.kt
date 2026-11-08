package com.example.app_thongtinyte.core.ui

/**
 * Sự kiện chỉ xử lý MỘT lần (ví dụ "vừa đặt lịch xong" để hiện banner). Tránh hiện lại khi xoay máy.
 * `liveData.observe { it.consume()?.let { ... } }`
 */
class Event<out T>(private val content: T) {
    private var handled = false
    fun consume(): T? = if (handled) null else { handled = true; content }
    fun peek(): T = content
}
