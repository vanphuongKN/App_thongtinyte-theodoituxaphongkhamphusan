package com.example.app_thongtinyte.core.util

import java.security.SecureRandom

/** Sinh mã khóa chính dạng chuỗi (cột VARCHAR(50), không tự tăng). Ví dụ: "TB-LX3F9K2-A7QZ4M". */
object Ids {
    private val random = SecureRandom()
    private const val ALPHABET = "0123456789ABCDEFGHJKLMNPQRSTUVWXYZ"

    fun next(prefix: String): String {
        val time = java.lang.Long.toString(System.currentTimeMillis(), 36).uppercase()
        val salt = CharArray(6) { ALPHABET[random.nextInt(ALPHABET.length)] }.concatToString()
        return "$prefix-$time-$salt"
    }

    /** Token ngẫu nhiên n byte (QR check-in, khóa chống trùng giao dịch...). */
    fun randomBytes(n: Int = 32): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
}
