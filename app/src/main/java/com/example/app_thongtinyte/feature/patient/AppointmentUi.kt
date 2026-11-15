package com.example.app_thongtinyte.feature.patient

import android.content.Context
import androidx.core.content.ContextCompat
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.Appointment
import com.example.app_thongtinyte.databinding.ItemAppointmentBinding

/** Hiển thị lịch khám dùng chung cho BN03, BN08 và các bottom sheet. */
object AppointmentUi {

    fun isToday(a: Appointment): Boolean = TimeUtil.vnDay(a.startUtc) == TimeUtil.vnDay(System.currentTimeMillis())

    /** "Đã xác nhận · Chưa check-in" / "Đã check-in · Chờ gọi số" / "Đang khám" */
    fun statusText(a: Appointment): String = when (a.status) {
        LichKhamStatus.BOOKED -> "Đã xác nhận · Chưa check-in"
        LichKhamStatus.CHECKED_IN -> "Đã check-in · Chờ gọi số"
        LichKhamStatus.IN_PROGRESS -> "Đang khám"
        LichKhamStatus.COMPLETED -> "Đã hoàn tất"
        LichKhamStatus.CANCELLED -> "Đã hủy"
        LichKhamStatus.NO_SHOW -> "Không đến"
        null -> ""
    }

    /** Nhãn ngắn cho chip: Đã xác nhận / Đã check-in / Đang khám */
    fun statusShort(a: Appointment): String = when (a.status) {
        LichKhamStatus.BOOKED -> "Đã xác nhận"
        LichKhamStatus.CHECKED_IN -> "Đã check-in"
        LichKhamStatus.IN_PROGRESS -> "Đang khám"
        LichKhamStatus.COMPLETED -> "Đã khám"
        LichKhamStatus.CANCELLED -> "Đã hủy"
        LichKhamStatus.NO_SHOW -> "Không đến"
        null -> ""
    }

    /** "08/10/2026 · 09:00" */
    fun whenText(a: Appointment): String = TimeUtil.formatDate(a.startUtc) + " · " + TimeUtil.formatTime(a.startUtc)

    /** "BS. Lê Hoàng Lan · Phòng 02" */
    fun doctorText(ctx: Context, a: Appointment): String =
        listOfNotNull(ctx.getString(R.string.doctor_display_name, a.doctorName), a.room).joinToString(" · ")

    /** "HS025 · Khám thai định kỳ · 300.000 đ" */
    fun metaText(a: Appointment): String = listOf(a.profileName, a.serviceName, formatVnd(a.price)).joinToString(" · ")

    /** Mã hiển thị ngắn của lịch (dưới QR): lấy phần cuối của mã lịch. */
    fun shortCode(a: Appointment): String = "LK" + a.id.takeLast(5)

    fun bindRow(b: ItemAppointmentBinding, a: Appointment, highlight: Boolean) {
        val ctx = b.root.context
        b.aptTitle.text = if (highlight) ctx.getString(R.string.bn08_today_title, TimeUtil.formatTime(a.startUtc)) else whenText(a)
        b.aptDoctor.text = doctorText(ctx, a)
        b.aptMeta.text = metaText(a)
        b.aptStatus.text = statusText(a)
        val bg = if (highlight) R.color.teal_primary else R.color.surface
        b.root.setCardBackgroundColor(ContextCompat.getColor(ctx, bg))
        val main = ContextCompat.getColor(ctx, if (highlight) R.color.white else R.color.text_primary)
        val sub = ContextCompat.getColor(ctx, if (highlight) R.color.teal_tint else R.color.text_secondary)
        b.aptTitle.setTextColor(main)
        b.aptDoctor.setTextColor(sub)
        b.aptMeta.setTextColor(sub)
    }
}
