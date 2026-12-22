package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.model.parse
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.core.util.getEpochDay
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.DoctorCase
import java.sql.ResultSet
import java.sql.Timestamp

sealed interface StartResult {
    data object Started : StartResult
    data object Resumed : StartResult
    data class NotAllowed(val message: String) : StartResult
}

sealed interface CompleteResult {
    data class Done(val invoiceNumber: String, val amount: Long) : CompleteResult
    data class NotAllowed(val message: String) : CompleteResult
}

/**
 * Luồng khám phía bác sĩ: hàng đợi của chính mình, bắt đầu khám, hoàn tất ca (kèm lập hóa đơn).
 * Mọi truy vấn đều ràng buộc `MaBacSi = bác sĩ đăng nhập` nên bác sĩ không thấy/không sửa ca của người khác.
 */
class KhamBenhRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
) {
    private val caseSelect = """
        SELECT l.MaLichKham, l.MaHoSoThaiKy, h.TenHoSo, h.NgayDauKyKinhCuoi, h.MaBenhNhan, nd.HoTen AS TenBN, l.LyDo,
               dv.Ten AS TenDV, l.DonGiaLucDat, l.TrangThai, k.ThoiDiemBatDau, q.MaLuotCho, q.SoThuTu, q.TrangThai AS TTQueue, q.MucUuTien
        FROM dbo.LichKham l
        JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy
        JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
        JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
        JOIN dbo.DichVu dv ON dv.MaDichVu = l.MaDichVu
        LEFT JOIN dbo.HangDoiKham q ON q.MaLichKham = l.MaLichKham
    """

    private fun ResultSet.toCase() = DoctorCase(
        appointmentId = getString("MaLichKham"), profileId = getString("MaHoSoThaiKy"),
        profileName = getString("TenHoSo") ?: ("Hồ sơ " + getString("MaHoSoThaiKy")),
        lmpDay = getEpochDay("NgayDauKyKinhCuoi"), patientId = getString("MaBenhNhan"), patientName = getString("TenBN"),
        reason = getString("LyDo"), serviceName = getString("TenDV"), price = getBigDecimal("DonGiaLucDat").toLong(),
        status = parse<LichKhamStatus>(getString("TrangThai")), startUtc = getUtcMillis("ThoiDiemBatDau") ?: 0L,
        queueId = getString("MaLuotCho"), queueNo = getInt("SoThuTu").let { if (wasNull()) null else it },
        queueStatus = getString("TTQueue"), priority = getInt("MucUuTien"),
    )

    private fun todayIso(): String = DateUtil.fromEpochDay(DateUtil.todayVn()).let { "%04d-%02d-%02d".format(it.year, it.month, it.day) }

    /** Hàng đợi hôm nay của bác sĩ: đang khám trước, rồi ưu tiên, rồi số thứ tự. */
    suspend fun queue(doctorId: String): List<DoctorCase> = DbHelper.query(
        caseSelect + """ WHERE l.MaBacSi = ? AND q.NgayXepHang = ? AND q.TrangThai IN ('WAITING','CALLED','IN_PROGRESS')
                         ORDER BY CASE q.TrangThai WHEN 'IN_PROGRESS' THEN 0 ELSE 1 END, q.MucUuTien DESC, q.SoThuTu""",
        doctorId, todayIso()
    ) { it.toCase() }

    /** Mọi lịch HÔM NAY của bác sĩ (trừ lịch đã hủy), theo giờ hẹn – dùng cho BS03 Lịch làm việc. */
    suspend fun scheduleToday(doctorId: String): List<DoctorCase> {
        val start = TimeUtil.startOfTodayVn()
        return DbHelper.query(
            caseSelect + " WHERE l.MaBacSi = ? AND k.ThoiDiemBatDau >= ? AND k.ThoiDiemBatDau < ? AND l.TrangThai <> 'CANCELLED' ORDER BY k.ThoiDiemBatDau",
            doctorId, Timestamp(start), Timestamp(start + 86_400_000L)
        ) { it.toCase() }
    }

    /** Một ca của bác sĩ (null nếu không phải ca của bác sĩ này). */
    suspend fun case(doctorId: String, appointmentId: String): DoctorCase? = DbHelper.queryOne(
        caseSelect + " WHERE l.MaLichKham = ? AND l.MaBacSi = ?", appointmentId, doctorId
    ) { it.toCase() }

    /** Số khung giờ và khoảng giờ làm việc hôm nay của bác sĩ (dùng cho BS02). */
    suspend fun todayShift(doctorId: String): Triple<Int, Long?, Long?> {
        val start = TimeUtil.startOfTodayVn()
        return DbHelper.queryOne(
            "SELECT COUNT(*) AS Soluong, MIN(ThoiDiemBatDau) AS TuGio, MAX(ThoiDiemKetThuc) AS DenGio FROM dbo.KhungGioKham WHERE MaBacSi = ? AND ThoiDiemBatDau >= ? AND ThoiDiemBatDau < ? AND BiKhoa = 0",
            doctorId, Timestamp(start), Timestamp(start + 86_400_000L)
        ) { Triple(it.getInt("Soluong"), it.getUtcMillis("TuGio"), it.getUtcMillis("DenGio")) } ?: Triple(0, null, null)
    }

    // ------------------------------------------------------------------ bắt đầu khám

    /**
     * Bắt đầu (hoặc tiếp tục) khám: CHECKED_IN → IN_PROGRESS, lượt chờ → IN_PROGRESS, ghi giờ bắt đầu.
     * Mỗi bác sĩ chỉ khám MỘT ca tại một thời điểm.
     */
    suspend fun startExam(doctorId: String, appointmentId: String): StartResult = DbHelper.transaction { tx ->
        val st = tx.query(
            "SELECT TrangThai FROM dbo.LichKham WITH (UPDLOCK) WHERE MaLichKham = ? AND MaBacSi = ?", appointmentId, doctorId
        ) { it.getString(1) }.firstOrNull() ?: return@transaction StartResult.NotAllowed("Không tìm thấy ca khám của bác sĩ.")
        if (st == "IN_PROGRESS") return@transaction StartResult.Resumed
        if (st != "CHECKED_IN") return@transaction StartResult.NotAllowed("Chỉ bắt đầu khám cho lượt đã check-in.")

        val other = tx.query(
            "SELECT COUNT(*) FROM dbo.LichKham WHERE MaBacSi = ? AND TrangThai = 'IN_PROGRESS' AND MaLichKham <> ?", doctorId, appointmentId
        ) { it.getInt(1) }.first()
        if (other > 0) return@transaction StartResult.NotAllowed("Đang khám một ca khác. Hoàn tất ca đó trước.")

        tx.execute("UPDATE dbo.LichKham SET TrangThai = 'IN_PROGRESS', ThoiDiemBatDauKham = SYSUTCDATETIME() WHERE MaLichKham = ?", appointmentId)
        tx.execute("UPDATE dbo.HangDoiKham SET TrangThai = 'IN_PROGRESS', ThoiDiemGoiLuot = SYSUTCDATETIME() WHERE MaLichKham = ?", appointmentId)
        tx.execute(
            """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, TrangThaiCu, TrangThaiMoi, MaNguoiThayDoi)
               VALUES (?,?,'STATUS_CHANGE','CHECKED_IN','IN_PROGRESS',?)""", Ids.next("LS"), appointmentId, doctorId
        )
        nhatKy.logIn(tx, doctorId, "LichKham", appointmentId, "START_EXAM")
        StartResult.Started
    }

    // ------------------------------------------------------------------ hoàn tất ca

    /** Kết quả kiểm tra trước khi hoàn tất (BS09 hiển thị trước nút "Hoàn tất ca khám"). */
    data class CompletionCheck(
        val signedRecord: Boolean,
        val draftPrescription: Boolean,
        val issuedPrescription: Boolean,
        val invoiceAmount: Long,
        val draftRecord: Boolean = false,
    )

    suspend fun completionCheck(doctorId: String, appointmentId: String): CompletionCheck? {
        val c = case(doctorId, appointmentId) ?: return null
        val recStates = DbHelper.query("SELECT TrangThai FROM dbo.BenhAn WHERE MaLichKham = ? AND TrangThai IN ('DRAFT','SIGNED')", appointmentId) { it.getString(1) }
        val rx = DbHelper.query(
            """SELECT d.TrangThai FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn
               WHERE b.MaLichKham = ? AND d.TrangThai IN ('DRAFT','ISSUED')""", appointmentId
        ) { it.getString(1) }
        return CompletionCheck("SIGNED" in recStates, "DRAFT" in rx, "ISSUED" in rx, c.price, draftRecord = "DRAFT" in recStates)
    }

    /**
     * Hoàn tất ca trong MỘT transaction: kiểm tra kết quả đã xác nhận và không còn đơn thuốc nháp →
     * lập hóa đơn → lịch COMPLETED → lượt chờ DONE → thông báo bệnh nhân → nhật ký.
     */
    suspend fun completeExam(doctorId: String, appointmentId: String): CompleteResult = DbHelper.transaction { tx ->
        val row = tx.query(
            """SELECT l.TrangThai, l.DonGiaLucDat, h.MaBenhNhan FROM dbo.LichKham l WITH (UPDLOCK)
               JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy WHERE l.MaLichKham = ? AND l.MaBacSi = ?""",
            appointmentId, doctorId
        ) { Triple(it.getString(1), it.getBigDecimal(2).toLong(), it.getString(3)) }.firstOrNull()
            ?: return@transaction CompleteResult.NotAllowed("Không tìm thấy ca khám của bác sĩ.")
        if (row.first == "COMPLETED") return@transaction CompleteResult.NotAllowed("Ca này đã hoàn tất.")
        if (row.first != "IN_PROGRESS") return@transaction CompleteResult.NotAllowed("Ca chưa ở trạng thái đang khám.")

        if (tx.query("SELECT COUNT(*) FROM dbo.BenhAn WHERE MaLichKham = ? AND TrangThai = 'SIGNED'", appointmentId) { it.getInt(1) }.first() == 0)
            return@transaction CompleteResult.NotAllowed("Cần xác nhận kết quả khám (có kết luận) trước khi hoàn tất.")
        if (tx.query("SELECT COUNT(*) FROM dbo.BenhAn WHERE MaLichKham = ? AND TrangThai = 'DRAFT'", appointmentId) { it.getInt(1) }.first() > 0)
            return@transaction CompleteResult.NotAllowed("Kết quả khám đang có bản nháp điều chỉnh chưa xác nhận. Hãy xác nhận trước khi hoàn tất.")
        if (tx.query(
                """SELECT COUNT(*) FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn
                   WHERE b.MaLichKham = ? AND d.TrangThai = 'DRAFT'""", appointmentId
            ) { it.getInt(1) }.first() > 0)
            return@transaction CompleteResult.NotAllowed("Đơn thuốc còn ở bản nháp: hãy phát hành hoặc hủy trước khi hoàn tất.")

        // hóa đơn: mỗi ca đúng một hóa đơn (MaLichKham UNIQUE) – hoàn tất lại không lập trùng
        val number = "HD" + DateUtil.fromEpochDay(DateUtil.todayVn()).let { "%04d%02d%02d".format(it.year, it.month, it.day) } +
            "-" + Ids.next("X").takeLast(5)
        val existing = tx.query("SELECT SoHoaDon FROM dbo.HoaDon WHERE MaLichKham = ?", appointmentId) { it.getString(1) }.firstOrNull()
        val invoiceNo = existing ?: number.also {
            tx.execute(
                "INSERT dbo.HoaDon (MaHoaDon, SoHoaDon, MaLichKham, SoTienPhaiThu, MaNguoiTao) VALUES (?,?,?,?,?)",
                Ids.next("HDN"), it, appointmentId, row.second, doctorId
            )
        }

        tx.execute("UPDATE dbo.LichKham SET TrangThai = 'COMPLETED', ThoiDiemHoanTat = SYSUTCDATETIME() WHERE MaLichKham = ?", appointmentId)
        val queueRow = tx.query("SELECT MaLuotCho, MucUuTien FROM dbo.HangDoiKham WHERE MaLichKham = ?", appointmentId) { it.getString(1) to it.getInt(2) }.firstOrNull()
        if (queueRow != null) {
            tx.execute("UPDATE dbo.HangDoiKham SET TrangThai = 'DONE' WHERE MaLuotCho = ?", queueRow.first)
            tx.execute(
                """INSERT dbo.LichSuHangDoi (MaLichSu, MaLuotCho, MucUuTienCu, MucUuTienMoi, TrangThaiCu, TrangThaiMoi, LyDo, MaNguoiThayDoi)
                   VALUES (?,?,?,?,'IN_PROGRESS','DONE',N'Hoàn tất ca khám',?)""", Ids.next("LH"), queueRow.first, queueRow.second, queueRow.second, doctorId
            )
        }
        tx.execute(
            """INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, TrangThaiCu, TrangThaiMoi, MaNguoiThayDoi)
               VALUES (?,?,'STATUS_CHANGE','IN_PROGRESS','COMPLETED',?)""", Ids.next("LS"), appointmentId, doctorId
        )
        thongBao.createIn(tx, row.third, ThongBaoType.APPOINTMENT, "Kết quả khám đã sẵn sàng",
            "Bác sĩ đã hoàn tất ca khám. Mẹ có thể xem kết quả trong ứng dụng.", dedupKey = "LK-DONE-$appointmentId", lichKhamId = appointmentId)
        thongBao.createIn(tx, row.third, ThongBaoType.PAYMENT, "Khoản thu sau khám",
            "Hóa đơn $invoiceNo: ${formatVnd(row.second)}. Mẹ có thể thanh toán trong ứng dụng hoặc tại quầy.",
            dedupKey = "LK-INVOICE-$appointmentId", lichKhamId = appointmentId)
        nhatKy.logIn(tx, doctorId, "LichKham", appointmentId, "COMPLETE", newData = mapOf("hoa_don" to invoiceNo, "so_tien" to row.second))
        CompleteResult.Done(invoiceNo, row.second)
    }

    suspend fun invoice(appointmentId: String): com.example.app_thongtinyte.data.model.Invoice? = DbHelper.queryOne(
        "SELECT MaHoaDon, SoHoaDon, SoTienPhaiThu, TrangThai, ThoiDiemTao FROM dbo.HoaDon WHERE MaLichKham = ?", appointmentId
    ) { com.example.app_thongtinyte.data.model.Invoice(it.getString(1), it.getString(2), it.getBigDecimal(3).toLong(), it.getString(4), it.getUtcMillis("ThoiDiemTao") ?: 0L) }
}
