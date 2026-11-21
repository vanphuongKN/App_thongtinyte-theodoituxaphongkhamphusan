package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import com.example.app_thongtinyte.R

/** Một cột nhóm của biểu đồ: [label] dưới trục, [a] (thu) và [b] (hoàn) là hai cột cạnh nhau. */
data class WeekBar(val label: String, val a: Long, val b: Long)

/**
 * Biểu đồ cột nhóm theo tuần (vẽ bằng Canvas, không cần thư viện): mỗi tuần hai cột (thu: xanh ngọc, hoàn: hồng).
 * Bấm vào một tuần để chọn (tuần được chọn có nền nhạt) và gọi [onSelect] để xem chi tiết.
 */
class WeeklyBarChartView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var bars: List<WeekBar> = emptyList(); set(v) { field = v; invalidate() }
    var selected: Int = -1; set(v) { field = v; invalidate() }
    var onSelect: ((Int) -> Unit)? = null

    private val d = resources.displayMetrics.density
    private val teal = ContextCompat.getColor(context, R.color.teal_primary)
    private val pink = ContextCompat.getColor(context, R.color.pink)
    private val grid = ContextCompat.getColor(context, R.color.stroke_soft)
    private val muted = ContextCompat.getColor(context, R.color.text_secondary)
    private val ink = ContextCompat.getColor(context, R.color.text_primary)
    private val tint = ContextCompat.getColor(context, R.color.teal_tint)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = grid; strokeWidth = 1 * d }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val r = RectF()

    init { isClickable = true; minimumHeight = (190 * d).toInt() }

    /** 1.300.000 → "1,3tr"; 300.000 → "300k"; 0 → "". */
    private fun short(v: Long): String = when {
        v <= 0 -> ""
        v >= 1_000_000 -> ("%.1f".format(v / 1_000_000.0)).replace('.', ',').removeSuffix(",0") + "tr"
        else -> "${v / 1000}k"
    }

    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, MeasureSpec.makeMeasureSpec((200 * d).toInt(), MeasureSpec.EXACTLY))
    }

    override fun onDraw(c: Canvas) {
        if (bars.isEmpty()) return
        val left = 8 * d; val right = width - 8 * d; val top = 22 * d; val bottom = height - 26 * d
        val max = (bars.maxOf { maxOf(it.a, it.b) }.coerceAtLeast(1L)).toFloat()
        // 3 đường lưới ngang
        for (i in 0..2) { val y = bottom - (bottom - top) * i / 2f; c.drawLine(left, y, right, y, line) }
        val slot = (right - left) / bars.size
        val barW = (slot * 0.28f).coerceAtMost(16 * d)
        bars.forEachIndexed { i, b ->
            val cx = left + slot * (i + 0.5f)
            if (i == selected) { fill.color = tint; r.set(cx - slot / 2 + 2 * d, top - 14 * d, cx + slot / 2 - 2 * d, bottom + 22 * d); c.drawRoundRect(r, 10 * d, 10 * d, fill) }
            fun bar(v: Long, x: Float, color: Int) {
                if (v <= 0) return
                val h = (bottom - top) * v / max
                fill.color = color; r.set(x, bottom - h, x + barW, bottom)
                c.drawRoundRect(r, 4 * d, 4 * d, fill)
            }
            bar(b.a, cx - barW - 1.5f * d, teal); bar(b.b, cx + 1.5f * d, pink)
            // giá trị thu ngay trên cột
            text.textSize = 9 * d; text.color = if (i == selected) ink else muted
            if (b.a > 0) c.drawText(short(b.a), cx - barW / 2 - 1.5f * d, bottom - (bottom - top) * b.a / max - 4 * d, text)
            text.textSize = 10 * d; text.color = if (i == selected) ink else muted
            c.drawText(b.label, cx, height - 8 * d, text)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (bars.isEmpty()) return false
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); return true }
            MotionEvent.ACTION_UP -> {
                val slot = (width - 16 * d) / bars.size
                val i = ((e.x - 8 * d) / slot).toInt().coerceIn(0, bars.size - 1)
                selected = i; performClick(); onSelect?.invoke(i)
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return super.onTouchEvent(e)
    }

    override fun performClick(): Boolean { super.performClick(); return true }
}
