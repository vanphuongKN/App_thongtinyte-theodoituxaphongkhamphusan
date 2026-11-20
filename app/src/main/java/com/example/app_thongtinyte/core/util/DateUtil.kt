package com.example.app_thongtinyte.core.util

import java.sql.ResultSet

/**
 * Ngày (không có giờ) tính theo "số ngày kể từ 01/01/1970" (epoch day), không dùng java.time
 * vì minSdk 24 chưa có. Cột DATE trong DB (ngày kinh cuối, ngày dự sinh...) đi qua file này.
 */
object DateUtil {
    private const val MILLIS_PER_DAY = 86_400_000L

    /** Thuật toán "days from civil" (Howard Hinnant) – đúng cho mọi ngày dương lịch. */
    fun epochDay(year: Int, month: Int, day: Int): Long {
        val y = if (month <= 2) year - 1 else year
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val mp = (month + 9) % 12
        val doy = (153 * mp + 2) / 5 + day - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }

    data class Ymd(val year: Int, val month: Int, val day: Int)

    fun fromEpochDay(epochDay: Long): Ymd {
        val z = epochDay + 719_468L
        val era = (if (z >= 0) z else z - 146_096) / 146_097
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = (doy - (153 * mp + 2) / 5 + 1).toInt()
        val m = (if (mp < 10) mp + 3 else mp - 9).toInt()
        return Ymd((if (m <= 2) y + 1 else y).toInt(), m, d)
    }

    /** "2026-11-17" -> epoch day; null nếu sai định dạng. */
    fun parseIso(text: String?): Long? {
        val m = Regex("""^(\d{4})-(\d{2})-(\d{2})""").find(text ?: return null) ?: return null
        val (y, mo, d) = m.destructured
        return epochDay(y.toInt(), mo.toInt(), d.toInt())
    }

    fun formatDmy(epochDay: Long): String {
        val (y, m, d) = fromEpochDay(epochDay)
        return "%02d/%02d/%04d".format(d, m, y)
    }

    /** epoch day -> "2026-11-17" (dùng cho tham số DATE của SQL). */
    fun formatIso(epochDay: Long): String {
        val (y, m, d) = fromEpochDay(epochDay)
        return "%04d-%02d-%02d".format(y, m, d)
    }

    /** "17/11/2026" (hoặc 17-11-2026, 17.11.2026) -> epoch day; null nếu sai định dạng hoặc ngày không có thật. */
    fun parseDmy(text: String?): Long? {
        val m = Regex("""^\s*(\d{1,2})[/\-.](\d{1,2})[/\-.](\d{4})\s*$""").find(text ?: return null) ?: return null
        val (d, mo, y) = m.destructured
        val day = epochDay(y.toInt(), mo.toInt(), d.toInt())
        val back = fromEpochDay(day)
        return if (back.day == d.toInt() && back.month == mo.toInt() && back.year == y.toInt()) day else null
    }

    /** Hôm nay theo giờ Việt Nam (UTC+7). */
    fun todayVn(nowMillis: Long = System.currentTimeMillis()): Long =
        Math.floorDiv(nowMillis + 7 * 3_600_000L, MILLIS_PER_DAY)
}

/** Đọc cột DATE thành epoch day; null nếu cột NULL. */
fun ResultSet.getEpochDay(column: String): Long? = DateUtil.parseIso(getString(column))
