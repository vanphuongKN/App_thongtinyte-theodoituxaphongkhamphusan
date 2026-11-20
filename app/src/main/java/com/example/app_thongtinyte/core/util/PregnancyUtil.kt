package com.example.app_thongtinyte.core.util

/** Tính tuổi thai theo ngày đầu kỳ kinh cuối (quy ước 280 ngày = 40 tuần). */
object PregnancyUtil {
    const val FULL_TERM_DAYS = 280

    data class Age(val weeks: Int, val days: Int) {
        val totalDays get() = weeks * 7 + days
        /** "24 tuần 3 ngày" */
        override fun toString(): String = "$weeks tuần $days ngày"
    }

    /** Tuổi thai (tuần + ngày); null nếu chưa có ngày kinh cuối hoặc ngày ở tương lai. */
    fun gestationalAge(lmpEpochDay: Long?, todayEpochDay: Long = DateUtil.todayVn()): Age? {
        if (lmpEpochDay == null) return null
        val d = (todayEpochDay - lmpEpochDay).toInt()
        if (d < 0) return null
        return Age(d / 7, d % 7)
    }

    /** Ngày dự sinh = ngày kinh cuối + 280 ngày. */
    fun dueDate(lmpEpochDay: Long): Long = lmpEpochDay + FULL_TERM_DAYS

    /** Số ngày còn lại đến ngày dự sinh (âm nếu đã quá ngày). */
    fun daysToDue(dueEpochDay: Long, todayEpochDay: Long = DateUtil.todayVn()): Int = (dueEpochDay - todayEpochDay).toInt()

    /** Tam cá nguyệt: 1 (đến hết tuần 13), 2 (tuần 14–27), 3 (từ tuần 28). */
    fun trimester(age: Age): Int = when {
        age.weeks < 14 -> 1
        age.weeks < 28 -> 2
        else -> 3
    }
}
