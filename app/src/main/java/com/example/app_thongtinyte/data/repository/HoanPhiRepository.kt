package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.core.util.getUtcMillis
import java.math.BigDecimal

/** Yêu cầu hoàn phí kèm thông tin giao dịch gốc. [reconciled]: lễ tân đã đối chiếu giao dịch (điều kiện để quản trị duyệt). */
data class RefundView(
    val id: String, val paymentId: String, val invoiceNo: String, val patientName: String, val paymentAmount: Long, val amount: Long,
    val reason: String, val status: String, val requestedUtc: Long, val reviewNote: String?, val resultNote: String?, val reference: String?,
) {
    val code: String get() = "HP" + id.takeLast(5)
    val reconciled: Boolean get() = resultNote != null
    val statusLabel: String get() = when (status) {
        "REQUESTED" -> if (reconciled) "Chờ quản trị duyệt" else "Chờ lễ tân đối chiếu"
        "APPROVED" -> "Đã duyệt · chờ thực hiện hoàn"
        "PROCESSING" -> "Đang hoàn"; "SUCCEEDED" -> "Đã hoàn"; "REJECTED" -> "Bị từ chối"; "FAILED" -> "Hoàn thất bại"; else -> "Đã hủy"
    }
    val isActive: Boolean get() = status == "REQUESTED" || status == "APPROVED" || status == "PROCESSING"
}

/** Giao dịch đã thanh toán có thể xin hoàn, với số tiền còn hoàn được. */
data class RefundablePayment(val paymentId: String, val invoiceNo: String, val paid: Long, val refundable: Long, val hasActive: Boolean)

/**
 * Hoàn phí: bệnh nhân gửi (BN13) → lễ tân đối chiếu giao dịch (LT10) → quản trị duyệt / từ chối (QTV09) → lễ tân thực hiện hoàn (LT10).
 * Tổng tiền hoàn của một giao dịch không vượt số đã thu; mỗi giao dịch chỉ có MỘT yêu cầu đang xử lý. Chỉ khoản hoàn SUCCEEDED
 * mới trừ vào thu thuần (vw_SoDuHoaDon / vw_BienDongThuChi).
 */
class HoanPhiRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
) {
    private val select = """
        SELECT r.MaHoanPhi, r.MaThanhToan, h.SoHoaDon, nd.HoTen, t.SoTien, r.SoTien, r.LyDo, r.TrangThai, r.ThoiDiemYeuCau,
               r.GhiChuXetDuyet, r.GhiChuKetQua, r.MaThamChieuHoanPhi
        FROM dbo.YeuCauHoanPhi r JOIN dbo.ThanhToan t ON t.MaThanhToan = r.MaThanhToan JOIN dbo.HoaDon h ON h.MaHoaDon = t.MaHoaDon
        JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = hs.MaBenhNhan
    """

    private fun java.sql.ResultSet.toRefund() = RefundView(
        getString(1), getString(2), getString(3), getString(4), getBigDecimal(5).toLong(), getBigDecimal(6).toLong(), getString(7), getString(8),
        getUtcMillis("ThoiDiemYeuCau") ?: 0L, getString(10), getString(11), getString(12),
    )

    // ------------------------------------------------------------------ bệnh nhân (BN13)

    suspend fun forPatient(patientId: String): List<RefundView> = DbHelper.query(
        "$select WHERE hs.MaBenhNhan = ? ORDER BY r.ThoiDiemYeuCau DESC", patientId
    ) { it.toRefund() }

    suspend fun refundable(patientId: String): List<RefundablePayment> = DbHelper.query(
        """SELECT t.MaThanhToan, h.SoHoaDon, t.SoTien,
                  t.SoTien - COALESCE((SELECT SUM(r.SoTien) FROM dbo.YeuCauHoanPhi r WHERE r.MaThanhToan = t.MaThanhToan AND r.TrangThai IN ('REQUESTED','APPROVED','PROCESSING','SUCCEEDED')), 0),
                  CASE WHEN EXISTS (SELECT 1 FROM dbo.YeuCauHoanPhi r WHERE r.MaThanhToan = t.MaThanhToan AND r.TrangThai IN ('REQUESTED','APPROVED','PROCESSING')) THEN 1 ELSE 0 END
           FROM dbo.ThanhToan t JOIN dbo.HoaDon h ON h.MaHoaDon = t.MaHoaDon JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham
           JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy
           WHERE hs.MaBenhNhan = ? AND t.TrangThai = 'SUCCEEDED' ORDER BY t.ThoiDiemThanhToan DESC""", patientId
    ) { RefundablePayment(it.getString(1), it.getString(2), it.getBigDecimal(3).toLong(), it.getBigDecimal(4).toLong(), it.getInt(5) == 1) }.filter { it.refundable > 0 || it.hasActive }

    /**
     * Khoản bệnh nhân được TỰ xin hoàn trên app: chỉ thanh toán trực tuyến (VNPAY), còn trong hạn [windowDays] ngày kể từ lúc thanh toán.
     * Thu tiền mặt tại quầy phải đến lễ tân để được hỗ trợ hoàn (không tự xin trên app).
     */
    suspend fun refundableForApp(patientId: String, windowDays: Int): List<RefundablePayment> = DbHelper.query(
        """SELECT t.MaThanhToan, h.SoHoaDon, t.SoTien,
                  t.SoTien - COALESCE((SELECT SUM(r.SoTien) FROM dbo.YeuCauHoanPhi r WHERE r.MaThanhToan = t.MaThanhToan AND r.TrangThai IN ('REQUESTED','APPROVED','PROCESSING','SUCCEEDED')), 0),
                  CASE WHEN EXISTS (SELECT 1 FROM dbo.YeuCauHoanPhi r WHERE r.MaThanhToan = t.MaThanhToan AND r.TrangThai IN ('REQUESTED','APPROVED','PROCESSING')) THEN 1 ELSE 0 END
           FROM dbo.ThanhToan t JOIN dbo.HoaDon h ON h.MaHoaDon = t.MaHoaDon JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham
           JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy
           WHERE hs.MaBenhNhan = ? AND t.TrangThai = 'SUCCEEDED' AND t.KenhThanhToan = 'VNPAY_SANDBOX'
             AND t.ThoiDiemThanhToan >= DATEADD(DAY, -?, SYSUTCDATETIME()) ORDER BY t.ThoiDiemThanhToan DESC""", patientId, windowDays
    ) { RefundablePayment(it.getString(1), it.getString(2), it.getBigDecimal(3).toLong(), it.getBigDecimal(4).toLong(), it.getInt(5) == 1) }.filter { it.refundable > 0 || it.hasActive }

    /** Số khoản thu tiền mặt của bệnh nhân (để báo "đến lễ tân"). */
    suspend fun cashPaymentCount(patientId: String): Int = DbHelper.queryOne(
        """SELECT COUNT(*) FROM dbo.ThanhToan t JOIN dbo.HoaDon h ON h.MaHoaDon = t.MaHoaDon JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham
           JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy WHERE hs.MaBenhNhan = ? AND t.TrangThai = 'SUCCEEDED' AND t.KenhThanhToan = 'CASH_SIMULATED'""", patientId
    ) { it.getInt(1) } ?: 0

    /** Bệnh nhân xin hoàn TOÀN BỘ số còn hoàn được của một khoản thanh toán trực tuyến (không nhập số tiền); hoàn một phần do nhân viên quyết định. */
    suspend fun requestFull(patientId: String, paymentId: String, reason: String, windowDays: Int): Result {
        val pay = refundableForApp(patientId, windowDays).firstOrNull { it.paymentId == paymentId }
            ?: return Result.NotAllowed("Khoản này không thể xin hoàn trên ứng dụng (thu tiền mặt tại quầy, đã quá $windowDays ngày hoặc đã hoàn hết). Vui lòng đến quầy lễ tân để được hỗ trợ.")
        if (pay.hasActive) return Result.NotAllowed("Giao dịch này đã có yêu cầu hoàn phí đang xử lý.")
        return request(patientId, paymentId, pay.refundable, reason)
    }

    sealed interface Result { data class Done(val id: String) : Result; data class NotAllowed(val message: String) : Result }

    suspend fun request(patientId: String, paymentId: String, amount: Long, reason: String): Result {
        if (reason.isBlank()) return Result.NotAllowed("Nhập lý do xin hoàn phí.")
        if (amount <= 0) return Result.NotAllowed("Số tiền hoàn phải lớn hơn 0.")
        val id = Ids.next("HP")
        return DbHelper.transaction { tx ->
            val paid = tx.query(
                """SELECT t.SoTien FROM dbo.ThanhToan t WITH (UPDLOCK, HOLDLOCK) JOIN dbo.HoaDon h ON h.MaHoaDon = t.MaHoaDon JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham
                   JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy WHERE t.MaThanhToan = ? AND hs.MaBenhNhan = ? AND t.TrangThai = 'SUCCEEDED'""", paymentId, patientId
            ) { it.getBigDecimal(1).toLong() }.firstOrNull() ?: return@transaction Result.NotAllowed("Không tìm thấy giao dịch đã thanh toán của bạn.")
            if (tx.query("SELECT 1 FROM dbo.YeuCauHoanPhi WHERE MaThanhToan = ? AND TrangThai IN ('REQUESTED','APPROVED','PROCESSING')", paymentId) { it.getInt(1) }.isNotEmpty())
                return@transaction Result.NotAllowed("Giao dịch này đã có yêu cầu hoàn phí đang xử lý.")
            val used = tx.query("SELECT COALESCE(SUM(SoTien),0) FROM dbo.YeuCauHoanPhi WHERE MaThanhToan = ? AND TrangThai = 'SUCCEEDED'", paymentId) { it.getBigDecimal(1).toLong() }.first()
            if (amount > paid - used) return@transaction Result.NotAllowed("Số tiền hoàn tối đa là ${formatVnd(paid - used)}.")
            tx.execute(
                "INSERT dbo.YeuCauHoanPhi (MaHoanPhi, MaThanhToan, KhoaXuLyMotLan, SoTien, LyDo, MaNguoiYeuCau) VALUES (?,?,?,?,?,?)",
                id, paymentId, "RF-$id", BigDecimal.valueOf(amount), reason.trim().take(1000), patientId
            )
            nhatKy.logIn(tx, patientId, "YeuCauHoanPhi", id, "REQUEST", reason = reason.trim().take(900), newData = mapOf("so_tien" to amount))
            Result.Done(id)
        }
    }

    suspend fun cancel(patientId: String, id: String): Result = DbHelper.transaction { tx ->
        val n = tx.execute(
            """UPDATE r SET TrangThai = 'CANCELLED' FROM dbo.YeuCauHoanPhi r WHERE r.MaHoanPhi = ? AND r.MaNguoiYeuCau = ? AND r.TrangThai = 'REQUESTED'""", id, patientId
        )
        if (n == 0) return@transaction Result.NotAllowed("Chỉ hủy được yêu cầu chưa được xử lý.")
        nhatKy.logIn(tx, patientId, "YeuCauHoanPhi", id, "CANCEL")
        Result.Done(id)
    }

    // ------------------------------------------------------------------ lễ tân (LT10)

    /** Hàng chờ của lễ tân: yêu cầu chờ đối chiếu và đã duyệt chờ thực hiện; mới nhất trước. */
    suspend fun forReception(): List<RefundView> = DbHelper.query(
        "$select WHERE r.TrangThai IN ('REQUESTED','APPROVED','PROCESSING') ORDER BY CASE r.TrangThai WHEN 'APPROVED' THEN 0 ELSE 1 END, r.ThoiDiemYeuCau"
    ) { it.toRefund() }

    suspend fun get(id: String): RefundView? = DbHelper.queryOne("$select WHERE r.MaHoanPhi = ?", id) { it.toRefund() }

    /** Lễ tân ghi nhận ĐÃ ĐỐI CHIẾU giao dịch gốc (ghi chú bắt buộc); sau đó quản trị mới duyệt được. */
    suspend fun reconcile(staffId: String, id: String, note: String): Result {
        if (note.isBlank()) return Result.NotAllowed("Nhập kết quả đối chiếu giao dịch.")
        return DbHelper.transaction { tx ->
            val ok = tx.query(
                """SELECT 1 FROM dbo.YeuCauHoanPhi r WITH (UPDLOCK) JOIN dbo.ThanhToan t ON t.MaThanhToan = r.MaThanhToan
                   WHERE r.MaHoanPhi = ? AND r.TrangThai = 'REQUESTED' AND t.TrangThai = 'SUCCEEDED'""", id
            ) { it.getInt(1) }
            if (ok.isEmpty()) return@transaction Result.NotAllowed("Yêu cầu không còn ở bước đối chiếu hoặc giao dịch gốc chưa thành công.")
            tx.execute("UPDATE dbo.YeuCauHoanPhi SET GhiChuKetQua = ? WHERE MaHoanPhi = ?", "Đã đối chiếu: " + note.trim().take(900), id)
            nhatKy.logIn(tx, staffId, "YeuCauHoanPhi", id, "RECONCILE", reason = note.trim().take(900))
            Result.Done(id)
        }
    }

    /** Lễ tân thực hiện hoàn sau khi quản trị duyệt (mô phỏng): ghi SUCCEEDED đúng một lần, bệnh nhân được báo. */
    suspend fun execute(staffId: String, id: String, reference: String): Result {
        val ref = reference.trim().ifBlank { "HP-" + Ids.next("R") }
        return DbHelper.transaction { tx ->
            val row = tx.query(
                """SELECT r.TrangThai, r.SoTien, r.GhiChuKetQua, hs.MaBenhNhan FROM dbo.YeuCauHoanPhi r WITH (UPDLOCK) JOIN dbo.ThanhToan t ON t.MaThanhToan = r.MaThanhToan
                   JOIN dbo.HoaDon h ON h.MaHoaDon = t.MaHoaDon JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy
                   WHERE r.MaHoanPhi = ?""", id
            ) { arrayOf(it.getString(1), it.getBigDecimal(2).toLong(), it.getString(3), it.getString(4)) }.firstOrNull() ?: return@transaction Result.NotAllowed("Không tìm thấy yêu cầu.")
            if (row[0] == "SUCCEEDED") return@transaction Result.NotAllowed("Khoản hoàn này đã được thực hiện.")
            if (row[0] != "APPROVED") return@transaction Result.NotAllowed("Chỉ thực hiện hoàn khi quản trị đã duyệt.")
            tx.execute(
                "UPDATE dbo.YeuCauHoanPhi SET TrangThai = 'SUCCEEDED', MaNguoiXuLy = ?, ThoiDiemHoanTat = SYSUTCDATETIME(), MaThamChieuHoanPhi = ?, GhiChuKetQua = ? WHERE MaHoanPhi = ?",
                staffId, ref, ((row[2] as String?).orEmpty() + " · Đã hoàn (mô phỏng) mã $ref").take(1000), id
            )
            thongBao.createIn(tx, row[3] as String, ThongBaoType.PAYMENT, "Đã hoàn phí", "Khoản hoàn ${formatVnd(row[1] as Long)} đã được thực hiện (mã $ref).", dedupKey = "RF-DONE-$id")
            nhatKy.logIn(tx, staffId, "YeuCauHoanPhi", id, "REFUND_DONE", newData = mapOf("so_tien" to row[1], "ma_tham_chieu" to ref))
            Result.Done(id)
        }
    }

    // ------------------------------------------------------------------ quản trị (QTV09)

    /** Yêu cầu chờ quản trị duyệt (đã đối chiếu) và các yêu cầu gần đây đã xử lý. */
    suspend fun forAdmin(): List<RefundView> = DbHelper.query(
        "$select ORDER BY CASE WHEN r.TrangThai = 'REQUESTED' AND r.GhiChuKetQua IS NOT NULL THEN 0 WHEN r.TrangThai = 'REQUESTED' THEN 1 ELSE 2 END, r.ThoiDiemYeuCau DESC"
    ) { it.toRefund() }

    suspend fun approve(adminId: String, id: String, note: String): Result = decide(adminId, id, note, approve = true)
    suspend fun reject(adminId: String, id: String, note: String): Result {
        if (note.isBlank()) return Result.NotAllowed("Nhập lý do từ chối.")
        return decide(adminId, id, note, approve = false)
    }

    private suspend fun decide(adminId: String, id: String, note: String, approve: Boolean): Result = DbHelper.transaction { tx ->
        val row = tx.query(
            """SELECT r.TrangThai, r.GhiChuKetQua, r.MaThanhToan, r.SoTien, t.SoTien, hs.MaBenhNhan FROM dbo.YeuCauHoanPhi r WITH (UPDLOCK) JOIN dbo.ThanhToan t ON t.MaThanhToan = r.MaThanhToan
               JOIN dbo.HoaDon h ON h.MaHoaDon = t.MaHoaDon JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy WHERE r.MaHoanPhi = ?""", id
        ) { arrayOf(it.getString(1), it.getString(2), it.getString(3), it.getBigDecimal(4).toLong(), it.getBigDecimal(5).toLong(), it.getString(6)) }.firstOrNull()
            ?: return@transaction Result.NotAllowed("Không tìm thấy yêu cầu.")
        if (row[0] != "REQUESTED") return@transaction Result.NotAllowed("Yêu cầu này đã được xử lý.")
        if (approve && row[1] == null) return@transaction Result.NotAllowed("Lễ tân chưa đối chiếu giao dịch nên chưa duyệt được.")
        if (approve) {
            val done = tx.query("SELECT COALESCE(SUM(SoTien),0) FROM dbo.YeuCauHoanPhi WHERE MaThanhToan = ? AND TrangThai = 'SUCCEEDED'", row[2]) { it.getBigDecimal(1).toLong() }.first()
            if (done + (row[3] as Long) > (row[4] as Long)) return@transaction Result.NotAllowed("Tổng tiền hoàn vượt số đã thu.")
        }
        tx.execute(
            "UPDATE dbo.YeuCauHoanPhi SET TrangThai = ?, MaNguoiXetDuyet = ?, ThoiDiemXetDuyet = SYSUTCDATETIME(), GhiChuXetDuyet = ? WHERE MaHoanPhi = ?",
            if (approve) "APPROVED" else "REJECTED", adminId, note.trim().ifBlank { "Đồng ý" }.take(900), id
        )
        thongBao.createIn(tx, row[5] as String, ThongBaoType.PAYMENT, if (approve) "Yêu cầu hoàn phí đã được duyệt" else "Yêu cầu hoàn phí bị từ chối",
            if (approve) "Phòng khám sẽ thực hiện hoàn phí cho bạn." else note.trim().take(150), dedupKey = "RF-DEC-$id")
        nhatKy.logIn(tx, adminId, "YeuCauHoanPhi", id, if (approve) "APPROVE" else "REJECT", reason = note.trim().take(900))
        Result.Done(id)
    }

    // ------------------------------------------------------------------ số liệu (QTV02)

    /** Một dòng biến động thu / hoàn (từ vw_BienDongThuChi): [amount] dương = thu, âm = hoàn. */
    data class Movement(val id: String, val refund: Boolean, val invoiceNo: String, val patientName: String, val amount: Long, val whenUtc: Long)

    suspend fun movements(limit: Int = 60): List<Movement> = DbHelper.query(
        """SELECT TOP ($limit) b.MaBienDong, b.LoaiBienDong, h.SoHoaDon, nd.HoTen, b.SoTienCoDau, b.ThoiDiemPhatSinh
           FROM dbo.vw_BienDongThuChi b JOIN dbo.HoaDon h ON h.MaHoaDon = b.MaHoaDon JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham
           JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = hs.MaBenhNhan
           ORDER BY b.ThoiDiemPhatSinh DESC"""
    ) { Movement(it.getString(1), it.getString(2) == "REFUND", it.getString(3), it.getString(4), it.getBigDecimal(5).toLong(), it.getUtcMillis("ThoiDiemPhatSinh") ?: 0L) }

    /** Mọi lần thu / hoàn từ [fromUtc] đến nay (cũ → mới), dùng vẽ biểu đồ theo tuần. */
    suspend fun movementsSince(fromUtc: Long): List<Movement> = DbHelper.query(
        """SELECT b.MaBienDong, b.LoaiBienDong, h.SoHoaDon, nd.HoTen, b.SoTienCoDau, b.ThoiDiemPhatSinh
           FROM dbo.vw_BienDongThuChi b JOIN dbo.HoaDon h ON h.MaHoaDon = b.MaHoaDon JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham
           JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = hs.MaBenhNhan
           WHERE b.ThoiDiemPhatSinh >= ? ORDER BY b.ThoiDiemPhatSinh""", java.sql.Timestamp(fromUtc)
    ) { Movement(it.getString(1), it.getString(2) == "REFUND", it.getString(3), it.getString(4), it.getBigDecimal(5).toLong(), it.getUtcMillis("ThoiDiemPhatSinh") ?: 0L) }

    data class Totals(val collected: Long, val refunded: Long, val net: Long, val pendingRefunds: Int)

    /** Thu thuần = tiền đã thu thành công − khoản hoàn ĐÃ THỰC HIỆN (khớp vw_BienDongThuChi). */
    suspend fun totals(fromUtc: Long, toUtc: Long): Totals {
        val ts1 = java.sql.Timestamp(fromUtc); val ts2 = java.sql.Timestamp(toUtc)
        val rows = DbHelper.query(
            "SELECT LoaiBienDong, COALESCE(SUM(SoTienCoDau),0) FROM dbo.vw_BienDongThuChi WHERE ThoiDiemPhatSinh >= ? AND ThoiDiemPhatSinh < ? GROUP BY LoaiBienDong", ts1, ts2
        ) { it.getString(1) to it.getBigDecimal(2).toLong() }.toMap()
        val pending = DbHelper.queryOne("SELECT COUNT(*) FROM dbo.YeuCauHoanPhi WHERE TrangThai = 'REQUESTED'") { it.getInt(1) } ?: 0
        val c = rows["PAYMENT"] ?: 0L; val r = -(rows["REFUND"] ?: 0L)
        return Totals(c, r, c - r, pending)
    }
}
