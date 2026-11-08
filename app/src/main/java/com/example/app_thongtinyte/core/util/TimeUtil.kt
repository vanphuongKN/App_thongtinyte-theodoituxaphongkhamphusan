package com.example.app_thongtinyte.core.util

import java.sql.ResultSet
import java.sql.Timestamp
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * DB lưu mọi thời điểm theo UTC (DATETIME2). App hiển thị giờ Việt Nam.
 * Mọi chỗ đọc/ghi/hiển thị giờ PHẢI đi qua file này để không lệch múi giờ.
 */
object TimeUtil {
    val UTC: TimeZone = TimeZone.getTimeZone("UTC")
    val VN: TimeZone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")

    private fun fmt(pattern: String) = SimpleDateFormat(pattern, Locale("vi", "VN")).apply { timeZone = VN }

    fun formatDateTime(utcMillis: Long): String = fmt("dd/MM/yyyy HH:mm").format(Date(utcMillis))
    fun formatDate(utcMillis: Long): String = fmt("dd/MM/yyyy").format(Date(utcMillis))
    fun formatTime(utcMillis: Long): String = fmt("HH:mm").format(Date(utcMillis))

    private val WEEKDAYS = arrayOf("Chủ nhật", "Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy")
    private val WEEKDAYS_SHORT = arrayOf("CN", "T2", "T3", "T4", "T5", "T6", "T7")

    private fun weekdayIndex(utcMillis: Long): Int =
        Calendar.getInstance(VN).apply { timeInMillis = utcMillis }.get(Calendar.DAY_OF_WEEK) - 1

    /** "Thứ Tư" */
    fun weekday(utcMillis: Long): String = WEEKDAYS[weekdayIndex(utcMillis)]

    /** "T4" */
    fun weekdayShort(utcMillis: Long): String = WEEKDAYS_SHORT[weekdayIndex(utcMillis)]

    /** "07/10" */
    fun formatDayMonth(utcMillis: Long): String = fmt("dd/MM").format(Date(utcMillis))

    /** "Thứ Tư, 07 tháng 10, 2026" */
    fun formatLongDate(utcMillis: Long): String =
        weekday(utcMillis) + ", " + fmt("dd 'tháng' M, yyyy").format(Date(utcMillis))

    /** "Thứ Tư, 07/10" */
    fun formatDayMonthWeekday(utcMillis: Long): String = weekday(utcMillis) + ", " + formatDayMonth(utcMillis)

    /** "09:00 – 09:30" */
    fun formatRange(startUtc: Long, endUtc: Long): String = formatTime(startUtc) + " – " + formatTime(endUtc)

    /** Số ngày (epoch day) theo giờ VN của một thời điểm UTC – dùng để gom khung giờ theo ngày. */
    fun vnDay(utcMillis: Long): Long = Math.floorDiv(utcMillis + 7 * 3_600_000L, 86_400_000L)

    /** Bắt đầu ngày hiện tại theo giờ VN, trả về mili-giây UTC. */
    fun startOfTodayVn(now: Long = System.currentTimeMillis()): Long =
        Calendar.getInstance(VN).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    fun toTimestamp(utcMillis: Long): Timestamp = Timestamp(utcMillis)
}

/** Đọc cột DATETIME2 (UTC) thành mili-giây UTC; null nếu cột NULL. */
fun ResultSet.getUtcMillis(column: String): Long? =
    getTimestamp(column, Calendar.getInstance(TimeUtil.UTC))?.time

/** Định dạng tiền VND: 300000 -> "300.000 đ". */
fun formatVnd(amount: Number): String =
    NumberFormat.getNumberInstance(Locale("vi", "VN")).format(amount.toLong()) + " đ"
