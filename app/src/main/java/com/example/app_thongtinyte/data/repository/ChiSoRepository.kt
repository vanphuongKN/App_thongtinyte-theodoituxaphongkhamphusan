package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.CaseFile
import com.example.app_thongtinyte.data.model.Metric
import java.math.BigDecimal
import java.sql.Timestamp

/** Các chỉ số mở rộng của một lần đo (đều không bắt buộc): cân nặng mẹ, huyết áp, cao tử cung, vòng bụng, đường huyết. */
data class MetricExtra(
    val motherKg: Double? = null, val systolic: Int? = null, val diastolic: Int? = null,
    val fundalCm: Double? = null, val bellyCm: Double? = null, val glucose: Double? = null,
) {
    val any get() = motherKg != null || systolic != null || fundalCm != null || bellyCm != null || glucose != null
    /** Trả thông báo lỗi nếu giá trị ngoài khoảng hợp lý (khớp ràng buộc CK_ChiSo_GiaTriMoRong). */
    fun validate(): String? = when {
        (systolic == null) != (diastolic == null) -> "Huyết áp cần nhập đủ cả số trên (tâm thu) và số dưới (tâm trương)."
        motherKg != null && motherKg !in 25.0..250.0 -> "Cân nặng mẹ phải từ 25 đến 250 kg."
        systolic != null && systolic !in 60..260 -> "Huyết áp tâm thu phải từ 60 đến 260 mmHg."
        diastolic != null && diastolic !in 30..160 -> "Huyết áp tâm trương phải từ 30 đến 160 mmHg."
        systolic != null && diastolic != null && diastolic >= systolic -> "Số dưới (tâm trương) phải nhỏ hơn số trên (tâm thu)."
        fundalCm != null && fundalCm !in 5.0..60.0 -> "Cao tử cung phải từ 5 đến 60 cm."
        bellyCm != null && bellyCm !in 40.0..200.0 -> "Vòng bụng phải từ 40 đến 200 cm."
        glucose != null && glucose !in 1.0..40.0 -> "Đường huyết phải từ 1 đến 40 mmol/L."
        else -> null
    }
}

/** Kết quả kiểm tra trường bắt buộc và định dạng khi ghi nhận chỉ số theo dõi. */
data class ValidatedMetricInput(
    val ageDays: Int,
    val weightG: Double?,
    val fetalHeartRate: Int?,
    val source: String,
    val extra: MetricExtra,
)

data class MetricValidationResult(
    val value: ValidatedMetricInput? = null,
    val sourceError: String? = null,
    val weightError: String? = null,
    val bpError: String? = null,
    val bannerError: String? = null,
) {
    val isValid: Boolean get() = value != null
}

/** Kiểm tra bắt buộc + định dạng số + khoảng hợp lý cho form ghi nhận theo dõi (không chạm vào kết luận y tế). */
object TrackingMetricValidator {
    private val DATE_REGEX = Regex("^\\d{2}/\\d{2}/\\d{4}$")

    fun validate(
        dateText: String,
        weeksText: String,
        daysText: String,
        weightText: String,
        hrText: String,
        motherKgText: String,
        sysText: String,
        diaText: String,
        fundalText: String,
        bellyText: String,
        glucoseText: String,
        sourceText: String,
    ): MetricValidationResult {
        val date = dateText.trim()
        if (date.isEmpty() || !DATE_REGEX.matches(date)) {
            return MetricValidationResult(bannerError = "Ngày đo bắt buộc và phải đúng định dạng dd/MM/yyyy.")
        }

        val wRaw = weeksText.trim()
        val dRaw = daysText.trim()
        if (wRaw.isEmpty() && dRaw.isEmpty()) {
            return MetricValidationResult(bannerError = "Nhập tuổi thai (tuần hoặc ngày).")
        }
        val weeks = if (wRaw.isEmpty()) 0 else wRaw.toIntOrNull()
            ?: return MetricValidationResult(bannerError = "Tuổi thai (tuần) phải là số nguyên.")
        val days = if (dRaw.isEmpty()) 0 else dRaw.toIntOrNull()
            ?: return MetricValidationResult(bannerError = "Tuổi thai (ngày) phải là số nguyên.")
        if (weeks !in 0..45) return MetricValidationResult(bannerError = "Tuổi thai (tuần) phải từ 0 đến 45.")
        if (days !in 0..6) return MetricValidationResult(bannerError = "Số ngày lẻ của tuổi thai phải từ 0 đến 6.")
        val ageDays = weeks * 7 + days

        fun parseDec(raw: String, label: String): Pair<Double?, String?> {
            val s = raw.trim().replace(',', '.')
            if (s.isEmpty()) return null to null
            val v = s.toDoubleOrNull() ?: return null to "$label sai định dạng số."
            return v to null
        }

        fun parseIntField(raw: String, label: String): Pair<Int?, String?> {
            val s = raw.trim()
            if (s.isEmpty()) return null to null
            val v = s.toIntOrNull() ?: return null to "$label phải là số nguyên."
            return v to null
        }

        val (weight, wErr) = parseDec(weightText, "Cân nặng thai")
        if (wErr != null) return MetricValidationResult(weightError = wErr)
        if (weight != null && (weight <= 0.0 || weight > 7000.0)) {
            return MetricValidationResult(weightError = "Cân nặng thai phải lớn hơn 0 và không quá 7000 g.")
        }

        val (hr, hrErr) = parseIntField(hrText, "Nhịp tim thai")
        if (hrErr != null) return MetricValidationResult(bannerError = hrErr)
        if (hr != null && hr !in 60..240) {
            return MetricValidationResult(bannerError = "Nhịp tim thai phải từ 60 đến 240 lần/phút.")
        }

        val (motherKg, mErr) = parseDec(motherKgText, "Cân nặng mẹ")
        if (mErr != null) return MetricValidationResult(bannerError = mErr)

        val (sys, sysErr) = parseIntField(sysText, "Huyết áp tâm thu")
        if (sysErr != null) return MetricValidationResult(bpError = sysErr)

        val (dia, diaErr) = parseIntField(diaText, "Huyết áp tâm trương")
        if (diaErr != null) return MetricValidationResult(bpError = diaErr)

        val (fundal, fErr) = parseDec(fundalText, "Cao tử cung")
        if (fErr != null) return MetricValidationResult(bannerError = fErr)

        val (belly, bErr) = parseDec(bellyText, "Vòng bụng")
        if (bErr != null) return MetricValidationResult(bannerError = bErr)

        val (glucose, gErr) = parseDec(glucoseText, "Đường huyết")
        if (gErr != null) return MetricValidationResult(bannerError = gErr)

        val source = sourceText.trim()
        val sourceErr = when {
            source.isEmpty() -> "Nhập nguồn kết quả (ví dụ: siêu âm tại phòng khám)."
            source.length > 500 -> "Nguồn kết quả không vượt quá 500 ký tự."
            else -> null
        }

        val extra = MetricExtra(motherKg, sys, dia, fundal, belly, glucose)
        val extraErr = extra.validate()
        val noValueErr = if (weight == null && hr == null && !extra.any) "Nhập ít nhất một chỉ số theo dõi." else null

        if (sourceErr != null || noValueErr != null || extraErr != null) {
            return MetricValidationResult(
                sourceError = sourceErr,
                weightError = noValueErr,
                bpError = if (extraErr?.contains("Huyết áp", ignoreCase = true) == true || extraErr?.contains("tâm trương", ignoreCase = true) == true) extraErr else null,
                bannerError = if (extraErr != null && !extraErr.contains("Huyết áp", ignoreCase = true) && !extraErr.contains("tâm trương", ignoreCase = true)) extraErr else null,
            )
        }

        return MetricValidationResult(value = ValidatedMetricInput(ageDays, weight, hr, source, extra))
    }
}

sealed interface MetricResult {
    data class Saved(val metric: Metric) : MetricResult
    data class NotAllowed(val message: String) : MetricResult
}

sealed interface FileResult {
    data class Saved(val file: CaseFile) : FileResult
    data class NotAllowed(val message: String) : FileResult
}

/**
 * Chủ sở hữu ChiSoThaiKy (số đo thai kỳ, dùng vẽ biểu đồ ở BN11) và TepDinhKem của ca khám.
 * Số đo và tệp gắn vào BỆNH ÁN của ca (FK), nên phải có bệnh án (nháp hoặc đã xác nhận) trước.
 * Tệp lưu trong DB (VARBINARY) tối đa 2 MB; chỉ hiện cho bệnh nhân khi bác sĩ tích "cho phép bệnh nhân xem".
 */
class ChiSoRepository(private val nhatKy: NhatKyRepository = NhatKyRepository()) {

    companion object { const val MAX_FILE_BYTES = 2 * 1024 * 1024 }

    /** Đọc một dòng ChiSoThaiKy (các cột theo [metricSelect]) thành [Metric]. */
    private fun java.sql.ResultSet.toMetric(verified: Boolean): Metric {
        fun int(i: Int) = getInt(i).let { v -> if (wasNull()) null else v }
        fun dbl(i: Int) = getBigDecimal(i)?.toDouble()
        return Metric(getString(1), getUtcMillis("ThoiDiemDo") ?: 0L, getInt(3), dbl(4), int(5), getString(6), verified,
            motherKg = dbl(8), systolic = int(9), diastolic = int(10), fundalCm = dbl(11), bellyCm = dbl(12), glucose = dbl(13))
    }

    private val metricSelect = """
        SELECT c.MaChiSo, c.ThoiDiemDo, c.TuoiThaiTheoNgay, c.CanNangThaiUocTinhGram, c.NhipTimThai, c.NguonKetQua, c.MaBacSiKiemChung,
               c.CanNangMeKg, c.HuyetApTamThu, c.HuyetApTamTruong, c.CaoTuCungCm, c.VongBungCm, c.DuongHuyetMmol
        FROM dbo.ChiSoThaiKy c
    """

    /** Các lần đo của hồ sơ (chưa vô hiệu), cũ → mới. Bác sĩ chỉ đọc được hồ sơ của ca mình phụ trách. */
    suspend fun forAppointment(doctorId: String, appointmentId: String): List<Metric> = DbHelper.query(
        metricSelect + """ JOIN dbo.LichKham l ON l.MaHoSoThaiKy = c.MaHoSoThaiKy
                           WHERE l.MaLichKham = ? AND l.MaBacSi = ? AND c.DaVoHieu = 0 ORDER BY c.ThoiDiemDo""", appointmentId, doctorId
    ) { it.toMetric(verified = it.getString(7) != null) }

    /**
     * Ghi một lần đo. Phải có cân nặng hoặc nhịp tim; nguồn kết quả bắt buộc. Bác sĩ ghi = đã kiểm chứng.
     * Ca phải đang khám và đã có bệnh án.
     */
    suspend fun addMetric(
        doctorId: String, appointmentId: String, measuredUtc: Long, ageDays: Int, weightG: Double?, fetalHeartRate: Int?, source: String,
        extra: MetricExtra = MetricExtra(),
    ): MetricResult {
        if (weightG == null && fetalHeartRate == null && !extra.any) return MetricResult.NotAllowed("Nhập ít nhất một chỉ số (cân nặng thai, nhịp tim thai, cân nặng mẹ, huyết áp, cao tử cung, vòng bụng hoặc đường huyết).")
        extra.validate()?.let { return MetricResult.NotAllowed(it) }
        if (weightG != null && (weightG <= 0 || weightG > 7000)) return MetricResult.NotAllowed("Cân nặng thai phải từ 1 đến 7000 g.")
        if (fetalHeartRate != null && fetalHeartRate !in 60..240) return MetricResult.NotAllowed("Nhịp tim thai phải từ 60 đến 240 lần/phút.")
        if (ageDays !in 0..321) return MetricResult.NotAllowed("Tuổi thai không hợp lệ (tối đa 45 tuần 6 ngày).")
        if (source.isBlank()) return MetricResult.NotAllowed("Nhập nguồn kết quả (ví dụ: siêu âm tại phòng khám).")
        if (source.trim().length > 500) return MetricResult.NotAllowed("Nguồn kết quả không vượt quá 500 ký tự.")
        return DbHelper.transaction { tx ->
            val ctx = tx.query(
                """SELECT l.TrangThai, l.MaHoSoThaiKy, (SELECT TOP 1 b.MaBenhAn FROM dbo.BenhAn b WHERE b.MaLichKham = l.MaLichKham AND b.TrangThai <> 'VOID' ORDER BY b.SoPhienBan DESC)
                   FROM dbo.LichKham l WHERE l.MaLichKham = ? AND l.MaBacSi = ?""", appointmentId, doctorId
            ) { arrayOf(it.getString(1), it.getString(2), it.getString(3)) }.firstOrNull()
                ?: return@transaction MetricResult.NotAllowed("Không tìm thấy ca khám của bác sĩ.")
            if (ctx[0] != "IN_PROGRESS") return@transaction MetricResult.NotAllowed("Chỉ ghi số đo khi ca đang khám.")
            val benhAn = ctx[2] ?: return@transaction MetricResult.NotAllowed("Hãy lưu kết quả khám (nháp) trước khi ghi số đo.")
            val id = Ids.next("CS")
            tx.execute(
                """INSERT dbo.ChiSoThaiKy (MaChiSo, MaBenhAn, MaHoSoThaiKy, TuoiThaiTheoNgay, CanNangThaiUocTinhGram, NhipTimThai, ThoiDiemDo,
                                           NguonKetQua, MaBacSiKiemChung, ThoiDiemKiemChung,
                                           CanNangMeKg, HuyetApTamThu, HuyetApTamTruong, CaoTuCungCm, VongBungCm, DuongHuyetMmol)
                   VALUES (?,?,?,?,?,?,?,?,?,SYSUTCDATETIME(),?,?,?,?,?,?)""",
                id, benhAn, ctx[1], ageDays, weightG?.let { BigDecimal.valueOf(it) }, fetalHeartRate, Timestamp(measuredUtc), source.trim(), doctorId,
                extra.motherKg?.let { BigDecimal.valueOf(it) }, extra.systolic, extra.diastolic, extra.fundalCm?.let { BigDecimal.valueOf(it) },
                extra.bellyCm?.let { BigDecimal.valueOf(it) }, extra.glucose?.let { BigDecimal.valueOf(it) }
            )
            nhatKy.logIn(tx, doctorId, "ChiSoThaiKy", id, "ADD_METRIC")
            MetricResult.Saved(Metric(id, measuredUtc, ageDays, weightG, fetalHeartRate, source.trim(), true, extra.motherKg, extra.systolic, extra.diastolic, extra.fundalCm, extra.bellyCm, extra.glucose))
        }
    }

    // ------------------------------------------------------------------ tệp

    suspend fun files(doctorId: String, appointmentId: String): List<CaseFile> = DbHelper.query(
        """SELECT t.MaTep, t.TenTep, t.KieuNoiDungTep, t.DungLuongByte, t.ChoPhepBenhNhanXem, t.ThoiDiemTaiLen
           FROM dbo.TepDinhKem t JOIN dbo.BenhAn b ON b.MaBenhAn = t.MaBenhAn
           WHERE b.MaLichKham = ? AND b.MaBacSi = ? ORDER BY t.ThoiDiemTaiLen""", appointmentId, doctorId
    ) { CaseFile(it.getString(1), it.getString(2), it.getString(3), it.getLong(4), it.getBoolean(5), it.getUtcMillis("ThoiDiemTaiLen") ?: 0L) }

    /** Đính kèm tệp (≤ 2 MB) vào bệnh án hiện hành của ca. [patientCanView] = công bố cho bệnh nhân xem. */
    suspend fun attach(
        doctorId: String, appointmentId: String, name: String, mime: String, bytes: ByteArray, patientCanView: Boolean,
    ): FileResult {
        if (bytes.isEmpty()) return FileResult.NotAllowed("Tệp rỗng.")
        if (bytes.size > MAX_FILE_BYTES) return FileResult.NotAllowed("Tệp quá lớn (tối đa 2 MB).")
        if (name.isBlank()) return FileResult.NotAllowed("Thiếu tên tệp.")
        return DbHelper.transaction { tx ->
            val ctx = tx.query(
                """SELECT l.TrangThai, (SELECT TOP 1 b.MaBenhAn FROM dbo.BenhAn b WHERE b.MaLichKham = l.MaLichKham AND b.TrangThai <> 'VOID' ORDER BY b.SoPhienBan DESC)
                   FROM dbo.LichKham l WHERE l.MaLichKham = ? AND l.MaBacSi = ?""", appointmentId, doctorId
            ) { it.getString(1) to it.getString(2) }.firstOrNull() ?: return@transaction FileResult.NotAllowed("Không tìm thấy ca khám của bác sĩ.")
            if (ctx.first != "IN_PROGRESS") return@transaction FileResult.NotAllowed("Chỉ thêm tệp khi ca đang khám.")
            val benhAn = ctx.second ?: return@transaction FileResult.NotAllowed("Hãy lưu kết quả khám (nháp) trước khi thêm tệp.")
            val id = Ids.next("TP")
            tx.execute(
                """INSERT dbo.TepDinhKem (MaTep, MaBenhAn, TenTep, KhoaLuuTru, KieuNoiDungTep, DungLuongByte, NoiDung,
                                          ChoPhepBenhNhanXem, MaNguoiCongBo, ThoiDiemCongBo, MaNguoiTaiLen)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?)""",
                id, benhAn, name.trim().take(255), "db/$id", mime.ifBlank { "application/octet-stream" }, bytes.size.toLong(), bytes,
                patientCanView, if (patientCanView) doctorId else null, if (patientCanView) Timestamp(System.currentTimeMillis()) else null, doctorId
            )
            nhatKy.logIn(tx, doctorId, "TepDinhKem", id, "ATTACH", newData = mapOf("ten" to name.trim(), "dung_luong" to bytes.size, "benh_nhan_xem" to patientCanView))
            FileResult.Saved(CaseFile(id, name.trim(), mime, bytes.size.toLong(), patientCanView, System.currentTimeMillis()))
        }
    }

    /** Đổi quyền xem của bệnh nhân đối với một tệp. */
    suspend fun setPatientVisibility(doctorId: String, fileId: String, visible: Boolean): ChangeResult = DbHelper.transaction { tx ->
        val owner = tx.query(
            "SELECT 1 FROM dbo.TepDinhKem t JOIN dbo.BenhAn b ON b.MaBenhAn = t.MaBenhAn WHERE t.MaTep = ? AND b.MaBacSi = ?", fileId, doctorId
        ) { it.getInt(1) }
        if (owner.isEmpty()) return@transaction ChangeResult.NotAllowed("Không tìm thấy tệp.")
        tx.execute(
            "UPDATE dbo.TepDinhKem SET ChoPhepBenhNhanXem = ?, MaNguoiCongBo = ?, ThoiDiemCongBo = ? WHERE MaTep = ?",
            visible, if (visible) doctorId else null, if (visible) Timestamp(System.currentTimeMillis()) else null, fileId
        )
        nhatKy.logIn(tx, doctorId, "TepDinhKem", fileId, if (visible) "PUBLISH" else "UNPUBLISH")
        ChangeResult.Success
    }
}
