package com.example.app_thongtinyte.core.notify

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.repository.PatientRxItem

/**
 * Nhắc uống thuốc bằng AlarmManager: mỗi (thuốc, giờ) là một báo thức lặp hằng ngày (không cần quyền "báo thức chính xác").
 * Receiver tự hủy báo thức khi đã quá ngày kết thúc của thuốc nên không cần truy cập DB. Báo thức được đặt lại mỗi lần
 * bệnh nhân mở màn "Đơn thuốc & lời nhắc" (không có receiver khởi động lại máy: giới hạn đã biết).
 */
object MedicineReminder {
    const val CHANNEL = "medicine_reminder"
    private const val EXTRA_TITLE = "title"
    private const val EXTRA_TEXT = "text"
    private const val EXTRA_END_DAY = "end_day"
    private const val EXTRA_CODE = "code"

    private fun code(itemId: String, time: String) = (itemId + time).hashCode()

    private fun pending(ctx: Context, itemId: String, time: String, item: PatientRxItem?): PendingIntent {
        val i = Intent(ctx, ReminderReceiver::class.java).apply {
            action = "com.example.app_thongtinyte.REMIND"
            putExtra(EXTRA_CODE, code(itemId, time))
            if (item != null) {
                putExtra(EXTRA_TITLE, ctx.getString(R.string.reminder_title, item.name))
                putExtra(EXTRA_TEXT, ctx.getString(R.string.reminder_text, item.dose, item.instructions))
                putExtra(EXTRA_END_DAY, item.endDay)
            }
        }
        return PendingIntent.getBroadcast(ctx, code(itemId, time), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Đặt lại báo thức cho các thuốc còn hạn; hủy báo thức của giờ đã bị tắt. */
    fun apply(ctx: Context, items: List<PatientRxItem>) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val today = DateUtil.todayVn()
        items.forEach { item ->
            val all = (item.reminders + item.defaultTimes + listOf("08:00", "20:00", "07:00", "13:00", "06:00", "12:00", "18:00", "22:00")).distinct()
            all.forEach { t ->
                if (t in item.reminders && item.endDay >= today) {
                    val h = t.substring(0, 2).toInt(); val m = t.substring(3, 5).toInt()
                    var at = TimeUtil.startOfTodayVn() + (h * 60 + m) * 60_000L
                    if (at <= System.currentTimeMillis()) at += 86_400_000L
                    am.setInexactRepeating(AlarmManager.RTC_WAKEUP, at, AlarmManager.INTERVAL_DAY, pending(ctx, item.itemId, t, item))
                } else am.cancel(pending(ctx, item.itemId, t, null))
            }
        }
    }

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.reminder_channel), NotificationManager.IMPORTANCE_HIGH))
        }
    }

    class ReminderReceiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val code = intent.getIntExtra(EXTRA_CODE, 0)
            val endDay = intent.getLongExtra(EXTRA_END_DAY, Long.MAX_VALUE)
            if (DateUtil.todayVn() > endDay) {   // hết đợt thuốc: tự hủy báo thức lặp
                val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                am.cancel(PendingIntent.getBroadcast(ctx, code, Intent(ctx, ReminderReceiver::class.java).apply { action = "com.example.app_thongtinyte.REMIND" },
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE) ?: return)
                return
            }
            ensureChannel(ctx)
            val n = NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_pill)
                .setContentTitle(intent.getStringExtra(EXTRA_TITLE)).setContentText(intent.getStringExtra(EXTRA_TEXT))
                .setStyle(NotificationCompat.BigTextStyle().bigText(intent.getStringExtra(EXTRA_TEXT)))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()
            try { NotificationManagerCompat.from(ctx).notify(code, n) } catch (_: SecurityException) { /* chưa cấp quyền thông báo */ }
        }
    }
}
