package com.example.app_thongtinyte.core.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Tạo mã QR (ZXing). Nội dung QR chỉ là token ngẫu nhiên của lịch khám (LichKham.MaBamQR dạng hex),
 * KHÔNG nhúng thông tin bệnh án.
 */
object QrUtil {
    fun matrix(content: String, size: Int = 512): BitMatrix =
        QRCodeWriter().encode(
            content, BarcodeFormat.QR_CODE, size, size,
            mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 1)
        )

    fun bitmap(content: String, size: Int = 512, dark: Int = Color.BLACK, light: Int = Color.WHITE): Bitmap {
        val m = matrix(content, size)
        val pixels = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) dark else light }
        return Bitmap.createBitmap(pixels, m.width, m.height, Bitmap.Config.ARGB_8888)
    }
}
