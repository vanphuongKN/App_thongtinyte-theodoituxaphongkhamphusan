package com.example.app_thongtinyte.core.payment

import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Cấu hình cổng VNPAY Sandbox, đọc từ bảng CauHinhPhongKham (KHÔNG ghi mã bí mật trong mã nguồn). */
data class VnPayConfig(val tmnCode: String, val hashSecret: String, val payUrl: String, val returnUrl: String, val simulated: Boolean = false) {
    val isConfigured: Boolean get() = tmnCode.isNotBlank() && hashSecret.isNotBlank()
}

/** Cổng MÔ PHỎNG nội bộ (không gọi mạng, không tiền thật): dùng khi phòng khám chưa nhập mã VNPAY Sandbox. Khóa này KHÔNG phải khóa thật. */
val DEMO_GATEWAY = VnPayConfig("ANTAM-DEMO", "antam-demo-gateway-not-a-real-secret", "demo://gateway", "https://antam.local/vnpay_return", simulated = true)

/** Thẻ thử và OTP của cổng MÔ PHỎNG (giống thẻ thử của VNPAY Sandbox): chỉ nhập đúng cả hai mới thanh toán thành công. */
const val SIM_CARD = "9704198526191432198"
const val SIM_OTP = "123456"

/** Kết quả trả về từ cổng sau khi đã kiểm chữ ký. */
sealed interface VnPayReturn {
    data class Success(val txnRef: String, val gatewayTxnNo: String, val amountVnd: Long) : VnPayReturn
    data class Failed(val txnRef: String, val code: String) : VnPayReturn
    /** Chữ ký sai / thiếu tham số: KHÔNG ghi nhận gì. */
    data object Invalid : VnPayReturn
}

/**
 * VNPAY Sandbox (phiên bản 2.1.0): dựng URL thanh toán có chữ ký HMAC-SHA512 và kiểm chữ ký URL trả về.
 * Chỉ là phần thuần (không I/O) để kiểm thử được bằng JVM.
 */
object VnPay {
    private fun enc(s: String) = URLEncoder.encode(s, "US-ASCII")

    private fun hmac(secret: String, data: String): String {
        val mac = Mac.getInstance("HmacSHA512")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA512"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun signable(params: Map<String, String>): String =
        params.filterKeys { it != "vnp_SecureHash" && it != "vnp_SecureHashType" }.filterValues { it.isNotEmpty() }
            .toSortedMap().entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }

    /** Chữ ký HMAC-SHA512 của một bộ tham số (dùng dựng URL và để kiểm thử giả lập cổng trả về). */
    fun sign(cfg: VnPayConfig, params: Map<String, String>): String = hmac(cfg.hashSecret, signable(params))

    fun buildPaymentUrl(cfg: VnPayConfig, txnRef: String, amountVnd: Long, orderInfo: String, ip: String, nowMillis: Long = System.currentTimeMillis()): String {
        val vn = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")
        val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US).apply { timeZone = vn }
        val params = mapOf(
            "vnp_Version" to "2.1.0", "vnp_Command" to "pay", "vnp_TmnCode" to cfg.tmnCode, "vnp_Amount" to (amountVnd * 100).toString(),
            "vnp_CurrCode" to "VND", "vnp_TxnRef" to txnRef, "vnp_OrderInfo" to orderInfo, "vnp_OrderType" to "other", "vnp_Locale" to "vn",
            "vnp_ReturnUrl" to cfg.returnUrl, "vnp_IpAddr" to ip, "vnp_CreateDate" to fmt.format(Date(nowMillis)),
            "vnp_ExpireDate" to fmt.format(Date(nowMillis + 15 * 60_000L)),
        )
        val query = signable(params)
        return cfg.payUrl + "?" + query + "&vnp_SecureHash=" + hmac(cfg.hashSecret, query)
    }

    /** Kiểm URL trả về (đã tách tham số). Sai chữ ký → [VnPayReturn.Invalid]. */
    fun verifyReturn(cfg: VnPayConfig, params: Map<String, String>): VnPayReturn {
        val given = params["vnp_SecureHash"] ?: return VnPayReturn.Invalid
        if (!cfg.isConfigured || !hmac(cfg.hashSecret, signable(params)).equals(given, ignoreCase = true)) return VnPayReturn.Invalid
        val ref = params["vnp_TxnRef"] ?: return VnPayReturn.Invalid
        val amount = params["vnp_Amount"]?.toLongOrNull()?.div(100) ?: return VnPayReturn.Invalid
        val ok = params["vnp_ResponseCode"] == "00" && (params["vnp_TransactionStatus"] ?: "00") == "00"
        return if (ok) VnPayReturn.Success(ref, params["vnp_TransactionNo"].orEmpty(), amount) else VnPayReturn.Failed(ref, params["vnp_ResponseCode"].orEmpty())
    }

    /** Tách query của URL trả về thành map (đã giải mã). */
    fun parseQuery(url: String): Map<String, String> =
        url.substringAfter('?', "").split('&').filter { it.contains('=') }
            .associate { java.net.URLDecoder.decode(it.substringBefore('='), "UTF-8") to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }
}
