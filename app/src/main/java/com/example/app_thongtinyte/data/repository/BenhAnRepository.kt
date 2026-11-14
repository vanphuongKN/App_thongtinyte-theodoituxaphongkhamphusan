package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getEpochDay
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.BenhAn
import java.sql.ResultSet

/** Kết quả thao tác trên bệnh án. */
sealed interface RecordResult {
    data class Saved(val record: BenhAn) : RecordResult
    data class NotAllowed(val message: String) : RecordResult
}

/**
 * Chủ sở hữu BenhAn (kết quả khám). QUY TẮC: bản đã xác nhận (SIGNED) KHÔNG được sửa tại chỗ;
 * muốn sửa phải tạo phiên bản mới kèm lý do (bắt buộc). Chỉ bác sĩ phụ trách ca mới đọc/ghi.
 */
class BenhAnRepository(private val nhatKy: NhatKyRepository = NhatKyRepository()) {

    private val select = """
        SELECT MaBenhAn, MaLichKham, SoPhienBan, MaBenhAnTruoc, LyDoDieuChinh, TrieuChung, KetQuaKham, KetLuan, LoiKhuyen,
               NgayHenTaiKham, TrangThai, ThoiDiemKy
        FROM dbo.BenhAn
    """

    private fun ResultSet.toRecord() = BenhAn(
        id = getString("MaBenhAn"), appointmentId = getString("MaLichKham"), version = getInt("SoPhienBan"),
        previousId = getString("MaBenhAnTruoc"), adjustReason = getString("LyDoDieuChinh"),
        symptoms = getString("TrieuChung"), findings = getString("KetQuaKham"), conclusion = getString("KetLuan"),
        advice = getString("LoiKhuyen"), followUpDay = getEpochDay("NgayHenTaiKham"),
        status = getString("TrangThai"), signedUtc = getUtcMillis("ThoiDiemKy"),
    )

    /** Phiên bản hiện hành của ca (bản mới nhất chưa bị VOID); null nếu chưa có. */
    suspend fun current(doctorId: String, appointmentId: String): BenhAn? = DbHelper.queryOne(
        select + """ WHERE MaLichKham = ? AND MaBacSi = ? AND TrangThai <> 'VOID' ORDER BY SoPhienBan DESC""",
        appointmentId, doctorId
    ) { it.toRecord() }

    suspend fun versions(doctorId: String, appointmentId: String): List<BenhAn> = DbHelper.query(
        select + " WHERE MaLichKham = ? AND MaBacSi = ? ORDER BY SoPhienBan", appointmentId, doctorId
    ) { it.toRecord() }

    /**
     * Lưu nháp: tạo bản đầu tiên hoặc cập nhật bản nháp hiện hành. Ca phải do chính bác sĩ phụ trách và đang khám.
     * Kết luận chưa bắt buộc ở bước nháp (chỉ bắt buộc khi xác nhận).
     */
    suspend fun saveDraft(
        doctorId: String, appointmentId: String,
        symptoms: String?, findings: String?, conclusion: String?, advice: String?, followUpDay: Long?,
    ): RecordResult = DbHelper.transaction { tx ->
        val appt = tx.query(
            "SELECT TrangThai, MaHoSoThaiKy FROM dbo.LichKham WITH (UPDLOCK) WHERE MaLichKham = ? AND MaBacSi = ?",
            appointmentId, doctorId
        ) { it.getString(1) to it.getString(2) }.firstOrNull()
            ?: return@transaction RecordResult.NotAllowed("Không tìm thấy ca khám của bác sĩ.")
        if (appt.first != "IN_PROGRESS") return@transaction RecordResult.NotAllowed("Chỉ ghi kết quả khi ca đang khám.")

        val draft = tx.query(select + " WHERE MaLichKham = ? AND TrangThai = 'DRAFT'", appointmentId) { it.toRecord() }.firstOrNull()
        val follow = followUpDay?.let(::sqlDate)
        val id: String
        if (draft != null) {
            id = draft.id
            tx.execute(
                "UPDATE dbo.BenhAn SET TrieuChung = ?, KetQuaKham = ?, KetLuan = ?, LoiKhuyen = ?, NgayHenTaiKham = ? WHERE MaBenhAn = ?",
                clean(symptoms), clean(findings), clean(conclusion), clean(advice), follow, id
            )
        } else {
            val already = tx.query("SELECT COUNT(*) FROM dbo.BenhAn WHERE MaLichKham = ?", appointmentId) { it.getInt(1) }.first()
            if (already > 0) return@transaction RecordResult.NotAllowed("Kết quả đã xác nhận. Hãy dùng \"Điều chỉnh\" kèm lý do.")
            id = Ids.next("BA")
            tx.execute(
                """INSERT dbo.BenhAn (MaBenhAn, MaLichKham, MaHoSoThaiKy, MaBacSi, SoPhienBan, TrieuChung, KetQuaKham, KetLuan, LoiKhuyen, NgayHenTaiKham, TrangThai)
                   VALUES (?,?,?,?,1,?,?,?,?,?,'DRAFT')""",
                id, appointmentId, appt.second, doctorId, clean(symptoms), clean(findings), clean(conclusion), clean(advice), follow
            )
            nhatKy.logIn(tx, doctorId, "BenhAn", id, "CREATE_DRAFT")
        }
        RecordResult.Saved(tx.query(select + " WHERE MaBenhAn = ?", id) { it.toRecord() }.first())
    }

    /**
     * Xác nhận (ký) bản nháp. Bắt buộc có kết luận. Nếu đây là bản điều chỉnh thì bản cũ chuyển sang VOID
     * (nội dung bản cũ giữ nguyên để so sánh ở BS13).
     */
    suspend fun sign(doctorId: String, appointmentId: String): RecordResult = DbHelper.transaction { tx ->
        val draft = tx.query(
            select + " WHERE MaLichKham = ? AND MaBacSi = ? AND TrangThai = 'DRAFT'", appointmentId, doctorId
        ) { it.toRecord() }.firstOrNull() ?: return@transaction RecordResult.NotAllowed("Không có bản nháp để xác nhận.")
        if (draft.conclusion.isNullOrBlank()) return@transaction RecordResult.NotAllowed("Kết luận là bắt buộc trước khi xác nhận.")

        tx.execute("UPDATE dbo.BenhAn SET TrangThai = 'SIGNED', ThoiDiemKy = SYSUTCDATETIME() WHERE MaBenhAn = ?", draft.id)
        draft.previousId?.let { tx.execute("UPDATE dbo.BenhAn SET TrangThai = 'VOID' WHERE MaBenhAn = ?", it) }
        nhatKy.logIn(tx, doctorId, "BenhAn", draft.id, if (draft.previousId == null) "SIGN" else "SIGN_ADJUSTED",
            reason = draft.adjustReason, newData = mapOf("phien_ban" to draft.version))
        RecordResult.Saved(tx.query(select + " WHERE MaBenhAn = ?", draft.id) { it.toRecord() }.first())
    }

    /**
     * Điều chỉnh bản đã xác nhận: tạo phiên bản MỚI (nháp) sao chép nội dung cũ, kèm lý do BẮT BUỘC.
     * Bản cũ vẫn giữ nguyên cho đến khi bản mới được xác nhận.
     */
    suspend fun startAdjustment(doctorId: String, appointmentId: String, reason: String): RecordResult {
        if (reason.isBlank()) return RecordResult.NotAllowed("Vui lòng nhập lý do điều chỉnh.")
        return DbHelper.transaction { tx ->
            val signed = tx.query(
                select + " WHERE MaLichKham = ? AND MaBacSi = ? AND TrangThai = 'SIGNED'", appointmentId, doctorId
            ) { it.toRecord() }.firstOrNull() ?: return@transaction RecordResult.NotAllowed("Chưa có bản đã xác nhận để điều chỉnh.")
            if (tx.query("SELECT COUNT(*) FROM dbo.BenhAn WHERE MaLichKham = ? AND TrangThai = 'DRAFT'", appointmentId) { it.getInt(1) }.first() > 0)
                return@transaction RecordResult.NotAllowed("Đang có bản nháp điều chỉnh.")

            val profile = tx.query("SELECT MaHoSoThaiKy FROM dbo.LichKham WHERE MaLichKham = ?", appointmentId) { it.getString(1) }.first()
            val id = Ids.next("BA")
            tx.execute(
                """INSERT dbo.BenhAn (MaBenhAn, MaLichKham, MaHoSoThaiKy, MaBacSi, SoPhienBan, MaBenhAnTruoc, LyDoDieuChinh,
                                      TrieuChung, KetQuaKham, KetLuan, LoiKhuyen, NgayHenTaiKham, TrangThai)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?,?,'DRAFT')""",
                id, appointmentId, profile, doctorId, signed.version + 1, signed.id, reason.trim(),
                signed.symptoms, signed.findings, signed.conclusion, signed.advice, signed.followUpDay?.let(::sqlDate)
            )
            nhatKy.logIn(tx, doctorId, "BenhAn", id, "START_ADJUSTMENT", reason = reason.trim())
            RecordResult.Saved(tx.query(select + " WHERE MaBenhAn = ?", id) { it.toRecord() }.first())
        }
    }

    private fun clean(s: String?): String? = s?.trim()?.ifEmpty { null }
    private fun sqlDate(day: Long): String = DateUtil.fromEpochDay(day).let { "%04d-%02d-%02d".format(it.year, it.month, it.day) }
}
