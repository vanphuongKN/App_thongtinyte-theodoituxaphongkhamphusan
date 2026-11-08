package com.example.app_thongtinyte.core.ui

/** Thông báo ngắn hiển thị bằng [FeedbackBanner] (loại, tiêu đề, nội dung). */
data class Notice(val type: FeedbackBanner.Type, val title: String, val message: String? = null)
