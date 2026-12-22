package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.core.util.getEpochDay
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.PregnancyProfile

/**
 * Chủ sở hữu HoSoThaiKy (bệnh nhân tạo/xem; bác sĩ xác nhận ở BS05).
 * Mọi hàm nhận mã bệnh nhân từ SessionManager và đưa vào WHERE: bệnh nhân chỉ thấy hồ sơ của mình.
 */
class HoSoThaiKyRepository(private val nhatKy: NhatKyRepository = NhatKyRepository()) {

    /** Hồ sơ đang hoạt động của bệnh nhân, mới nhất trước. */
    suspend fun listForPatient(patientId: String): List<PregnancyProfile> = DbHelper.query(
        """SELECT MaHoSoThaiKy, MaBenhNhan, TenHoSo, NgayDauKyKinhCuoi, NgayDuSinh, MaBacSiXacNhan,
                  TienSuSanKhoa, GhiChuTienSu, GhiChuDiUng, ThoiDiemTao
           FROM dbo.HoSoThaiKy
           WHERE MaBenhNhan = ? AND TrangThai = 'ACTIVE'
           ORDER BY ThoiDiemTao DESC""",
        patientId
    ) { rs ->
        PregnancyProfile(
            id = rs.getString("MaHoSoThaiKy"), patientId = rs.getString("MaBenhNhan"),
            name = rs.getString("TenHoSo") ?: ("Hồ sơ " + rs.getString("MaHoSoThaiKy")),
            lmpDay = rs.getEpochDay("NgayDauKyKinhCuoi"), dueDay = rs.getEpochDay("NgayDuSinh"),
            confirmed = rs.getString("MaBacSiXacNhan") != null,
            history = rs.getString("TienSuSanKhoa"), allergy = rs.getString("GhiChuDiUng"),
            createdUtc = rs.getUtcMillis("ThoiDiemTao") ?: 0L,
        )
    }

    /**
     * Tạo hồ sơ mới ở trạng thái "Chưa xác nhận" (chưa có bác sĩ xác nhận).
     * Ngày dự sinh ước tính = ngày kinh cuối + 280 ngày; bác sĩ có thể điều chỉnh sau.
     * @return mã hồ sơ vừa tạo.
     */
    suspend fun create(
        patientId: String, name: String, lmpDay: Long?, obstetricHistory: String?, allergy: String?, note: String?,
        actorId: String = patientId,
    ): String {
        val id = Ids.next("HS")
        DbHelper.transaction { tx ->
            // một mẹ chỉ có MỘT thai kỳ đang theo dõi: phải kết thúc hồ sơ cũ (đã sinh / kết thúc thai kỳ) trước khi mở hồ sơ mới
            tx.lock("HOSO:$patientId")   // hai máy cùng tạo hồ sơ cho một mẹ: người đến sau chờ rồi thấy hồ sơ đã có
            val active = tx.query("SELECT COUNT(*) FROM dbo.HoSoThaiKy WHERE MaBenhNhan = ? AND TrangThai = 'ACTIVE'", patientId) { it.getInt(1) }.first()
            if (active > 0) throw DbException(ACTIVE_EXISTS_MESSAGE, DbException.Kind.CONSTRAINT)
            tx.execute(
                """INSERT dbo.HoSoThaiKy (MaHoSoThaiKy, MaBenhNhan, TenHoSo, NgayDauKyKinhCuoi, NgayDuSinh,
                                          CanCuTinhTuoiThai, TienSuSanKhoa, GhiChuTienSu, GhiChuDiUng)
                   VALUES (?,?,?,?,?,?,?,?,?)""",
                id, patientId, name.trim(),
                lmpDay?.let { toSqlDate(it) }, lmpDay?.let { toSqlDate(PregnancyUtil.dueDate(it)) },
                if (lmpDay != null) "Theo ngày kinh cuối (bệnh nhân khai)" else null,
                obstetricHistory?.trim()?.ifEmpty { null }, note?.trim()?.ifEmpty { null }, allergy?.trim()?.ifEmpty { null }
            )
            nhatKy.logIn(tx, actorId, "HoSoThaiKy", id, "CREATE", newData = mapOf("ten" to name.trim(), "trang_thai" to "CHUA_XAC_NHAN"))
        }
        return id
    }

    companion object {
        const val ACTIVE_EXISTS_MESSAGE = "Mẹ đang có một thai kỳ chưa kết thúc nên chưa thể tạo hồ sơ mới. Bác sĩ sẽ kết thúc hồ sơ cũ sau khi mẹ sinh hoặc kết thúc thai kỳ."
    }

    /** DATE gửi lên SQL Server: dùng chuỗi ISO để không phụ thuộc múi giờ của máy. */
    private fun toSqlDate(epochDay: Long): String {
        val (y, m, d) = com.example.app_thongtinyte.core.util.DateUtil.fromEpochDay(epochDay)
        return "%04d-%02d-%02d".format(y, m, d)
    }

}
