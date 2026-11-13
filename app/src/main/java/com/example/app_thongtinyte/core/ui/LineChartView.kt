package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.example.app_thongtinyte.R

/** Một điểm của biểu đồ đường: [label] dưới trục (ví dụ "T20"), [y] giá trị chính, [y2] giá trị phụ (huyết áp số dưới). */
data class LinePoint(val label: String, val y: Double, val y2: Double? = null)

/**
 * Biểu đồ đường theo các lần đo (vẽ bằng Canvas): đường chính màu hồng đậm, đường phụ (nếu có) màu hồng nhạt,
 * 3 đường lưới ngang, nhãn thời điểm dưới trục, ghi giá trị ở từng điểm khi có ít điểm. Dùng cho màn Theo dõi thai kỳ.
 */
class LineChartView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var points: List<LinePoint> = emptyList(); set(v) { field = v; invalidate() }
    var decimals: Int = 0; set(v) { field = v; invalidate() }

    private val d = resources.displayMetrics.density
    private val main = ContextCompat.getColor(context, R.color.teal_primary)
    private val soft = ContextCompat.getColor(context, R.color.pink)
    private val grid = ContextCompat.getColor(context, R.color.stroke_soft)
    private val muted = ContextCompat.getColor(context, R.color.text_secondary)
    private val ink = ContextCompat.getColor(context, R.color.text_primary)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = grid; strokeWidth = 1 * d }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec((190 * d).toInt(), MeasureSpec.EXACTLY))

    private fun fmt(v: Double) = if (decimals == 0) v.toInt().toString() else "%.${decimals}f".format(v).replace('.', ',')

    override fun onDraw(c: Canvas) {
        if (points.isEmpty()) return
        val left = 24 * d; val right = width - 24 * d; val top = 26 * d; val bottom = height - 28 * d
        val all = points.flatMap { listOfNotNull(it.y, it.y2) }
        var lo = all.min(); var hi = all.max()
        if (hi - lo < 1e-9) { lo -= 1; hi += 1 }
        val pad = (hi - lo) * 0.15; lo -= pad; hi += pad
        for (i in 0..2) { val y = bottom - (bottom - top) * i / 2f; c.drawLine(left, y, right, y, gridPaint) }
        fun x(i: Int) = if (points.size == 1) (left + right) / 2 else left + (right - left) * i / (points.size - 1)
        fun y(v: Double) = (bottom - (bottom - top) * ((v - lo) / (hi - lo))).toFloat()

        fun series(color: Int, get: (LinePoint) -> Double?, labels: Boolean) {
            val idx = points.indices.filter { get(points[it]) != null }
            if (idx.isEmpty()) return
            val path = Path()
            idx.forEachIndexed { k, i -> val px = x(i); val py = y(get(points[i])!!); if (k == 0) path.moveTo(px, py) else path.lineTo(px, py) }
            line.color = color; c.drawPath(path, line)
            idx.forEach { i ->
                val px = x(i); val py = y(get(points[i])!!)
                dot.color = Color_WHITE; dot.style = Paint.Style.FILL; c.drawCircle(px, py, 5 * d, dot)
                dot.color = color; dot.style = Paint.Style.STROKE; dot.strokeWidth = 2 * d; c.drawCircle(px, py, 5 * d, dot)
                if (labels && (points.size <= 6 || i == points.lastIndex)) {
                    text.color = ink; text.textSize = 10 * d; c.drawText(fmt(get(points[i])!!), px, py - 9 * d, text)
                }
            }
        }
        series(soft, { it.y2 }, labels = true)
        series(main, { it.y }, labels = true)
        text.color = muted; text.textSize = 10 * d
        points.forEachIndexed { i, p -> if (points.size <= 8 || i % 2 == 0 || i == points.lastIndex) c.drawText(p.label, x(i), height - 8 * d, text) }
    }

    private companion object { const val Color_WHITE = 0xFFFFFFFF.toInt() }
}
