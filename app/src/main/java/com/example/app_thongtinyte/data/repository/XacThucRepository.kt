package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.Ids
import java.security.MessageDigest
import java.security.SecureRandom

sealed interface AuthStep {
    /** Đã tạo mã xác thực MÔ PHỎNG (không gửi email/SMS thật): [code] được hiện trên màn hình. */
    data class CodeIssued(val code: String) : AuthStep
    data object Done : AuthStep
    data class NotAllowed(val message: String) : AuthStep
}

/**
 * Xác thực tài khoản bệnh nhân (BN02): đăng ký (có mã xác thực), khôi phục mật khẩu, liên kết hồ sơ tạo tại quầy bằng mã của lễ tân.
 * Mã 6 số chỉ lưu dạng SHA-256, hết hạn sau 10 phút (mã liên kết: 24 giờ), sai quá 5 lần thì vô hiệu. Mã được HIỆN trên màn hình (mô phỏng OTP).
 */
class XacThucRepository(private val nhatKy: NhatKyRepository = NhatKyRepository()) {
    companion object { const val MAX_WRONG = 5; const val MIN_PASSWORD = 6 }

    private fun newCode() = "%06d".format(SecureRandom().nextInt(1_000_000))
    private fun hash(code: String) = MessageDigest.getInstance("SHA-256").digest(code.toByteArray(Charsets.UTF_8))
    private val emailRegex = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    private fun clean(phone: String) = phone.replace(" ", "")

    private fun issue(tx: DbHelper.Tx, userId: String, type: String, minutes: Int): String {
        val code = newCode()
        tx.execute("UPDATE dbo.MaXacThuc SET ThoiDiemDaDung = SYSUTCDATETIME() WHERE MaNguoiDung = ? AND LoaiMa = ? AND ThoiDiemDaDung IS NULL", userId, type)
        tx.execute("INSERT dbo.MaXacThuc (MaXacThuc, MaNguoiDung, LoaiMa, MaBamXacThuc, ThoiDiemHetHan) VALUES (?,?,?,?,DATEADD(MINUTE, ?, SYSUTCDATETIME()))", Ids.next("MX"), userId, type, hash(code), minutes)
        return code
    }

    /** Kiểm mã: đúng → đánh dấu đã dùng; sai → tăng số lần sai. Trả null nếu đúng, ngược lại thông báo lỗi. */
    private fun consume(tx: DbHelper.Tx, userId: String, type: String, code: String): String? {
        val row = tx.query(
            "SELECT TOP 1 MaXacThuc, MaBamXacThuc, SoLanSai, CASE WHEN ThoiDiemHetHan > SYSUTCDATETIME() THEN 1 ELSE 0 END FROM dbo.MaXacThuc WITH (UPDLOCK) WHERE MaNguoiDung = ? AND LoaiMa = ? AND ThoiDiemDaDung IS NULL ORDER BY ThoiDiemTao DESC", userId, type
        ) { arrayOf(it.getString(1), it.getBytes(2), it.getInt(3), it.getInt(4)) }.firstOrNull() ?: return "Mã không hợp lệ hoặc đã hết hạn. Hãy yêu cầu mã mới."
        if (row[3] == 0 || (row[2] as Int) >= MAX_WRONG) return "Mã đã hết hạn hoặc bị khóa do nhập sai nhiều lần. Hãy yêu cầu mã mới."
        if (!MessageDigest.isEqual(row[1] as ByteArray, hash(code.trim()))) {
            tx.execute("UPDATE dbo.MaXacThuc SET SoLanSai = SoLanSai + 1 WHERE MaXacThuc = ?", row[0])
            return "Mã chưa đúng (còn ${MAX_WRONG - (row[2] as Int) - 1} lần thử)."
        }
        tx.execute("UPDATE dbo.MaXacThuc SET ThoiDiemDaDung = SYSUTCDATETIME() WHERE MaXacThuc = ?", row[0])
        return null
    }

    private fun checkPassword(p: String): String? = if (p.length < MIN_PASSWORD) "Mật khẩu tối thiểu $MIN_PASSWORD ký tự." else null

    // ------------------------------------------------------------------ đăng ký

    /** Bước 1: tạo tài khoản CHƯA kích hoạt và phát mã xác thực. Số điện thoại đã có hồ sơ tại quầy phải dùng mã liên kết. */
    suspend fun startRegister(email: String, name: String, phone: String, password: String): AuthStep {
        val ph = clean(phone)
        if (!emailRegex.matches(email.trim())) return AuthStep.NotAllowed("Email không hợp lệ.")
        if (name.trim().length < 2) return AuthStep.NotAllowed("Nhập họ tên.")
        if (!Regex("^[0-9]{9,11}$").matches(ph)) return AuthStep.NotAllowed("Số điện thoại gồm 9–11 chữ số.")
        checkPassword(password)?.let { return AuthStep.NotAllowed(it) }
        return DbHelper.transaction { tx ->
            val byPhone = tx.query("SELECT MaNguoiDung, TrangThai, VaiTro, MatKhauBam FROM dbo.NguoiDung WITH (UPDLOCK) WHERE SoDienThoai = ?", ph) { arrayOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4)) }.firstOrNull()
            val byEmail = tx.query("SELECT MaNguoiDung, TrangThai FROM dbo.NguoiDung WHERE ThuDienTu = ?", email.trim()) { it.getString(1) to it.getString(2) }.firstOrNull()
            if (byPhone != null && (byPhone[2] != "PATIENT" || byPhone[1] != "INACTIVE")) return@transaction AuthStep.NotAllowed("Số điện thoại này đã có tài khoản.")
            if (byPhone != null && byPhone[3] == null) return@transaction AuthStep.NotAllowed("Số điện thoại này đã có hồ sơ tại quầy. Hãy dùng mã liên kết do lễ tân cấp.")
            if (byEmail != null && byEmail.first != byPhone?.get(0)) return@transaction AuthStep.NotAllowed("Email này đã được dùng.")
            val id = byPhone?.get(0) ?: Ids.next("BN").also {
                tx.execute("INSERT dbo.NguoiDung (MaNguoiDung, MaTraCuu, HoTen, SoDienThoai, ThuDienTu, MatKhauBam, VaiTro, TrangThai) VALUES (?,?,?,?,?,?,'PATIENT','INACTIVE')", it, it, name.trim().take(100), ph, email.trim(), AuthRepository.sha256Hex(password))
                tx.execute("INSERT dbo.BenhNhan (MaBenhNhan) VALUES (?)", it)
            }
            if (byPhone != null) tx.execute("UPDATE dbo.NguoiDung SET HoTen = ?, ThuDienTu = ?, MatKhauBam = ? WHERE MaNguoiDung = ?", name.trim().take(100), email.trim(), AuthRepository.sha256Hex(password), id)
            nhatKy.logIn(tx, id, "NguoiDung", id, "REGISTER_START")
            AuthStep.CodeIssued(issue(tx, id, "REGISTER", 10))
        }
    }

    /** Bước 2: nhập mã → kích hoạt tài khoản. */
    suspend fun verifyRegister(phone: String, code: String): AuthStep = DbHelper.transaction { tx ->
        val id = tx.query("SELECT MaNguoiDung FROM dbo.NguoiDung WHERE SoDienThoai = ? AND VaiTro = 'PATIENT' AND TrangThai = 'INACTIVE' AND MatKhauBam IS NOT NULL", clean(phone)) { it.getString(1) }.firstOrNull()
            ?: return@transaction AuthStep.NotAllowed("Không có đăng ký nào đang chờ xác thực cho số này.")
        consume(tx, id, "REGISTER", code)?.let { return@transaction AuthStep.NotAllowed(it) }
        tx.execute("UPDATE dbo.NguoiDung SET TrangThai = 'ACTIVE', ThoiDiemCapNhat = SYSUTCDATETIME() WHERE MaNguoiDung = ?", id)
        nhatKy.logIn(tx, id, "NguoiDung", id, "REGISTER_DONE")
        AuthStep.Done
    }

    // ------------------------------------------------------------------ khôi phục mật khẩu

    suspend fun startRecover(identifier: String): AuthStep {
        val key = identifier.trim()
        return DbHelper.transaction { tx ->
            val id = tx.query("SELECT MaNguoiDung FROM dbo.NguoiDung WHERE VaiTro = 'PATIENT' AND TrangThai = 'ACTIVE' AND (SoDienThoai = ? OR ThuDienTu = ?)", clean(key), key) { it.getString(1) }.firstOrNull()
                ?: return@transaction AuthStep.NotAllowed("Không tìm thấy tài khoản bệnh nhân đang hoạt động với thông tin này.")
            nhatKy.logIn(tx, id, "NguoiDung", id, "RECOVER_START")
            AuthStep.CodeIssued(issue(tx, id, "RECOVER", 10))
        }
    }

    suspend fun finishRecover(identifier: String, code: String, newPassword: String): AuthStep {
        checkPassword(newPassword)?.let { return AuthStep.NotAllowed(it) }
        val key = identifier.trim()
        return DbHelper.transaction { tx ->
            val id = tx.query("SELECT MaNguoiDung FROM dbo.NguoiDung WHERE VaiTro = 'PATIENT' AND TrangThai = 'ACTIVE' AND (SoDienThoai = ? OR ThuDienTu = ?)", clean(key), key) { it.getString(1) }.firstOrNull()
                ?: return@transaction AuthStep.NotAllowed("Không tìm thấy tài khoản.")
            consume(tx, id, "RECOVER", code)?.let { return@transaction AuthStep.NotAllowed(it) }
            tx.execute("UPDATE dbo.NguoiDung SET MatKhauBam = ?, ThoiDiemCapNhat = SYSUTCDATETIME() WHERE MaNguoiDung = ?", AuthRepository.sha256Hex(newPassword), id)
            nhatKy.logIn(tx, id, "NguoiDung", id, "RECOVER_DONE")
            AuthStep.Done
        }
    }

    // ------------------------------------------------------------------ liên kết hồ sơ tạo tại quầy (mã do lễ tân cấp ở LT05)

    suspend fun claimLink(phone: String, code: String, email: String?, password: String): AuthStep {
        checkPassword(password)?.let { return AuthStep.NotAllowed(it) }
        if (!email.isNullOrBlank() && !emailRegex.matches(email.trim())) return AuthStep.NotAllowed("Email không hợp lệ.")
        return DbHelper.transaction { tx ->
            val id = tx.query("SELECT MaNguoiDung FROM dbo.NguoiDung WITH (UPDLOCK) WHERE SoDienThoai = ? AND VaiTro = 'PATIENT' AND TrangThai = 'INACTIVE' AND MatKhauBam IS NULL", clean(phone)) { it.getString(1) }.firstOrNull()
                ?: return@transaction AuthStep.NotAllowed("Không có hồ sơ tại quầy nào đang chờ liên kết với số này.")
            if (!email.isNullOrBlank() && tx.query("SELECT 1 FROM dbo.NguoiDung WHERE ThuDienTu = ?", email.trim()) { it.getInt(1) }.isNotEmpty()) return@transaction AuthStep.NotAllowed("Email này đã được dùng.")
            consume(tx, id, "LINK", code)?.let { return@transaction AuthStep.NotAllowed(it) }
            tx.execute("UPDATE dbo.NguoiDung SET MatKhauBam = ?, ThuDienTu = COALESCE(?, ThuDienTu), TrangThai = 'ACTIVE', ThoiDiemCapNhat = SYSUTCDATETIME() WHERE MaNguoiDung = ?", AuthRepository.sha256Hex(password), email?.trim()?.ifEmpty { null }, id)
            nhatKy.logIn(tx, id, "NguoiDung", id, "LINK_DONE")
            AuthStep.Done
        }
    }
}
