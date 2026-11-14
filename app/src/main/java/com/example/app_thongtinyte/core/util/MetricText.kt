package com.example.app_thongtinyte.core.util

import com.example.app_thongtinyte.data.model.Metric

/** Các loại chỉ số thai kỳ có thể theo dõi: nhãn, đơn vị và cách lấy giá trị từ một lần đo. [second] chỉ dùng cho huyết áp (số dưới). */
enum class MetricKind(val label: String, val unit: String, val decimals: Int, val value: (Metric) -> Double?, val second: ((Metric) -> Double?)? = null) {
    FETAL_WEIGHT("Cân nặng thai", "g", 0, { it.weightG }),
    MOTHER_WEIGHT("Cân nặng mẹ", "kg", 1, { it.motherKg }),
    BLOOD_PRESSURE("Huyết áp", "mmHg", 0, { it.systolic?.toDouble() }, { it.diastolic?.toDouble() }),
    FETAL_HR("Tim thai", "lần/phút", 0, { it.fetalHeartRate?.toDouble() }),
    FUNDAL("Cao tử cung", "cm", 1, { it.fundalCm }),
    BELLY("Vòng bụng", "cm", 1, { it.bellyCm }),
    GLUCOSE("Đường huyết", "mmol/L", 1, { it.glucose });

    /** Có ít nhất một lần đo có giá trị này. */
    fun hasData(list: List<Metric>) = list.any { value(it) != null }

    /** "58,2" / "110/70" / "300". */
    fun format(m: Metric): String? {
        val v = value(m) ?: return null
        val s = second?.invoke(m)
        return if (s != null) "${v.toInt()}/${s.toInt()}" else number(v, decimals)
    }

    companion object {
        fun number(v: Double, decimals: Int) = if (decimals == 0) v.toInt().toString() else "%.${decimals}f".format(v).replace('.', ',')
    }
}

/** Dòng tóm tắt các chỉ số NGOÀI cân nặng thai và nhịp tim của một lần đo, ví dụ "Mẹ 58,2 kg · HA 110/70 · Cao tử cung 20 cm"; null nếu không có. */
fun Metric.extraLine(): String? = listOfNotNull(
    motherKg?.let { "Mẹ ${MetricKind.number(it, 1)} kg" },
    if (systolic != null && diastolic != null) "HA $systolic/$diastolic" else null,
    fundalCm?.let { "Cao tử cung ${MetricKind.number(it, 1)} cm" },
    bellyCm?.let { "Vòng bụng ${MetricKind.number(it, 1)} cm" },
    glucose?.let { "Đường huyết ${MetricKind.number(it, 1)} mmol/L" },
).takeIf { it.isNotEmpty() }?.joinToString(" · ")
