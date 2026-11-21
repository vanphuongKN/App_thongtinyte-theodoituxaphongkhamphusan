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
import com.example.app_thongtinyte.data.model.ThongBao
import com.example.app_thongtinyte.data.repository.Moc

private const val ACTION = "com.example.app_thongtinyte.REMIND_MOC"
private const val CHANNEL = "appointment_reminder"
private const val CHANNEL_NOTICE = "app_notice"

private fun ensureChannels(ctx: Context) {
    if (Build.VERSION.SDK_INT < 26) return
    val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.moc_channel), NotificationManager.IMPORTANCE_HIGH))
    nm.createNotificationChannel(NotificationChannel(CHANNEL_NOTICE, ctx.getString(R.string.notice_channel), NotificationManager.IMPORTANCE_DEFAULT))
}

private fun post(ctx: Context, code: Int, icon: Int, channel: String, title: String, text: String) {
    ensureChannels(ctx)
    val n = NotificationCompat.Builder(ctx, channel).setSmallIcon(icon).setContentTitle(title).setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH).build()
    try { NotificationManagerCompat.from(ctx).notify(code, n) } catch (_: SecurityException) { /* chưa cấp quyền thông báo */ }
}

/**
 * Nhắc lịch hẹn siêu âm / xét nghiệm / tiêm chủng: báo thức một lần lúc 08:00 (giờ VN) trước ngày hẹn 1 ngày và đúng ngày hẹn.
 * Gọi [apply] mỗi khi tải lại danh sách: đặt báo thức cho lịch còn "sắp tới" và đang bật nhắc, hủy báo thức của lịch đã xong/hủy/tắt nhắc.
 */
object AppointmentReminder {
    private const val EIGHT_AM_VN = 3_600_000L   // 08:00 VN = 01:00 UTC

    private fun code(id: String, offset: Int) = (id + "|" + offset).hashCode()

    private fun pending(ctx: Context, id: String, offset: Int, title: String?, text: String?): PendingIntent {
        val i = Intent(ctx, Receiver::class.java).apply {
            action = ACTION
            putExtra("code", code(id, offset))
            if (title != null) { putExtra("title", title); putExtra("text", text) }
        }
        return PendingIntent.getBroadcast(ctx, code(id, offset), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun apply(ctx: Context, items: List<Moc>, now: Long = System.currentTimeMillis()) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        items.forEach { m ->
            listOf(1, 0).forEach { offset ->
                val at = (m.day - offset) * 86_400_000L + EIGHT_AM_VN
                if (m.isOpen && m.reminderOn && at > now) {
                    val whenText = ctx.getString(if (offset == 1) R.string.moc_tomorrow else R.string.moc_today)
                    val title = ctx.getString(R.string.moc_notify_title, m.kind.label.lowercase())
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(ctx, m.id, offset, title, "$whenText · ${m.title}"))
                } else am.cancel(pending(ctx, m.id, offset, null, null))
            }
        }
    }

    class Receiver : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            post(ctx, intent.getIntExtra("code", 0), R.drawable.ic_cal, CHANNEL, intent.getStringExtra("title").orEmpty(), intent.getStringExtra("text").orEmpty())
        }
    }
}

/** Đẩy thông báo hệ thống cho các thông báo trong app chưa đọc (mỗi thông báo chỉ đẩy một lần, tối đa 3 cái mới nhất mỗi lần). */
object NoticePush {
    private const val PREFS = "notice_push"

    fun show(ctx: Context, unread: List<ThongBao>) {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val done = prefs.getStringSet("ids", emptySet()).orEmpty()
        val fresh = unread.filter { it.id !in done }.take(3)
        fresh.forEach { post(ctx, it.id.hashCode(), R.drawable.ic_info, CHANNEL_NOTICE, it.title, it.body) }
        if (fresh.isNotEmpty()) prefs.edit().putStringSet("ids", (done + unread.map { it.id }).toSet()).apply()
    }
}
