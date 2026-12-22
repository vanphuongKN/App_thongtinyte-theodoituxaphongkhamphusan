package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getEpochDay
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.Medicine
import com.example.app_thongtinyte.data.model.Prescription
import com.example.app_thongtinyte.data.model.RxItem
import java.math.BigDecimal

sealed interface RxResult {
    data class Saved(val rx: Prescription) : RxResult
    data class NotAllowed(val message: String) : RxResult
}

/**
 * Chủ sở hữu DonThuoc / ChiTietDonThuoc (đơn thuốc có phiên bản) và đọc danh mục Thuoc.
 * QUY TẮC: đơn đã PHÁT HÀNH không sửa tại chỗ – điều chỉnh bằng phiên bản mới kèm lý do bắt buộc.
 * Đơn gắn với bệnh án của ca (FK), nên phải có bệnh án (nháp hoặc đã xác nhận) trước khi kê.
 */
class DonThuocRepository(private val nhatKy: NhatKyRepository = NhatKyRepository()) {

    /** Danh mục thuốc đang dùng, lọc theo tên/hoạt chất. */
    suspend fun medicines(query: String = ""): List<Medicine> {
        val like = "%" + query.trim() + "%"
        return DbHelper.query(
            """SELECT MaThuoc, Ten, HamLuong, DangBaoChe, DonViTinh FROM dbo.Thuoc
               WHERE DangHoatDong = 1 AND (? = '' OR Ten LIKE ? OR HoatChat LIKE ?) ORDER BY Ten""",
            query.trim(), like, like
        ) { Medicine(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5)) }
    }

    private suspend fun header(doctorId: String, appointmentId: String, onlyLatest: Boolean = true): List<Array<Any?>> = DbHelper.query(
        """SELECT d.MaDonThuoc, d.SoPhienBan, d.MaDonThuocTruoc, d.LyDoDieuChinh, d.TrangThai, d.ThoiDiemPhatHanh
           FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn
           WHERE b.MaLichKham = ? AND d.MaBacSi = ? ${if (onlyLatest) "AND d.TrangThai <> 'VOID'" else ""}
           ORDER BY d.SoPhienBan DESC""", appointmentId, doctorId
    ) { arrayOf(it.getString(1), it.getInt(2), it.getString(3), it.getString(4), it.getString(5), it.getUtcMillis("ThoiDiemPhatHanh")) }

    private suspend fun items(rxId: String): List<RxItem> = DbHelper.query(
        """SELECT MaThuoc, TenThuocLucKe, HamLuongLucKe, DangBaoCheLucKe, DonViTinhLucKe, LieuDung, DuongDung, HuongDanSuDung,
                  SoLuong, NgayBatDau, NgayKetThuc, SoLanMoiNgay
           FROM dbo.ChiTietDonThuoc WHERE MaDonThuoc = ? ORDER BY MaChiTietDonThuoc""", rxId
    ) { rs ->
        RxItem(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7),
            rs.getString(8), rs.getBigDecimal("SoLuong")?.toDouble(), rs.getEpochDay("NgayBatDau") ?: 0L, rs.getEpochDay("NgayKetThuc") ?: 0L,
            rs.getInt("SoLanMoiNgay").let { if (rs.wasNull()) null else it })
    }

    private suspend fun load(h: Array<Any?>, appointmentId: String) = Prescription(
        id = h[0] as String, appointmentId = appointmentId, version = h[1] as Int, previousId = h[2] as String?,
        adjustReason = h[3] as String?, status = h[4] as String, issuedUtc = h[5] as Long?, items = items(h[0] as String)
    )

    /** Đơn hiện hành của ca (phiên bản mới nhất chưa VOID); null nếu chưa kê. */
    suspend fun current(doctorId: String, appointmentId: String): Prescription? =
        header(doctorId, appointmentId).firstOrNull()?.let { load(it, appointmentId) }

    /** Mọi phiên bản (kể cả VOID) để xem lịch sử, cũ → mới. */
    suspend fun versions(doctorId: String, appointmentId: String): List<Prescription> =
        header(doctorId, appointmentId, onlyLatest = false).reversed().map { load(it, appointmentId) }

    /**
     * Lưu NHÁP đơn: tạo bản đầu hoặc ghi đè toàn bộ dòng thuốc của bản nháp hiện hành. Ca phải đang khám và đã có bệnh án.
     * Danh sách rỗng = bỏ đơn nháp (không bắt buộc kê thuốc).
     */
    suspend fun saveDraft(doctorId: String, appointmentId: String, items: List<RxItem>): RxResult {
        items.forEachIndexed { i, it ->
            if (it.dose.isBlank()) return RxResult.NotAllowed("Dòng ${i + 1} (${it.name}): nhập liều dùng.")
            if (it.instructions.isBlank()) return RxResult.NotAllowed("Dòng ${i + 1} (${it.name}): nhập hướng dẫn sử dụng.")
            if (it.endDay < it.startDay) return RxResult.NotAllowed("Dòng ${i + 1} (${it.name}): ngày kết thúc trước ngày bắt đầu.")
            if (it.quantity != null && it.quantity <= 0) return RxResult.NotAllowed("Dòng ${i + 1} (${it.name}): số lượng phải lớn hơn 0.")
            if (it.timesPerDay != null && it.timesPerDay <= 0) return RxResult.NotAllowed("Dòng ${i + 1} (${it.name}): số lần mỗi ngày phải lớn hơn 0.")
        }
        return DbHelper.transaction { tx ->
            val ctx = tx.query(
                """SELECT l.TrangThai, (SELECT TOP 1 b.MaBenhAn FROM dbo.BenhAn b WHERE b.MaLichKham = l.MaLichKham AND b.TrangThai <> 'VOID' ORDER BY b.SoPhienBan DESC)
                   FROM dbo.LichKham l WITH (UPDLOCK) WHERE l.MaLichKham = ? AND l.MaBacSi = ?""", appointmentId, doctorId
            ) { it.getString(1) to it.getString(2) }.firstOrNull()
                ?: return@transaction RxResult.NotAllowed("Không tìm thấy ca khám của bác sĩ.")
            if (ctx.first != "IN_PROGRESS") return@transaction RxResult.NotAllowed("Chỉ kê đơn khi ca đang khám.")
            val benhAnId = ctx.second ?: return@transaction RxResult.NotAllowed("Hãy lưu kết quả khám (nháp) trước khi kê đơn.")

            var draft = tx.query(
                "SELECT MaDonThuoc FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn WHERE b.MaLichKham = ? AND d.TrangThai = 'DRAFT'", appointmentId
            ) { it.getString(1) }.firstOrNull()
            if (draft != null && items.isEmpty()) {
                // bỏ đơn nháp: xóa chi tiết nháp và chuyển trạng thái VOID (không xóa cứng DonThuoc)
                replaceItems(tx, draft, emptyList())
                tx.execute("UPDATE dbo.DonThuoc SET TrangThai = 'VOID' WHERE MaDonThuoc = ?", draft)
                nhatKy.logIn(tx, doctorId, "DonThuoc", draft, "VOID_DRAFT")
                return@transaction RxResult.Saved(Prescription("", appointmentId, 0, null, null, "NONE", null, emptyList()))
            }
            if (draft == null) {
                if (items.isEmpty()) return@transaction RxResult.Saved(Prescription("", appointmentId, 0, null, null, "NONE", null, emptyList()))
                if (tx.query("SELECT COUNT(*) FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn WHERE b.MaLichKham = ? AND d.TrangThai = 'ISSUED'", appointmentId) { it.getInt(1) }.first() > 0)
                    return@transaction RxResult.NotAllowed("Đơn đã phát hành. Hãy dùng \"Điều chỉnh đơn\" kèm lý do.")
                val version = tx.query("SELECT ISNULL(MAX(SoPhienBan),0)+1 FROM dbo.DonThuoc WHERE MaBenhAn = ?", benhAnId) { it.getInt(1) }.first()
                draft = Ids.next("DT")
                tx.execute("INSERT dbo.DonThuoc (MaDonThuoc, MaBenhAn, MaBacSi, SoPhienBan, TrangThai) VALUES (?,?,?,?,'DRAFT')", draft, benhAnId, doctorId, version)
                nhatKy.logIn(tx, doctorId, "DonThuoc", draft, "CREATE_DRAFT")
            }
            replaceItems(tx, draft, items)
            RxResult.Saved(loadIn(tx, draft, appointmentId))
        }
    }

    private fun replaceItems(tx: DbHelper.Tx, rxId: String, items: List<RxItem>) {
        tx.execute("DELETE FROM dbo.ChiTietDonThuoc WHERE MaDonThuoc = ?", rxId)
        items.forEach { it ->
            tx.execute(
                """INSERT dbo.ChiTietDonThuoc (MaChiTietDonThuoc, MaDonThuoc, MaThuoc, TenThuocLucKe, HamLuongLucKe, DangBaoCheLucKe, DonViTinhLucKe,
                                               LieuDung, DuongDung, HuongDanSuDung, SoLuong, NgayBatDau, NgayKetThuc, SoLanMoiNgay)
                   VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
                Ids.next("CT"), rxId, it.medicineId, it.name, it.strength, it.form, it.unit, it.dose.trim(), it.route?.trim()?.ifEmpty { null },
                it.instructions.trim(), it.quantity?.let { q -> BigDecimal.valueOf(q) }, iso(it.startDay), iso(it.endDay), it.timesPerDay
            )
        }
    }

    private fun loadIn(tx: DbHelper.Tx, rxId: String, appointmentId: String): Prescription {
        val h = tx.query(
            "SELECT MaDonThuoc, SoPhienBan, MaDonThuocTruoc, LyDoDieuChinh, TrangThai, ThoiDiemPhatHanh FROM dbo.DonThuoc WHERE MaDonThuoc = ?", rxId
        ) { arrayOf<Any?>(it.getString(1), it.getInt(2), it.getString(3), it.getString(4), it.getString(5), it.getUtcMillis("ThoiDiemPhatHanh")) }.first()
        val its = tx.query(
            """SELECT MaThuoc, TenThuocLucKe, HamLuongLucKe, DangBaoCheLucKe, DonViTinhLucKe, LieuDung, DuongDung, HuongDanSuDung, SoLuong, NgayBatDau, NgayKetThuc, SoLanMoiNgay
               FROM dbo.ChiTietDonThuoc WHERE MaDonThuoc = ? ORDER BY MaChiTietDonThuoc""", rxId
        ) { rs ->
            RxItem(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8),
                rs.getBigDecimal("SoLuong")?.toDouble(), rs.getEpochDay("NgayBatDau") ?: 0L, rs.getEpochDay("NgayKetThuc") ?: 0L,
                rs.getInt("SoLanMoiNgay").let { if (rs.wasNull()) null else it })
        }
        return Prescription(h[0] as String, appointmentId, h[1] as Int, h[2] as String?, h[3] as String?, h[4] as String, h[5] as Long?, its)
    }

    /** Phát hành đơn nháp (phải có ít nhất một dòng thuốc). Đơn điều chỉnh phát hành → bản cũ chuyển VOID (giữ nguyên nội dung). */
    suspend fun issue(doctorId: String, appointmentId: String): RxResult = DbHelper.transaction { tx ->
        val draft = tx.query(
            """SELECT d.MaDonThuoc, d.MaDonThuocTruoc, d.LyDoDieuChinh FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn
               WHERE b.MaLichKham = ? AND d.MaBacSi = ? AND d.TrangThai = 'DRAFT'""", appointmentId, doctorId
        ) { arrayOf(it.getString(1), it.getString(2), it.getString(3)) }.firstOrNull()
            ?: return@transaction RxResult.NotAllowed("Không có đơn nháp để phát hành.")
        val rxId = draft[0]!!
        if (tx.query("SELECT COUNT(*) FROM dbo.ChiTietDonThuoc WHERE MaDonThuoc = ?", rxId) { it.getInt(1) }.first() == 0)
            return@transaction RxResult.NotAllowed("Đơn chưa có thuốc nào.")
        tx.execute("UPDATE dbo.DonThuoc SET TrangThai = 'ISSUED', ThoiDiemPhatHanh = SYSUTCDATETIME() WHERE MaDonThuoc = ?", rxId)
        draft[1]?.let { tx.execute("UPDATE dbo.DonThuoc SET TrangThai = 'VOID' WHERE MaDonThuoc = ?", it) }
        nhatKy.logIn(tx, doctorId, "DonThuoc", rxId, if (draft[1] == null) "ISSUE" else "ISSUE_ADJUSTED", reason = draft[2])
        RxResult.Saved(loadIn(tx, rxId, appointmentId))
    }

    /** Điều chỉnh đơn đã phát hành: tạo bản nháp MỚI sao chép các dòng cũ, lý do bắt buộc. */
    suspend fun startAdjustment(doctorId: String, appointmentId: String, reason: String): RxResult {
        if (reason.isBlank()) return RxResult.NotAllowed("Vui lòng nhập lý do điều chỉnh đơn.")
        return DbHelper.transaction { tx ->
            val issued = tx.query(
                """SELECT d.MaDonThuoc, d.MaBenhAn, d.SoPhienBan FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn
                   WHERE b.MaLichKham = ? AND d.MaBacSi = ? AND d.TrangThai = 'ISSUED'""", appointmentId, doctorId
            ) { arrayOf(it.getString(1), it.getString(2), it.getInt(3)) }.firstOrNull()
                ?: return@transaction RxResult.NotAllowed("Chưa có đơn đã phát hành để điều chỉnh.")
            if (tx.query("SELECT COUNT(*) FROM dbo.DonThuoc d JOIN dbo.BenhAn b ON b.MaBenhAn = d.MaBenhAn WHERE b.MaLichKham = ? AND d.TrangThai = 'DRAFT'", appointmentId) { it.getInt(1) }.first() > 0)
                return@transaction RxResult.NotAllowed("Đang có bản nháp điều chỉnh.")
            val newId = Ids.next("DT")
            val version = tx.query("SELECT ISNULL(MAX(SoPhienBan),0)+1 FROM dbo.DonThuoc WHERE MaBenhAn = ?", issued[1] as String) { it.getInt(1) }.first()
            tx.execute(
                "INSERT dbo.DonThuoc (MaDonThuoc, MaBenhAn, MaBacSi, SoPhienBan, MaDonThuocTruoc, LyDoDieuChinh, TrangThai) VALUES (?,?,?,?,?,?,'DRAFT')",
                newId, issued[1], doctorId, version, issued[0], reason.trim()
            )
            tx.execute(
                """INSERT dbo.ChiTietDonThuoc (MaChiTietDonThuoc, MaDonThuoc, MaThuoc, TenThuocLucKe, HamLuongLucKe, DangBaoCheLucKe, DonViTinhLucKe,
                       LieuDung, DuongDung, HuongDanSuDung, SoLuong, NgayBatDau, NgayKetThuc, SoLanMoiNgay)
                   SELECT 'CT-' || REPLACE(CAST(NEWID() AS VARCHAR(36)),'-',''), ?, MaThuoc, TenThuocLucKe, HamLuongLucKe, DangBaoCheLucKe, DonViTinhLucKe,
                       LieuDung, DuongDung, HuongDanSuDung, SoLuong, NgayBatDau, NgayKetThuc, SoLanMoiNgay
                   FROM dbo.ChiTietDonThuoc WHERE MaDonThuoc = ?""", newId, issued[0]
            )
            nhatKy.logIn(tx, doctorId, "DonThuoc", newId, "START_ADJUSTMENT", reason = reason.trim())
            RxResult.Saved(loadIn(tx, newId, appointmentId))
        }
    }

    private fun iso(day: Long) = DateUtil.fromEpochDay(day).let { "%04d-%02d-%02d".format(it.year, it.month, it.day) }
}
