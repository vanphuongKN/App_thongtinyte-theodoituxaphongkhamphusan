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
        if (weightG != null && weightG <= 0) return MetricResult.NotAllowed("Cân nặng phải lớn hơn 0.")
        if (fetalHeartRate != null && fetalHeartRate <= 0) return MetricResult.NotAllowed("Nhịp tim phải lớn hơn 0.")
        if (ageDays < 0) return MetricResult.NotAllowed("Tuổi thai không hợp lệ.")
        if (source.isBlank()) return MetricResult.NotAllowed("Nhập nguồn kết quả (ví dụ: siêu âm tại phòng khám).")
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
