package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.Metric

/** Kết quả một lần sàng lọc EPDS đã lưu. [urgent] = câu 10 (ý nghĩ tự làm hại) có điểm. */
data class EpdsResult(val id: String, val score: Int, val urgent: Boolean, val doneUtc: Long)

/** Một lần sàng lọc nhìn từ bác sĩ phụ trách (BS14). */
data class EpdsCase(
    val id: String, val profileId: String, val patientName: String, val score: Int, val urgent: Boolean,
    val status: String, val doneUtc: Long, val contactNote: String?,
)

/**
 * Theo dõi thai kỳ của bệnh nhân (BN11): số đo đã được bác sĩ kiểm chứng, và sàng lọc EPDS.
 * Câu 10 có điểm → lưu CoDauHieuKhan, trạng thái ALERT và gửi thông báo ngay cho bác sĩ phụ trách (BS14).
 */
class TheoDoiRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
    private val cauHinh: CauHinhRepository = CauHinhRepository(),
) {
    /** Số đo đã kiểm chứng, chưa vô hiệu, của hồ sơ thuộc bệnh nhân; cũ → mới. */
    suspend fun metrics(patientId: String, profileId: String): List<Metric> = DbHelper.query(
        """SELECT c.MaChiSo, c.ThoiDiemDo, c.TuoiThaiTheoNgay, c.CanNangThaiUocTinhGram, c.NhipTimThai, c.NguonKetQua,
                  c.CanNangMeKg, c.HuyetApTamThu, c.HuyetApTamTruong, c.CaoTuCungCm, c.VongBungCm, c.DuongHuyetMmol
           FROM dbo.ChiSoThaiKy c JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = c.MaHoSoThaiKy
           WHERE h.MaBenhNhan = ? AND h.MaHoSoThaiKy = ? AND c.DaVoHieu = 0 AND c.MaBacSiKiemChung IS NOT NULL
           ORDER BY c.ThoiDiemDo""", patientId, profileId
    ) {
        fun int(i: Int) = it.getInt(i).let { v -> if (it.wasNull()) null else v }
        fun dbl(i: Int) = it.getBigDecimal(i)?.toDouble()
        Metric(it.getString(1), it.getUtcMillis("ThoiDiemDo") ?: 0L, it.getInt(3), dbl(4), int(5), it.getString(6), true,
            motherKg = dbl(7), systolic = int(8), diastolic = int(9), fundalCm = dbl(10), bellyCm = dbl(11), glucose = dbl(12))
    }

    suspend fun latestEpds(patientId: String, profileId: String): EpdsResult? = DbHelper.queryOne(
        """SELECT TOP 1 k.MaKetQua, k.DiemEPDS, k.CoDauHieuKhan, k.ThoiDiemLam FROM dbo.KetQuaSangLoc k
           JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = k.MaHoSoThaiKy WHERE h.MaBenhNhan = ? AND h.MaHoSoThaiKy = ? ORDER BY k.ThoiDiemLam DESC""",
        patientId, profileId
    ) { EpdsResult(it.getString(1), it.getInt(2), it.getBoolean(3), it.getUtcMillis("ThoiDiemLam") ?: 0L) }

    suspend fun clinicPhone(): String = cauHinh.getString("CLINIC_PHONE", "")

    /**
     * Lưu bài sàng lọc: [answers] gồm đúng 10 điểm 0..3 (điểm = vị trí lựa chọn). Tổng 0..30.
     * Trả null nếu hồ sơ không thuộc bệnh nhân. Câu 10 > 0 → cảnh báo khẩn gửi bác sĩ phụ trách (hoặc bác sĩ đã xác nhận hồ sơ) trong CÙNG transaction.
     */
    suspend fun saveEpds(patientId: String, profileId: String, answers: List<Int>): EpdsResult? {
        require(answers.size == 10 && answers.all { it in 0..3 }) { "Bài sàng lọc cần đủ 10 câu trả lời." }
        val score = answers.sum()
        val urgent = answers[9] > 0
        val id = Ids.next("SL")
        return DbHelper.transaction { tx ->
            val owner = tx.query("SELECT TenHoSo, MaBacSiXacNhan FROM dbo.HoSoThaiKy WHERE MaHoSoThaiKy = ? AND MaBenhNhan = ?", profileId, patientId) {
                it.getString(1) to it.getString(2)
            }.firstOrNull() ?: return@transaction null
            tx.execute(
                "INSERT dbo.KetQuaSangLoc (MaKetQua, MaHoSoThaiKy, DiemEPDS, CoDauHieuKhan, CauTraLoi, TrangThai) VALUES (?,?,?,?,?,?)",
                id, profileId, score, urgent, "[" + answers.joinToString(",") + "]", if (urgent) "ALERT" else "NEW"
            )
            if (urgent) {
                val doctor = tx.query(
                    "SELECT TOP 1 MaBacSi FROM dbo.PhanCongBacSi WHERE MaHoSoThaiKy = ? AND ThoiDiemKetThuc IS NULL ORDER BY ThoiDiemBatDau DESC", profileId
                ) { it.getString(1) }.firstOrNull() ?: owner.second
                if (doctor != null) thongBao.createIn(
                    tx, doctor, ThongBaoType.FOLLOW_UP, "Cảnh báo sàng lọc tinh thần",
                    "Hồ sơ ${owner.first ?: profileId}: câu 10 có điểm (tổng $score). Hãy liên hệ bệnh nhân sớm.", dedupKey = "EPDS-ALERT-$id"
                )
            }
            nhatKy.logIn(tx, patientId, "KetQuaSangLoc", id, if (urgent) "EPDS_ALERT" else "EPDS_DONE", newData = mapOf("diem" to score))
            EpdsResult(id, score, urgent, System.currentTimeMillis())
        }
    }

    // ------------------------------------------------------------------ bác sĩ (BS14)

    /** Kết quả sàng lọc của các hồ sơ mà bác sĩ đang phụ trách; cảnh báo khẩn lên đầu. */
    suspend fun epdsForDoctor(doctorId: String): List<EpdsCase> = DbHelper.query(
        """SELECT k.MaKetQua, k.MaHoSoThaiKy, nd.HoTen, k.DiemEPDS, k.CoDauHieuKhan, k.TrangThai, k.ThoiDiemLam, k.GhiNhanLienHe
           FROM dbo.KetQuaSangLoc k JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = k.MaHoSoThaiKy
           JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
           WHERE EXISTS (SELECT 1 FROM dbo.PhanCongBacSi p WHERE p.MaHoSoThaiKy = k.MaHoSoThaiKy AND p.MaBacSi = ? AND p.ThoiDiemKetThuc IS NULL)
           ORDER BY CASE k.TrangThai WHEN 'ALERT' THEN 0 WHEN 'NEW' THEN 1 ELSE 2 END, k.ThoiDiemLam DESC""", doctorId
    ) { EpdsCase(it.getString(1), it.getString(2), it.getString(3), it.getInt(4), it.getBoolean(5), it.getString(6), it.getUtcMillis("ThoiDiemLam") ?: 0L, it.getString(8)) }

    /** Bác sĩ ghi nhận đã liên hệ bệnh nhân (bắt buộc ghi chú). */
    suspend fun markContacted(doctorId: String, resultId: String, note: String): ChangeResult {
        if (note.isBlank()) return ChangeResult.NotAllowed("Nhập ghi nhận liên hệ.")
        return DbHelper.transaction { tx ->
            val ok = tx.query(
                """SELECT 1 FROM dbo.KetQuaSangLoc k WHERE k.MaKetQua = ? AND EXISTS
                   (SELECT 1 FROM dbo.PhanCongBacSi p WHERE p.MaHoSoThaiKy = k.MaHoSoThaiKy AND p.MaBacSi = ? AND p.ThoiDiemKetThuc IS NULL)""", resultId, doctorId
            ) { it.getInt(1) }
            if (ok.isEmpty()) return@transaction ChangeResult.NotAllowed("Bạn không phụ trách hồ sơ này.")
            tx.execute(
                "UPDATE dbo.KetQuaSangLoc SET TrangThai = 'CONTACTED', MaBacSiLienHe = ?, ThoiDiemLienHe = SYSUTCDATETIME(), GhiNhanLienHe = ? WHERE MaKetQua = ?",
                doctorId, note.trim().take(900), resultId
            )
            nhatKy.logIn(tx, doctorId, "KetQuaSangLoc", resultId, "EPDS_CONTACTED", reason = note.trim().take(900))
            ChangeResult.Success
        }
    }
}
