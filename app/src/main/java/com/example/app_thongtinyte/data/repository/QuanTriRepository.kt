package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getUtcMillis
import java.math.BigDecimal
import java.sql.Timestamp

data class AdminService(val id: String, val name: String, val description: String?, val price: Long, val minutes: Int, val active: Boolean, val doctorCount: Int)
data class DoctorLink(val doctorId: String, val doctorName: String, val enabled: Boolean)
data class AdminMedicine(val id: String, val name: String, val ingredient: String?, val strength: String, val form: String, val unit: String, val active: Boolean)
data class AdminSpecialty(val id: String, val name: String, val active: Boolean)
data class AssignmentRow(val profileId: String, val profileName: String, val patientName: String, val doctorId: String?, val doctorName: String?, val sinceUtc: Long?)
data class ConfigItem(val key: String, val value: String, val description: String)
data class AuditRow(val id: String, val actor: String, val objectName: String, val objectId: String, val action: String, val reason: String?, val createdUtc: Long)
data class AdminOverview(val visits: Int, val collected: Long, val refunded: Long, val net: Long, val pendingRefunds: Int, val reconciledRefunds: Int, val pendingAssign: Int, val pendingContacts: Int, val lockedAccounts: Int, val newPatients: Int = 0)

sealed interface AdminResult {
    data class Done(val extra: String? = null) : AdminResult
    data class NotAllowed(val message: String) : AdminResult
}

/**
 * Các thao tác quản trị: dịch vụ & bảng giá (QTV05), thuốc & chuyên khoa (QTV11), phân công bác sĩ (QTV08), quy tắc phòng khám (QTV12),
 * nhật ký hoạt động (QTV13), tài khoản nhân sự (QTV04) và số liệu tổng quan (QTV02). Mọi thay đổi ghi nhật ký; không xóa dữ liệu, chỉ bật/tắt.
 */
class QuanTriRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val hoanPhi: HoanPhiRepository = HoanPhiRepository(),
) {
    // ------------------------------------------------------------------ QTV05 · dịch vụ & bảng giá

    suspend fun services(): List<AdminService> = DbHelper.query(
        """SELECT d.MaDichVu, d.Ten, d.MoTa, d.DonGia, d.ThoiLuongPhut, d.DangHoatDong,
                  (SELECT COUNT(*) FROM dbo.DichVuBacSi x WHERE x.MaDichVu = d.MaDichVu AND x.DangHoatDong = 1)
           FROM dbo.DichVu d ORDER BY d.DangHoatDong DESC, d.Ten"""
    ) { AdminService(it.getString(1), it.getString(2), it.getString(3), it.getBigDecimal(4).toLong(), it.getInt(5), it.getBoolean(6), it.getInt(7)) }

    /** Thêm (id = null) hoặc sửa dịch vụ. Giá ≥ 0, thời lượng 5–480 phút, tên không trùng. Giá đã chốt trong hóa đơn/lịch cũ KHÔNG đổi. */
    suspend fun saveService(adminId: String, id: String?, name: String, description: String?, price: Long, minutes: Int): AdminResult {
        if (name.isBlank()) return AdminResult.NotAllowed("Nhập tên dịch vụ.")
        if (price < 0) return AdminResult.NotAllowed("Đơn giá không hợp lệ.")
        if (minutes !in 5..480) return AdminResult.NotAllowed("Thời lượng từ 5 đến 480 phút.")
        return DbHelper.transaction { tx ->
            if (tx.query("SELECT 1 FROM dbo.DichVu WHERE Ten = ? AND (? IS NULL OR MaDichVu <> ?)", name.trim(), id, id) { it.getInt(1) }.isNotEmpty())
                return@transaction AdminResult.NotAllowed("Đã có dịch vụ trùng tên.")
            if (id == null) {
                val n = Ids.next("DV")
                tx.execute("INSERT dbo.DichVu (MaDichVu, Ten, MoTa, DonGia, ThoiLuongPhut) VALUES (?,?,?,?,?)", n, name.trim().take(200), description?.trim()?.ifEmpty { null }, BigDecimal.valueOf(price), minutes)
                nhatKy.logIn(tx, adminId, "DichVu", n, "CREATE", newData = mapOf("don_gia" to price))
            } else {
                val old = tx.query("SELECT DonGia FROM dbo.DichVu WHERE MaDichVu = ?", id) { it.getBigDecimal(1).toLong() }.firstOrNull() ?: return@transaction AdminResult.NotAllowed("Không tìm thấy dịch vụ.")
                tx.execute("UPDATE dbo.DichVu SET Ten = ?, MoTa = ?, DonGia = ?, ThoiLuongPhut = ?, ThoiDiemCapNhat = SYSUTCDATETIME() WHERE MaDichVu = ?",
                    name.trim().take(200), description?.trim()?.ifEmpty { null }, BigDecimal.valueOf(price), minutes, id)
                nhatKy.logIn(tx, adminId, "DichVu", id, "UPDATE", oldData = mapOf("don_gia" to old), newData = mapOf("don_gia" to price))
            }
            AdminResult.Done()
        }
    }

    suspend fun setServiceActive(adminId: String, id: String, active: Boolean): AdminResult = toggle(adminId, "DichVu", "MaDichVu", id, active)

    suspend fun doctorLinks(serviceId: String): List<DoctorLink> = DbHelper.query(
        """SELECT b.MaBacSi, n.HoTen, CASE WHEN x.DangHoatDong = 1 THEN 1 ELSE 0 END FROM dbo.BacSi b JOIN dbo.NguoiDung n ON n.MaNguoiDung = b.MaBacSi AND n.TrangThai = 'ACTIVE'
           LEFT JOIN dbo.DichVuBacSi x ON x.MaBacSi = b.MaBacSi AND x.MaDichVu = ? WHERE b.DangHoatDong = 1 ORDER BY n.HoTen""", serviceId
    ) { DoctorLink(it.getString(1), it.getString(2), it.getInt(3) == 1) }

    suspend fun setDoctorLink(adminId: String, serviceId: String, doctorId: String, enabled: Boolean): AdminResult = DbHelper.transaction { tx ->
        val n = tx.execute("UPDATE dbo.DichVuBacSi SET DangHoatDong = ? WHERE MaBacSi = ? AND MaDichVu = ?", enabled, doctorId, serviceId)
        if (n == 0) { if (!enabled) return@transaction AdminResult.Done(); tx.execute("INSERT dbo.DichVuBacSi (MaBacSi, MaDichVu, DangHoatDong) VALUES (?,?,1)", doctorId, serviceId) }
        nhatKy.logIn(tx, adminId, "DichVuBacSi", "$doctorId-$serviceId", if (enabled) "ENABLE" else "DISABLE")
        AdminResult.Done()
    }

    // ------------------------------------------------------------------ QTV11 · thuốc & chuyên khoa

    suspend fun medicines(): List<AdminMedicine> = DbHelper.query("SELECT MaThuoc, Ten, HoatChat, HamLuong, DangBaoChe, DonViTinh, DangHoatDong FROM dbo.Thuoc ORDER BY DangHoatDong DESC, Ten") {
        AdminMedicine(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getString(6), it.getBoolean(7))
    }

    suspend fun saveMedicine(adminId: String, id: String?, name: String, ingredient: String?, strength: String, form: String, unit: String): AdminResult {
        if (name.isBlank() || strength.isBlank() || form.isBlank() || unit.isBlank()) return AdminResult.NotAllowed("Nhập đủ tên, hàm lượng, dạng bào chế và đơn vị.")
        return DbHelper.transaction { tx ->
            if (id == null) {
                val n = Ids.next("T")
                tx.execute("INSERT dbo.Thuoc (MaThuoc, Ten, HoatChat, HamLuong, DangBaoChe, DonViTinh) VALUES (?,?,?,?,?,?)", n, name.trim().take(200), ingredient?.trim()?.ifEmpty { null }, strength.trim().take(100), form.trim().take(100), unit.trim().take(50))
                nhatKy.logIn(tx, adminId, "Thuoc", n, "CREATE")
            } else {
                if (tx.execute("UPDATE dbo.Thuoc SET Ten = ?, HoatChat = ?, HamLuong = ?, DangBaoChe = ?, DonViTinh = ? WHERE MaThuoc = ?", name.trim().take(200), ingredient?.trim()?.ifEmpty { null }, strength.trim().take(100), form.trim().take(100), unit.trim().take(50), id) == 0)
                    return@transaction AdminResult.NotAllowed("Không tìm thấy thuốc.")
                nhatKy.logIn(tx, adminId, "Thuoc", id, "UPDATE")   // đơn đã kê giữ nguyên thông tin chụp lúc kê
            }
            AdminResult.Done()
        }
    }

    suspend fun setMedicineActive(adminId: String, id: String, active: Boolean): AdminResult = toggle(adminId, "Thuoc", "MaThuoc", id, active)

    suspend fun specialties(): List<AdminSpecialty> = DbHelper.query("SELECT MaChuyenKhoa, Ten, DangHoatDong FROM dbo.ChuyenKhoa ORDER BY DangHoatDong DESC, Ten") { AdminSpecialty(it.getString(1), it.getString(2), it.getBoolean(3)) }

    suspend fun saveSpecialty(adminId: String, id: String?, name: String): AdminResult {
        if (name.isBlank()) return AdminResult.NotAllowed("Nhập tên chuyên khoa.")
        return DbHelper.transaction { tx ->
            if (tx.query("SELECT 1 FROM dbo.ChuyenKhoa WHERE Ten = ? AND (? IS NULL OR MaChuyenKhoa <> ?)", name.trim(), id, id) { it.getInt(1) }.isNotEmpty()) return@transaction AdminResult.NotAllowed("Đã có chuyên khoa trùng tên.")
            if (id == null) { val n = Ids.next("CK"); tx.execute("INSERT dbo.ChuyenKhoa (MaChuyenKhoa, Ten) VALUES (?,?)", n, name.trim().take(100)); nhatKy.logIn(tx, adminId, "ChuyenKhoa", n, "CREATE") }
            else { if (tx.execute("UPDATE dbo.ChuyenKhoa SET Ten = ? WHERE MaChuyenKhoa = ?", name.trim().take(100), id) == 0) return@transaction AdminResult.NotAllowed("Không tìm thấy chuyên khoa."); nhatKy.logIn(tx, adminId, "ChuyenKhoa", id, "UPDATE") }
            AdminResult.Done()
        }
    }

    suspend fun setSpecialtyActive(adminId: String, id: String, active: Boolean): AdminResult = toggle(adminId, "ChuyenKhoa", "MaChuyenKhoa", id, active)

    private suspend fun toggle(adminId: String, table: String, keyCol: String, id: String, active: Boolean): AdminResult = DbHelper.transaction { tx ->
        if (tx.execute("UPDATE dbo.$table SET DangHoatDong = ? WHERE $keyCol = ?", active, id) == 0) return@transaction AdminResult.NotAllowed("Không tìm thấy mục cần đổi.")
        nhatKy.logIn(tx, adminId, table, id, if (active) "ENABLE" else "DISABLE")
        AdminResult.Done()
    }

    // ------------------------------------------------------------------ QTV08 · phân công bác sĩ

    suspend fun assignments(): List<AssignmentRow> = DbHelper.query(
        """SELECT h.MaHoSoThaiKy, COALESCE(h.TenHoSo, h.MaHoSoThaiKy), nd.HoTen, p.MaBacSi, bs.HoTen, p.ThoiDiemBatDau
           FROM dbo.HoSoThaiKy h JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
           LEFT JOIN dbo.PhanCongBacSi p ON p.MaHoSoThaiKy = h.MaHoSoThaiKy AND p.ThoiDiemKetThuc IS NULL
           LEFT JOIN dbo.NguoiDung bs ON bs.MaNguoiDung = p.MaBacSi
           WHERE h.TrangThai = 'ACTIVE'
           ORDER BY CASE WHEN EXISTS (SELECT 1 FROM dbo.DeNghiPhanCong d WHERE d.MaHoSoThaiKy = h.MaHoSoThaiKy AND d.TrangThai = 'PENDING') THEN 0 WHEN p.MaBacSi IS NULL THEN 1 ELSE 2 END, nd.HoTen"""
    ) { AssignmentRow(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getUtcMillis("ThoiDiemBatDau")) }

    /** Phân công (hoặc đổi) bác sĩ phụ trách hồ sơ: lý do bắt buộc; phân công cũ được kết thúc, đề nghị đang chờ chuyển sang ASSIGNED. */
    suspend fun assign(adminId: String, profileId: String, doctorId: String, reason: String): AdminResult {
        if (reason.isBlank()) return AdminResult.NotAllowed("Nhập lý do phân công.")
        return DbHelper.transaction { tx ->
            if (tx.query("SELECT 1 FROM dbo.BacSi b JOIN dbo.NguoiDung n ON n.MaNguoiDung = b.MaBacSi WHERE b.MaBacSi = ? AND b.DangHoatDong = 1 AND n.TrangThai = 'ACTIVE'", doctorId) { it.getInt(1) }.isEmpty()) return@transaction AdminResult.NotAllowed("Bác sĩ không còn hoạt động.")
            if (tx.query("SELECT 1 FROM dbo.HoSoThaiKy WHERE MaHoSoThaiKy = ? AND TrangThai = 'ACTIVE'", profileId) { it.getInt(1) }.isEmpty()) return@transaction AdminResult.NotAllowed("Không tìm thấy hồ sơ.")
            val cur = tx.query("SELECT MaBacSi FROM dbo.PhanCongBacSi WITH (UPDLOCK) WHERE MaHoSoThaiKy = ? AND ThoiDiemKetThuc IS NULL", profileId) { it.getString(1) }.firstOrNull()
            if (cur == doctorId) return@transaction AdminResult.NotAllowed("Bác sĩ này đang phụ trách hồ sơ.")
            if (tx.query("SELECT 1 FROM dbo.PhanCongBacSi WHERE MaHoSoThaiKy = ? AND ThoiDiemKetThuc IS NULL AND ThoiDiemBatDau >= CAST(SYSUTCDATETIME() AS DATETIME2(0))", profileId) { it.getInt(1) }.isNotEmpty())
                return@transaction AdminResult.NotAllowed("Hồ sơ vừa được phân công, hãy thử lại sau giây lát.")
            // kết thúc phân công cũ và bắt đầu phân công mới cùng một thời điểm UTC (giữ lịch sử, không xóa)
            val now = tx.query("SELECT CAST(SYSUTCDATETIME() AS DATETIME2(0))") {
                it.getTimestamp(1, java.util.Calendar.getInstance(com.example.app_thongtinyte.core.util.TimeUtil.UTC))
            }.first()
            tx.execute("UPDATE dbo.PhanCongBacSi SET ThoiDiemKetThuc = ? WHERE MaHoSoThaiKy = ? AND ThoiDiemKetThuc IS NULL", now, profileId)
            val id = Ids.next("PC")
            tx.execute("INSERT dbo.PhanCongBacSi (MaPhanCong, MaHoSoThaiKy, MaBacSi, ThoiDiemBatDau, MaNguoiPhanCong, LyDo) VALUES (?,?,?,?,?,?)", id, profileId, doctorId, now, adminId, reason.trim().take(500))
            tx.execute("UPDATE dbo.DeNghiPhanCong SET TrangThai = 'ASSIGNED', MaNguoiXuLy = ?, ThoiDiemXuLy = SYSUTCDATETIME(), MaPhanCong = ? WHERE MaHoSoThaiKy = ? AND TrangThai = 'PENDING'", adminId, id, profileId)
            nhatKy.logIn(tx, adminId, "PhanCongBacSi", id, "ASSIGN", reason = reason.trim().take(500), oldData = mapOf("bac_si" to cur), newData = mapOf("bac_si" to doctorId, "ho_so" to profileId))
            AdminResult.Done()
        }
    }

    // ------------------------------------------------------------------ QTV12 · quy tắc phòng khám

    /** Quy tắc hiển thị được (ẩn khóa bí mật cổng thanh toán). */
    suspend fun rules(): List<ConfigItem> = DbHelper.query(
        "SELECT KhoaCauHinh, GiaTriCauHinh, MoTa FROM dbo.CauHinhPhongKham WHERE KhoaCauHinh NOT LIKE '%SECRET%' AND KhoaCauHinh NOT LIKE 'VNPAY_%' ORDER BY KhoaCauHinh"
    ) { ConfigItem(it.getString(1), it.getString(2), it.getString(3)) }

    private val intRanges = mapOf("BOOKING_MIN_HOURS" to 0..72, "CANCEL_BEFORE_HOURS" to 0..72, "RESCHEDULE_BEFORE_HOURS" to 0..72, "FORM_DEADLINE_HOURS" to 1..72, "DOCTOR_REPLY_DAYS" to 1..14)

    suspend fun updateRule(adminId: String, key: String, value: String): AdminResult {
        val v = value.trim()
        if (v.isEmpty()) return AdminResult.NotAllowed("Nhập giá trị.")
        intRanges[key]?.let { r -> val n = v.toIntOrNull(); if (n == null || n !in r) return AdminResult.NotAllowed("Giá trị phải là số từ ${r.first} đến ${r.last}.") }
        if (key == "CLINIC_PHONE" && !Regex("^[0-9 ().+-]{8,20}$").matches(v)) return AdminResult.NotAllowed("Số điện thoại không hợp lệ.")
        if (key.contains("SECRET") || key.startsWith("VNPAY_")) return AdminResult.NotAllowed("Khóa này không sửa trong ứng dụng.")
        return DbHelper.transaction { tx ->
            val old = tx.query("SELECT GiaTriCauHinh FROM dbo.CauHinhPhongKham WHERE KhoaCauHinh = ?", key) { it.getString(1) }.firstOrNull() ?: return@transaction AdminResult.NotAllowed("Không tìm thấy quy tắc.")
            tx.execute("UPDATE dbo.CauHinhPhongKham SET GiaTriCauHinh = ?, MaNguoiCapNhat = ?, ThoiDiemCapNhat = SYSUTCDATETIME() WHERE KhoaCauHinh = ?", v.take(1000), adminId, key)
            nhatKy.logIn(tx, adminId, "CauHinhPhongKham", key, "UPDATE", oldData = mapOf("gia_tri" to old), newData = mapOf("gia_tri" to v))
            AdminResult.Done()
        }
    }

    // ------------------------------------------------------------------ QTV13 · nhật ký hoạt động

    suspend fun audit(query: String, limit: Int = 100): List<AuditRow> {
        val like = "%" + query.trim() + "%"
        return DbHelper.query(
            """SELECT TOP ($limit) l.MaNhatKy, COALESCE(n.HoTen, N'Hệ thống'), l.TenDoiTuong, l.MaDoiTuong, l.HanhDong, l.LyDo, l.ThoiDiemTao
               FROM dbo.NhatKyHeThong l LEFT JOIN dbo.NguoiDung n ON n.MaNguoiDung = l.MaNguoiThucHien
               WHERE (? = '' OR l.TenDoiTuong LIKE ? OR l.HanhDong LIKE ? OR n.HoTen LIKE ? OR l.MaDoiTuong LIKE ?) ORDER BY l.ThoiDiemTao DESC, l.MaNhatKy DESC""",
            query.trim(), like, like, like, like
        ) { AuditRow(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getString(6), it.getUtcMillis("ThoiDiemTao") ?: 0L) }
    }

    // ------------------------------------------------------------------ QTV04 · tài khoản nhân sự

    /** Cấp tài khoản nhân sự mới. Trả mật khẩu tạm MỘT lần (DB chỉ lưu băm). Bác sĩ cần chọn chuyên khoa. */
    suspend fun createStaff(adminId: String, role: String, name: String, phone: String, email: String?, specialtyId: String?): AdminResult {
        if (role !in listOf("DOCTOR", "RECEPTION", "ADMIN")) return AdminResult.NotAllowed("Chọn vai trò.")
        if (name.trim().length < 2) return AdminResult.NotAllowed("Nhập họ tên.")
        val ph = phone.replace(" ", "")
        if (!Regex("^[0-9]{9,11}$").matches(ph)) return AdminResult.NotAllowed("Số điện thoại gồm 9–11 chữ số.")
        if (!email.isNullOrBlank() && !Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(email.trim())) return AdminResult.NotAllowed("Email không hợp lệ.")
        val temp = tempPassword()
        val prefix = when (role) { "DOCTOR" -> "BS"; "RECEPTION" -> "LT"; else -> "AD" }
        return DbHelper.transaction { tx ->
            if (tx.query("SELECT 1 FROM dbo.NguoiDung WHERE SoDienThoai = ?", ph) { it.getInt(1) }.isNotEmpty()) return@transaction AdminResult.NotAllowed("Số điện thoại đã có tài khoản.")
            if (!email.isNullOrBlank() && tx.query("SELECT 1 FROM dbo.NguoiDung WHERE ThuDienTu = ?", email.trim()) { it.getInt(1) }.isNotEmpty()) return@transaction AdminResult.NotAllowed("Email đã có tài khoản.")
            val id = Ids.next(prefix)
            tx.execute("INSERT dbo.NguoiDung (MaNguoiDung, MaTraCuu, HoTen, SoDienThoai, ThuDienTu, MatKhauBam, VaiTro) VALUES (?,?,?,?,?,?,?)", id, id, name.trim().take(100), ph, email?.trim()?.ifEmpty { null }, AuthRepository.sha256Hex(temp), role)
            if (role == "DOCTOR") tx.execute("INSERT dbo.BacSi (MaBacSi, MaChuyenKhoa) VALUES (?,?)", id, specialtyId)
            nhatKy.logIn(tx, adminId, "NguoiDung", id, "CREATE_STAFF", newData = mapOf("vai_tro" to role))
            AdminResult.Done("$id|$temp")
        }
    }

    /** Khóa / mở khóa tài khoản (khóa cần lý do; không tự khóa mình). */
    suspend fun setAccountStatus(adminId: String, id: String, lock: Boolean, reason: String?): AdminResult {
        if (lock && reason.isNullOrBlank()) return AdminResult.NotAllowed("Nhập lý do khóa tài khoản.")
        if (lock && id == adminId) return AdminResult.NotAllowed("Không thể tự khóa tài khoản của mình.")
        return DbHelper.transaction { tx ->
            val n = tx.execute("UPDATE dbo.NguoiDung SET TrangThai = ?, ThoiDiemCapNhat = SYSUTCDATETIME() WHERE MaNguoiDung = ? AND VaiTro IN ('DOCTOR','RECEPTION','ADMIN')", if (lock) "LOCKED" else "ACTIVE", id)
            if (n == 0) return@transaction AdminResult.NotAllowed("Không tìm thấy tài khoản nhân sự.")
            nhatKy.logIn(tx, adminId, "NguoiDung", id, if (lock) "LOCK" else "UNLOCK", reason = reason?.trim()?.take(500))
            AdminResult.Done()
        }
    }

    /** Đặt lại mật khẩu: sinh mật khẩu tạm trả MỘT lần. */
    suspend fun resetPassword(adminId: String, id: String): AdminResult {
        val temp = tempPassword()
        return DbHelper.transaction { tx ->
            if (tx.execute("UPDATE dbo.NguoiDung SET MatKhauBam = ?, ThoiDiemCapNhat = SYSUTCDATETIME() WHERE MaNguoiDung = ? AND VaiTro IN ('DOCTOR','RECEPTION','ADMIN')", AuthRepository.sha256Hex(temp), id) == 0)
                return@transaction AdminResult.NotAllowed("Không tìm thấy tài khoản nhân sự.")
            nhatKy.logIn(tx, adminId, "NguoiDung", id, "RESET_PASSWORD")
            AdminResult.Done(temp)
        }
    }

    private fun tempPassword(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        val r = java.security.SecureRandom()
        return (1..8).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }

    // ------------------------------------------------------------------ QTV02 · tổng quan

    suspend fun overview(fromUtc: Long, toUtc: Long): AdminOverview {
        val t = hoanPhi.totals(fromUtc, toUtc)
        val visits = DbHelper.queryOne("SELECT COUNT(*) FROM dbo.LichKham WHERE TrangThai = 'COMPLETED' AND ThoiDiemHoanTat >= ? AND ThoiDiemHoanTat < ?", Timestamp(fromUtc), Timestamp(toUtc)) { it.getInt(1) } ?: 0
        val reconciled = DbHelper.queryOne("SELECT COUNT(*) FROM dbo.YeuCauHoanPhi WHERE TrangThai = 'REQUESTED' AND GhiChuKetQua IS NOT NULL") { it.getInt(1) } ?: 0
        val assign = DbHelper.queryOne("SELECT COUNT(*) FROM dbo.DeNghiPhanCong WHERE TrangThai = 'PENDING'") { it.getInt(1) } ?: 0
        val contacts = DbHelper.queryOne("SELECT COUNT(*) FROM dbo.LienHeLichKham WHERE TrangThai = 'PENDING'") { it.getInt(1) } ?: 0
        val locked = DbHelper.queryOne("SELECT COUNT(*) FROM dbo.NguoiDung WHERE TrangThai = 'LOCKED' AND VaiTro IN ('DOCTOR','RECEPTION','ADMIN')") { it.getInt(1) } ?: 0
        val newPatients = DbHelper.queryOne("SELECT COUNT(*) FROM dbo.NguoiDung WHERE VaiTro = 'PATIENT' AND ThoiDiemTao >= ? AND ThoiDiemTao < ?", Timestamp(fromUtc), Timestamp(toUtc)) { it.getInt(1) } ?: 0
        return AdminOverview(visits, t.collected, t.refunded, t.net, t.pendingRefunds, reconciled, assign, contacts, locked, newPatients)
    }
}
