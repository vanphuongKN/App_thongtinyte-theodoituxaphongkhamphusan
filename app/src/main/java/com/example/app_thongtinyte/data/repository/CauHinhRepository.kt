package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper

/** Đọc cấu hình phòng khám (CauHinhPhongKham). Ghi cấu hình (QTV12) sẽ thêm ở GĐ 3. */
class CauHinhRepository {

    suspend fun getString(key: String, default: String): String =
        DbHelper.queryOne("SELECT GiaTriCauHinh FROM dbo.CauHinhPhongKham WHERE KhoaCauHinh = ?", key) { it.getString(1) } ?: default

    suspend fun getInt(key: String, default: Int): Int = getString(key, default.toString()).trim().toIntOrNull() ?: default

    /** Các quy tắc đặt/hủy/dời dùng ở màn bệnh nhân. */
    suspend fun bookingRules(): BookingRules = BookingRules(
        minBookingHours = getInt("BOOKING_MIN_HOURS", 2),
        cancelBeforeHours = getInt("CANCEL_BEFORE_HOURS", 4),
        rescheduleBeforeHours = getInt("RESCHEDULE_BEFORE_HOURS", 4),
        clinicPhone = getString("CLINIC_PHONE", ""),
        maxUpcoming = getInt("MAX_UPCOMING_APPOINTMENTS", 3),
    )
}

data class BookingRules(
    val minBookingHours: Int,
    val cancelBeforeHours: Int,
    val rescheduleBeforeHours: Int,
    val clinicPhone: String,
    val maxUpcoming: Int = 3,
)
