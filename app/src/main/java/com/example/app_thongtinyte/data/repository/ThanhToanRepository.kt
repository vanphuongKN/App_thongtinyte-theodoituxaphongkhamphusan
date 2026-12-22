package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.payment.VnPay
import com.example.app_thongtinyte.core.payment.VnPayConfig
import com.example.app_thongtinyte.core.payment.VnPayReturn
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.core.util.getUtcMillis
import java.math.BigDecimal

data class PaymentTxn(val id: String, val channel: String, val amount: Long, val status: String, val createdUtc: Long, val paidUtc: Long?, val failReason: String?) {
    val code: String get() = "TT" + id.takeLast(5)
}

/** Hóa đơn của một ca khám kèm các giao dịch. [paid] = có giao dịch SUCCEEDED. */
data class InvoiceView(
    val id: String, val number: String, val appointmentId: String, val patientId: String, val patientName: String, val serviceName: String,
    val amount: Long, val status: String, val createdUtc: Long, val txns: List<PaymentTxn>, val refunded: Boolean = false,
) {
    val paid: Boolean get() = txns.any { it.status == "SUCCEEDED" }
    val pending: PaymentTxn? get() = txns.firstOrNull { it.status == "PENDING" }
    val appointmentCode: String get() = "CK" + appointmentId.takeLast(5)
}

sealed interface PayStart {
    /** Giao dịch chờ thanh toán (mới tạo hoặc dùng lại giao dịch đang chờ – bấm nhiều lần chỉ có MỘT giao dịch). */
    data class Ready(val txn: PaymentTxn, val url: String) : PayStart
    data object AlreadyPaid : PayStart
    data object NotConfigured : PayStart
    data class NotAllowed(val message: String) : PayStart
}

sealed interface PayOutcome {
    data class Paid(val invoiceId: String) : PayOutcome
    /** URL trả về mở lại / giao dịch đã ghi nhận: không ghi thêm. */
    data object AlreadyProcessed : PayOutcome
    data class Failed(val reason: String) : PayOutcome
    data class Rejected(val message: String) : PayOutcome
}

/**
 * Chủ sở hữu HoaDon (đọc) và ThanhToan. CHỐNG GHI TRÙNG: mỗi hóa đơn chỉ có một giao dịch đang chờ; giao dịch thành công chỉ ghi một lần
 * (khóa duy nhất KhoaXuLyMotLan + chỉ mục duy nhất mã giao dịch cổng); số tiền và chữ ký phải khớp mới ghi nhận.
 */
class ThanhToanRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
    private val cauHinh: CauHinhRepository = CauHinhRepository(),
    private val configOverride: VnPayConfig? = null,   // chỉ dùng khi kiểm thử
) {
    /** Cấu hình VNPAY thật nếu đã nhập đủ mã; nếu chưa thì dùng cổng MÔ PHỎNG nội bộ để thử luồng thanh toán. */
    suspend fun vnPayConfig(): VnPayConfig = configOverride ?: VnPayConfig(
        cauHinh.getString("VNPAY_TMN_CODE", ""), cauHinh.getString("VNPAY_HASH_SECRET", ""),
        cauHinh.getString("VNPAY_URL", "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html"),
        cauHinh.getString("VNPAY_RETURN_URL", "https://antam.local/vnpay_return"),
    ).let { if (it.isConfigured) it else com.example.app_thongtinyte.core.payment.DEMO_GATEWAY }

    private val select = """
        SELECT h.MaHoaDon, h.SoHoaDon, h.MaLichKham, hs.MaBenhNhan, nd.HoTen, dv.Ten, h.SoTienPhaiThu, h.TrangThai, h.ThoiDiemTao
        FROM dbo.HoaDon h JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy
        JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = hs.MaBenhNhan JOIN dbo.DichVu dv ON dv.MaDichVu = l.MaDichVu
    """

    private suspend fun build(rows: List<Array<Any?>>): List<InvoiceView> {
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map { it[0] as String }
        val ph = ids.joinToString(",") { "?" }
        val args = ids.toTypedArray<Any?>()
        val txnsByInv = HashMap<String, MutableList<PaymentTxn>>()
        DbHelper.query(
            "SELECT MaHoaDon, MaThanhToan, KenhThanhToan, SoTien, TrangThai, ThoiDiemTao, ThoiDiemThanhToan, LyDoThatBai FROM dbo.ThanhToan WHERE MaHoaDon IN ($ph) ORDER BY ThoiDiemTao DESC, MaThanhToan",
            *args
        ) {
            val invId = it.getString(1)
            txnsByInv.getOrPut(invId) { mutableListOf() }.add(
                PaymentTxn(it.getString(2), it.getString(3), it.getBigDecimal(4).toLong(), it.getString(5), it.getUtcMillis("ThoiDiemTao") ?: 0L, it.getUtcMillis("ThoiDiemThanhToan"), it.getString(8))
            )
        }
        val refundedIds = DbHelper.query(
            "SELECT DISTINCT t.MaHoaDon FROM dbo.YeuCauHoanPhi r JOIN dbo.ThanhToan t ON t.MaThanhToan = r.MaThanhToan WHERE t.MaHoaDon IN ($ph) AND r.TrangThai = 'SUCCEEDED'",
            *args
        ) { it.getString(1) }.toHashSet()
        return rows.map { r ->
            val id = r[0] as String
            InvoiceView(id, r[1] as String, r[2] as String, r[3] as String, r[4] as String, r[5] as String, (r[6] as BigDecimal).toLong(), r[7] as String, r[8] as Long, txnsByInv[id].orEmpty(), id in refundedIds)
        }
    }

    private fun java.sql.ResultSet.row(): Array<Any?> = arrayOf(getString(1), getString(2), getString(3), getString(4), getString(5), getString(6), getBigDecimal(7), getString(8), getUtcMillis("ThoiDiemTao") ?: 0L)

    suspend fun forPatient(patientId: String): List<InvoiceView> =
        build(DbHelper.query("$select WHERE hs.MaBenhNhan = ? AND h.TrangThai = 'ISSUED' ORDER BY h.ThoiDiemTao DESC", patientId) { it.row() })

    suspend fun forAppointment(appointmentId: String): InvoiceView? =
        build(DbHelper.query("$select WHERE h.MaLichKham = ?", appointmentId) { it.row() }).firstOrNull()

    /** Hóa đơn gần đây cho quầy thu (lọc theo tên / mã lịch / số hóa đơn). */
    suspend fun recent(query: String, limit: Int = 30): List<InvoiceView> {
        val like = "%" + query.trim() + "%"
        return build(DbHelper.query(
            "SELECT TOP ($limit) * FROM ($select WHERE h.TrangThai = 'ISSUED' AND (? = '' OR nd.HoTen LIKE ? OR h.SoHoaDon LIKE ? OR h.MaLichKham LIKE ?)) x ORDER BY ThoiDiemTao DESC",
            query.trim(), like, like, like
        ) { it.row() })
    }

    // ------------------------------------------------------------------ VNPAY (bệnh nhân)

    /** Bắt đầu thanh toán VNPAY: dùng lại giao dịch đang chờ nếu có để bấm nhiều lần vẫn chỉ MỘT giao dịch. */
    suspend fun startVnPay(patientId: String, invoiceId: String, ip: String = "127.0.0.1"): PayStart {
        val cfg = vnPayConfig()
        if (!cfg.isConfigured) return PayStart.NotConfigured
        val txn = DbHelper.transaction { tx ->
            val inv = tx.query("$select WHERE h.MaHoaDon = ? AND hs.MaBenhNhan = ?", invoiceId, patientId) { it.row() }.firstOrNull()
                ?: return@transaction PayStart.NotAllowed("Không tìm thấy hóa đơn của bạn.")
            if (inv[7] != "ISSUED") return@transaction PayStart.NotAllowed("Hóa đơn không còn hiệu lực.")
            val amount = (inv[6] as BigDecimal).toLong()
            if (amount <= 0) return@transaction PayStart.NotAllowed("Hóa đơn không có khoản phải thu.")
            // khóa hóa đơn để hai lần bấm cùng lúc không tạo hai giao dịch
            tx.query("SELECT 1 FROM dbo.HoaDon WITH (UPDLOCK, HOLDLOCK) WHERE MaHoaDon = ?", invoiceId) { it.getInt(1) }
            if (tx.query("SELECT 1 FROM dbo.ThanhToan WHERE MaHoaDon = ? AND TrangThai = 'SUCCEEDED'", invoiceId) { it.getInt(1) }.isNotEmpty()) return@transaction PayStart.AlreadyPaid
            val pending = tx.query(
                "SELECT TOP 1 MaThanhToan, KenhThanhToan, SoTien, TrangThai, ThoiDiemTao, ThoiDiemThanhToan, LyDoThatBai FROM dbo.ThanhToan WHERE MaHoaDon = ? AND TrangThai = 'PENDING' AND KenhThanhToan = 'VNPAY_SANDBOX' AND ThoiDiemTao > DATEADD(MINUTE, -15, SYSUTCDATETIME()) ORDER BY ThoiDiemTao DESC", invoiceId
            ) { PaymentTxn(it.getString(1), it.getString(2), it.getBigDecimal(3).toLong(), it.getString(4), it.getUtcMillis("ThoiDiemTao") ?: 0L, null, null) }.firstOrNull()
            if (pending != null) return@transaction PayStart.Ready(pending, "")
            // giao dịch chờ đã quá 15 phút: đóng lại rồi tạo mới
            tx.execute("UPDATE dbo.ThanhToan SET TrangThai = 'CANCELLED', LyDoThatBai = N'Quá hạn thanh toán' WHERE MaHoaDon = ? AND TrangThai = 'PENDING'", invoiceId)
            val id = Ids.next("TT")
            tx.execute(
                "INSERT dbo.ThanhToan (MaThanhToan, MaHoaDon, KenhThanhToan, MaThamChieuCongThanhToan, KhoaXuLyMotLan, SoTien, TrangThai) VALUES (?,?,'VNPAY_SANDBOX',?,?,?,'PENDING')",
                id, invoiceId, id, "VNPAY-$id", amount
            )
            nhatKy.logIn(tx, patientId, "ThanhToan", id, "START_VNPAY", newData = mapOf("so_tien" to amount))
            PayStart.Ready(PaymentTxn(id, "VNPAY_SANDBOX", amount, "PENDING", System.currentTimeMillis(), null, null), "")
        }
        if (txn !is PayStart.Ready) return txn
        val url = VnPay.buildPaymentUrl(cfg, txn.txn.id, txn.txn.amount, "Thanh toan hoa don ${txn.txn.id}", ip)
        return PayStart.Ready(txn.txn, url)
    }

    /**
     * Xử lý URL trả về từ VNPAY: kiểm chữ ký, số tiền và giao dịch; ghi SUCCEEDED đúng MỘT lần. Mở lại URL → [PayOutcome.AlreadyProcessed].
     */
    suspend fun handleVnPayReturn(patientId: String, params: Map<String, String>): PayOutcome {
        val cfg = vnPayConfig()
        return when (val r = VnPay.verifyReturn(cfg, params)) {
            VnPayReturn.Invalid -> PayOutcome.Rejected("Phản hồi từ cổng thanh toán không hợp lệ.")
            is VnPayReturn.Failed -> {
                DbHelper.execute(
                    "UPDATE dbo.ThanhToan SET TrangThai = 'FAILED', LyDoThatBai = ? WHERE MaThanhToan = ? AND TrangThai = 'PENDING'", "Cổng trả mã ${r.code}", r.txnRef
                )
                PayOutcome.Failed(if (r.code == "24") "Bạn đã hủy giao dịch." else "Thanh toán không thành công (mã ${r.code}).")
            }
            is VnPayReturn.Success -> DbHelper.transaction { tx ->
                val row = tx.query(
                    """SELECT t.TrangThai, t.SoTien, t.MaHoaDon, hs.MaBenhNhan FROM dbo.ThanhToan t WITH (UPDLOCK) JOIN dbo.HoaDon h ON h.MaHoaDon = t.MaHoaDon
                       JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy
                       WHERE t.MaThanhToan = ? AND t.KenhThanhToan = 'VNPAY_SANDBOX'""", r.txnRef
                ) { arrayOf(it.getString(1), it.getBigDecimal(2).toLong(), it.getString(3), it.getString(4)) }.firstOrNull()
                    ?: return@transaction PayOutcome.Rejected("Không tìm thấy giao dịch.")
                if (row[3] != patientId) return@transaction PayOutcome.Rejected("Giao dịch không thuộc tài khoản này.")
                if (row[0] == "SUCCEEDED") return@transaction PayOutcome.AlreadyProcessed
                if (row[1] != r.amountVnd) return@transaction PayOutcome.Rejected("Số tiền không khớp, giao dịch không được ghi nhận.")
                if (tx.query("SELECT 1 FROM dbo.ThanhToan WHERE MaHoaDon = ? AND TrangThai = 'SUCCEEDED'", row[2]) { it.getInt(1) }.isNotEmpty())
                    return@transaction PayOutcome.AlreadyProcessed   // hóa đơn đã trả bằng kênh khác
                tx.execute(
                    "UPDATE dbo.ThanhToan SET TrangThai = 'SUCCEEDED', ThoiDiemThanhToan = SYSUTCDATETIME(), MaGiaoDichCongThanhToan = ?, LyDoThatBai = NULL WHERE MaThanhToan = ?", r.gatewayTxnNo.ifBlank { null }, r.txnRef
                )
                thongBao.createIn(tx, patientId, ThongBaoType.PAYMENT, "Thanh toán thành công", "Đã ghi nhận ${formatVnd(r.amountVnd)} cho hóa đơn của bạn.", dedupKey = "PAY-OK-${r.txnRef}")
                nhatKy.logIn(tx, patientId, "ThanhToan", r.txnRef, "VNPAY_SUCCEEDED", newData = mapOf("so_tien" to r.amountVnd))
                PayOutcome.Paid(row[2] as String)
            }
        }
    }

    // ------------------------------------------------------------------ quầy (lễ tân, LT09)

    /** Ghi nhận thu tiền mặt tại quầy (mô phỏng). Khóa "CASH-<hóa đơn>" duy nhất: bấm hai lần chỉ có MỘT khoản thu. */
    suspend fun recordCash(staffId: String, invoiceId: String): PayOutcome = DbHelper.transaction { tx ->
        val amount = tx.query("SELECT SoTienPhaiThu FROM dbo.HoaDon WITH (UPDLOCK, HOLDLOCK) WHERE MaHoaDon = ? AND TrangThai = 'ISSUED'", invoiceId) { it.getBigDecimal(1).toLong() }.firstOrNull()
            ?: return@transaction PayOutcome.Rejected("Không tìm thấy hóa đơn còn hiệu lực.")
        if (amount <= 0) return@transaction PayOutcome.Rejected("Hóa đơn không có khoản phải thu.")
        if (tx.query("SELECT 1 FROM dbo.ThanhToan WHERE MaHoaDon = ? AND TrangThai = 'SUCCEEDED'", invoiceId) { it.getInt(1) }.isNotEmpty()) return@transaction PayOutcome.AlreadyProcessed
        tx.execute("UPDATE dbo.ThanhToan SET TrangThai = 'CANCELLED', LyDoThatBai = N'Thu tại quầy' WHERE MaHoaDon = ? AND TrangThai = 'PENDING'", invoiceId)
        val id = Ids.next("TT")
        tx.execute(
            "INSERT dbo.ThanhToan (MaThanhToan, MaHoaDon, KenhThanhToan, KhoaXuLyMotLan, SoTien, TrangThai, MaNguoiThuTien, ThoiDiemThanhToan) VALUES (?,?,'CASH_SIMULATED',?,?,'SUCCEEDED',?,SYSUTCDATETIME())",
            id, invoiceId, "CASH-$invoiceId", amount, staffId
        )
        tx.query("SELECT hs.MaBenhNhan FROM dbo.HoaDon h JOIN dbo.LichKham l ON l.MaLichKham = h.MaLichKham JOIN dbo.HoSoThaiKy hs ON hs.MaHoSoThaiKy = l.MaHoSoThaiKy WHERE h.MaHoaDon = ?", invoiceId) { it.getString(1) }
            .firstOrNull()?.let { thongBao.createIn(tx, it, ThongBaoType.PAYMENT, "Đã thu tiền tại quầy", "Đã ghi nhận ${formatVnd(amount)} cho hóa đơn của bạn.", dedupKey = "PAY-CASH-$invoiceId") }
        nhatKy.logIn(tx, staffId, "ThanhToan", id, "RECORD_CASH", newData = mapOf("so_tien" to amount))
        PayOutcome.Paid(invoiceId)
    }

    /** Đóng giao dịch VNPAY treo quá 15 phút (đối chiếu): lý do bắt buộc. */
    suspend fun closeStale(staffId: String, paymentId: String, reason: String): ChangeResult {
        if (reason.isBlank()) return ChangeResult.NotAllowed("Nhập lý do đóng giao dịch.")
        return DbHelper.transaction { tx ->
            val n = tx.execute(
                "UPDATE dbo.ThanhToan SET TrangThai = 'CANCELLED', LyDoThatBai = ? WHERE MaThanhToan = ? AND TrangThai = 'PENDING' AND ThoiDiemTao < DATEADD(MINUTE, -15, SYSUTCDATETIME())", reason.trim().take(450), paymentId
            )
            if (n == 0) return@transaction ChangeResult.NotAllowed("Chỉ đóng được giao dịch đang chờ quá 15 phút.")
            nhatKy.logIn(tx, staffId, "ThanhToan", paymentId, "CLOSE_STALE", reason = reason.trim().take(450))
            ChangeResult.Success
        }
    }
}
