package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.Slot
import com.example.app_thongtinyte.databinding.ViewSlotPickerBinding
import com.google.android.material.chip.Chip

/**
 * Chọn ngày rồi chọn khung giờ. Khung đã kín/khóa vẫn hiện nhưng bị làm mờ, không bấm được.
 * Dùng cho BN07 (đặt lịch) và BN08 (dời lịch).
 */
class SlotPickerView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    private val b: ViewSlotPickerBinding
    private var slots: List<Slot> = emptyList()
    private var dayKey: Long? = null

    var selectedSlot: Slot? = null
        private set
    var onSelectionChanged: ((Slot?) -> Unit)? = null

    init {
        orientation = VERTICAL
        b = ViewSlotPickerBinding.inflate(LayoutInflater.from(context), this)
    }

    /** Hiển thị [slots]; giữ lại lựa chọn ([preselectId] hoặc lựa chọn hiện tại) nếu khung đó vẫn còn trống. */
    fun setSlots(newSlots: List<Slot>, preselectId: String? = null) {
        val keep = (preselectId ?: selectedSlot?.id)?.takeIf { id -> newSlots.any { it.id == id && it.available } }
        slots = newSlots
        selectedSlot = null
        val days = newSlots.map { TimeUtil.vnDay(it.startUtc) }.distinct()
        b.slotEmpty.visibility = if (days.isEmpty()) View.VISIBLE else View.GONE
        b.slotDaysScroll.visibility = if (days.isEmpty()) View.GONE else View.VISIBLE
        b.slotDays.removeAllViews()
        b.slotTimes.removeAllViews()
        if (days.isEmpty()) { dayKey = null; onSelectionChanged?.invoke(null); return }

        // chọn lại ngày đang xem nếu còn, nếu không chọn ngày đầu tiên có khung trống
        val firstFree = newSlots.firstOrNull { it.available }?.let { TimeUtil.vnDay(it.startUtc) }
        val keepDay = keep?.let { id -> newSlots.first { it.id == id }.let { TimeUtil.vnDay(it.startUtc) } }
        val day = keepDay ?: dayKey?.takeIf { it in days } ?: firstFree ?: days.first()
        days.forEach { d ->
            val sample = newSlots.first { TimeUtil.vnDay(it.startUtc) == d }.startUtc
            val chip = newChip("${TimeUtil.weekdayShort(sample)} · ${TimeUtil.formatDayMonth(sample)}")
            chip.isChecked = d == day
            chip.setOnClickListener { showDay(d, null) }
            b.slotDays.addView(chip)
        }
        showDay(day, keep)
    }

    private fun showDay(day: Long, keepId: String?) {
        dayKey = day
        selectedSlot = null
        b.slotTimes.removeAllViews()
        slots.filter { TimeUtil.vnDay(it.startUtc) == day }.forEach { slot ->
            val label = if (slot.available) TimeUtil.formatRange(slot.startUtc, slot.endUtc)
            else TimeUtil.formatRange(slot.startUtc, slot.endUtc) + " · " + context.getString(R.string.slot_full)
            val chip = newChip(label)
            chip.isEnabled = slot.available
            chip.isChecked = slot.available && slot.id == keepId
            if (chip.isChecked) selectedSlot = slot
            chip.setOnClickListener {
                selectedSlot = if (chip.isChecked) slot else null
                onSelectionChanged?.invoke(selectedSlot)
            }
            b.slotTimes.addView(chip)
        }
        onSelectionChanged?.invoke(selectedSlot)
    }

    private fun newChip(text: String): Chip =
        (LayoutInflater.from(context).inflate(R.layout.chip_filter, this, false) as Chip).apply { this.text = text }
}
