package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.core.util.getEpochDay
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.DoctorProfileView
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.core.model.ThongBaoType
import org.json.JSONObject

/** Kết quả mở hồ sơ bệnh nhân của bác sĩ. */
sealed interface ProfileAccess {
    data class Allowed(val view: DoctorProfileView) : ProfileAccess
    /** Bác sĩ không còn phân công / không có ca khám đang diễn ra: hiện màn "hết quyền xem". */
    data object Denied : ProfileAccess
    data object NotFound : ProfileAccess
}

/**
 * Hồ sơ thai kỳ nhìn từ bác sĩ. QUYỀN XEM = có phân công còn hiệu lực (PhanCongBacSi) HOẶC đang có ca
 * check-in / đang khám với hồ sơ đó. Bị thu hồi phân công thì mất quyền ngay (màn "hết quyền xem").
 */
class HoSoBacSiRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
) {

    private val accessSql = """
        (EXISTS (SELECT 1 FROM dbo.PhanCongBacSi p WHERE p.MaHoSoThaiKy = h.MaHoSoThaiKy AND p.MaBacSi = ?
                   AND p.ThoiDiemBatDau <= SYSUTCDATETIME() AND (p.ThoiDiemKetThuc IS NULL OR p.ThoiDiemKetThuc > SYSUTCDATETIME()))
         OR EXISTS (SELECT 1 FROM dbo.LichKham l WHERE l.MaHoSoThaiKy = h.MaHoSoThaiKy AND l.MaBacSi = ?
                   AND l.TrangThai IN ('CHECKED_IN','IN_PROGRESS')))
    """

    private fun profileFrom(rs: java.sql.ResultSet) = PregnancyProfile(
        id = rs.getString("MaHoSoThaiKy"), patientId = rs.getString("MaBenhNhan"),
        name = rs.getString("TenHoSo") ?: ("Hồ sơ " + rs.getString("MaHoSoThaiKy")),
        lmpDay = rs.getEpochDay("NgayDauKyKinhCuoi"), dueDay = rs.getEpochDay("NgayDuSinh"),
        confirmed = rs.getString("MaBacSiXacNhan") != null, history = rs.getString("TienSuSanKhoa"),
        allergy = rs.getString("GhiChuDiUng"), createdUtc = rs.getUtcMillis("ThoiDiemTao") ?: 0L,
    )

    /** Các hồ sơ bác sĩ đang có quyền xem (phân công hiệu lực hoặc ca đang diễn ra). */
    suspend fun accessible(doctorId: String): List<Pair<PregnancyProfile, String>> = DbHelper.query(
        """SELECT h.MaHoSoThaiKy, h.MaBenhNhan, h.TenHoSo, h.NgayDauKyKinhCuoi, h.NgayDuSinh, h.MaBacSiXacNhan,
                  h.TienSuSanKhoa, h.GhiChuDiUng, h.ThoiDiemTao, nd.HoTen AS TenBN
           FROM dbo.HoSoThaiKy h JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
           WHERE h.TrangThai = 'ACTIVE' AND $accessSql ORDER BY nd.HoTen, h.ThoiDiemTao""",
        doctorId, doctorId
    ) { profileFrom(it) to it.getString("TenBN") }

    suspend fun open(doctorId: String, profileId: String): ProfileAccess {
        val allowed = DbHelper.queryOne(
            "SELECT 1 FROM dbo.HoSoThaiKy h WHERE h.MaHoSoThaiKy = ? AND $accessSql", profileId, doctorId, doctorId
        ) { it.getInt(1) }
        val exists = DbHelper.queryOne("SELECT 1 FROM dbo.HoSoThaiKy WHERE MaHoSoThaiKy = ?", profileId) { it.getInt(1) }
        if (exists == null) return ProfileAccess.NotFound
        if (allowed == null) return ProfileAccess.Denied

        val view = DbHelper.queryOne(
            """SELECT h.MaHoSoThaiKy, h.MaBenhNhan, h.TenHoSo, h.NgayDauKyKinhCuoi, h.NgayDuSinh, h.MaBacSiXacNhan,
                      h.TienSuSanKhoa, h.GhiChuDiUng, h.ThoiDiemTao, h.CanCuTinhTuoiThai, h.ThoiDiemXacNhan, nd.HoTen AS TenBN,
                      (SELECT TOP 1 bs.HoTen FROM dbo.PhanCongBacSi p JOIN dbo.NguoiDung bs ON bs.MaNguoiDung = p.MaBacSi
                        WHERE p.MaHoSoThaiKy = h.MaHoSoThaiKy AND p.ThoiDiemBatDau <= SYSUTCDATETIME()
                          AND (p.ThoiDiemKetThuc IS NULL OR p.ThoiDiemKetThuc > SYSUTCDATETIME()) ORDER BY p.ThoiDiemBatDau DESC) AS BsPhuTrach
               FROM dbo.HoSoThaiKy h JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan WHERE h.MaHoSoThaiKy = ?""",
            profileId
        ) { rs ->
            DoctorProfileView(profileFrom(rs), rs.getString("TenBN"), rs.getString("BsPhuTrach"),
                rs.getString("BsPhuTrach") != null, rs.getString("CanCuTinhTuoiThai"), rs.getUtcMillis("ThoiDiemXacNhan"))
        } ?: return ProfileAccess.NotFound
        return ProfileAccess.Allowed(view)
    }

    /**
     * Kết thúc thai kỳ (đã sinh hoặc kết thúc thai kỳ): hồ sơ chuyển COMPLETED để mẹ có thể mở thai kỳ mới.
     * Chỉ bác sĩ đang phụ trách; không được còn lịch khám sắp tới của hồ sơ này. Lý do bắt buộc, có nhật ký.
     */
    suspend fun closeProfile(doctorId: String, profileId: String, reason: String): ChangeResult {
        if (reason.isBlank()) return ChangeResult.NotAllowed("Vui lòng nhập lý do kết thúc thai kỳ (ví dụ: đã sinh ngày …).")
        return DbHelper.transaction { tx ->
            val patient = tx.query("SELECT h.MaBenhNhan FROM dbo.HoSoThaiKy h WHERE h.MaHoSoThaiKy = ? AND h.TrangThai = 'ACTIVE' AND $accessSql", profileId, doctorId, doctorId) { it.getString(1) }.firstOrNull()
                ?: return@transaction ChangeResult.NotAllowed("Bạn không còn quyền với hồ sơ này hoặc hồ sơ đã kết thúc.")
            if (tx.query("SELECT 1 FROM dbo.LichKham WHERE MaHoSoThaiKy = ? AND TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS')", profileId) { it.getInt(1) }.isNotEmpty())
                return@transaction ChangeResult.NotAllowed("Hồ sơ còn lịch khám chưa hoàn tất. Hãy hoàn tất hoặc hủy các lịch đó trước khi kết thúc thai kỳ.")
            tx.execute("UPDATE dbo.HoSoThaiKy SET TrangThai = 'COMPLETED', ThoiDiemDong = SYSUTCDATETIME() WHERE MaHoSoThaiKy = ?", profileId)
            nhatKy.logIn(tx, doctorId, "HoSoThaiKy", profileId, "CLOSE", reason = reason.trim())
            thongBao.createIn(tx, patient, ThongBaoType.SYSTEM, "Thai kỳ đã được kết thúc", "Bác sĩ đã kết thúc hồ sơ thai kỳ. Mẹ có thể tạo hồ sơ mới khi cần.", dedupKey = "HS-CLOSE-$profileId")
            ChangeResult.Success
        }
    }

    /**
     * Xác nhận / điều chỉnh tuổi thai và ngày dự sinh. LÝ DO + CĂN CỨ bắt buộc; lưu lịch sử thay đổi (JSON cũ/mới).
     * Ngày dự sinh mặc định = ngày kinh cuối + 280 ngày nếu không nhập.
     */
    suspend fun confirmGestation(
        doctorId: String, profileId: String, lmpDay: Long, dueDay: Long?, basis: String, reason: String,
    ): ChangeResult {
        if (basis.isBlank()) return ChangeResult.NotAllowed("Vui lòng nhập căn cứ tính tuổi thai.")
        if (reason.isBlank()) return ChangeResult.NotAllowed("Vui lòng nhập lý do xác nhận / điều chỉnh.")
        val due = dueDay ?: PregnancyUtil.dueDate(lmpDay)
        if (due <= lmpDay) return ChangeResult.NotAllowed("Ngày dự sinh phải sau ngày kinh cuối.")
        fun iso(d: Long) = DateUtil.fromEpochDay(d).let { "%04d-%02d-%02d".format(it.year, it.month, it.day) }

        return DbHelper.transaction { tx ->
            val allowed = tx.query("SELECT 1 FROM dbo.HoSoThaiKy h WHERE h.MaHoSoThaiKy = ? AND $accessSql", profileId, doctorId, doctorId) { it.getInt(1) }
            if (allowed.isEmpty()) return@transaction ChangeResult.NotAllowed("Bạn không còn quyền xem hồ sơ này.")
            val old = tx.query(
                "SELECT NgayDauKyKinhCuoi, NgayDuSinh, CanCuTinhTuoiThai, MaBacSiXacNhan FROM dbo.HoSoThaiKy WITH (UPDLOCK) WHERE MaHoSoThaiKy = ?", profileId
            ) { mapOf("ngay_kinh_cuoi" to it.getString(1), "ngay_du_sinh" to it.getString(2), "can_cu" to it.getString(3), "bac_si_xac_nhan" to it.getString(4)) }.first()

            tx.execute(
                """UPDATE dbo.HoSoThaiKy SET NgayDauKyKinhCuoi = ?, NgayDuSinh = ?, CanCuTinhTuoiThai = ?,
                          MaBacSiXacNhan = ?, ThoiDiemXacNhan = SYSUTCDATETIME() WHERE MaHoSoThaiKy = ?""",
                iso(lmpDay), iso(due), basis.trim(), doctorId, profileId
            )
            val new = mapOf("ngay_kinh_cuoi" to iso(lmpDay), "ngay_du_sinh" to iso(due), "can_cu" to basis.trim(), "bac_si_xac_nhan" to doctorId)
            tx.execute(
                """INSERT dbo.LichSuHoSoThaiKy (MaLichSu, MaHoSoThaiKy, DuLieuCu, DuLieuMoi, LyDo, MaNguoiThayDoi) VALUES (?,?,?,?,?,?)""",
                Ids.next("LSH"), profileId, JSONObject(old).toString(), JSONObject(new).toString(), reason.trim(), doctorId
            )
            nhatKy.logIn(tx, doctorId, "HoSoThaiKy", profileId, "CONFIRM_GESTATION", reason = reason.trim())
            ChangeResult.Success
        }
    }
}
