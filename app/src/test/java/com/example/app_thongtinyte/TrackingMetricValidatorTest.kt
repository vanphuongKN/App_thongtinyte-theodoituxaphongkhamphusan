package com.example.app_thongtinyte

import com.example.app_thongtinyte.data.repository.TrackingMetricValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kiểm thử kiểm tra trường bắt buộc và định dạng khi ghi nhận chỉ số theo dõi (SV01). */
class TrackingMetricValidatorTest {

    private fun validate(
        date: String = "26/12/2026",
        weeks: String = "28",
        days: String = "2",
        weight: String = "1200",
        hr: String = "145",
        motherKg: String = "",
        sys: String = "115",
        dia: String = "75",
        fundal: String = "",
        belly: String = "",
        glucose: String = "",
        source: String = "Siêu âm tại phòng khám",
    ) = TrackingMetricValidator.validate(
        dateText = date,
        weeksText = weeks,
        daysText = days,
        weightText = weight,
        hrText = hr,
        motherKgText = motherKg,
        sysText = sys,
        diaText = dia,
        fundalText = fundal,
        bellyText = belly,
        glucoseText = glucose,
        sourceText = source,
    )

    @Test
    fun validInput_passesAndParsesValues() {
        val r = validate(weight = "1250,5", motherKg = "58.4")
        assertTrue(r.isValid)
        val v = r.value!!
        assertEquals(28 * 7 + 2, v.ageDays)
        assertEquals(1250.5, v.weightG!!, 0.001)
        assertEquals(145, v.fetalHeartRate)
        assertEquals(58.4, v.extra.motherKg!!, 0.001)
        assertEquals(115, v.extra.systolic)
        assertEquals(75, v.extra.diastolic)
    }

    @Test
    fun missingRequiredFields_returnsErrors() {
        val noSource = validate(source = "   ")
        assertFalse(noSource.isValid)
        assertNotNull(noSource.sourceError)

        val noMetrics = validate(weight = "", hr = "", sys = "", dia = "")
        assertFalse(noMetrics.isValid)
        assertNotNull(noMetrics.weightError)

        val noAge = validate(weeks = "", days = "")
        assertFalse(noAge.isValid)
        assertNotNull(noAge.bannerError)
    }

    @Test
    fun invalidFormat_returnsErrorsInsteadOfIgnoring() {
        val badDate = validate(date = "2026-12-26")
        assertFalse(badDate.isValid)
        assertNotNull(badDate.bannerError)

        val badWeight = validate(weight = "12..5")
        assertFalse(badWeight.isValid)
        assertNotNull(badWeight.weightError)

        val badHr = validate(hr = "abc")
        assertFalse(badHr.isValid)
        assertNotNull(badHr.bannerError)

        val badDays = validate(days = "9")
        assertFalse(badDays.isValid)
        assertNotNull(badDays.bannerError)
    }

    @Test
    fun outOfRangeAndBloodPressureRules_returnsErrors() {
        val highHr = validate(hr = "500")
        assertFalse(highHr.isValid)
        assertNotNull(highHr.bannerError)

        val halfBp = validate(sys = "120", dia = "")
        assertFalse(halfBp.isValid)
        assertNotNull(halfBp.bpError)

        val invertedBp = validate(sys = "110", dia = "120")
        assertFalse(invertedBp.isValid)
        assertNotNull(invertedBp.bpError)
    }
}
