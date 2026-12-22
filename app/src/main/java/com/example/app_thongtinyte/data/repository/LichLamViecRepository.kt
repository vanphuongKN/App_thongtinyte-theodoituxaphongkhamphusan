package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getUtcMillis
import com.example.app_thongtinyte.data.model.AffectedAppointment
import com.example.app_thongtinyte.data.model.WorkSlot
import java.sql.Timestamp

sealed interface GenerateResult {
    data class Done(val created: Int, val skipped: Int) : GenerateResult
    data class NotAllowed(val message: String) : GenerateResult
}

sealed interface LockResult {
    data class Done(val affected: List<AffectedAppointment>) : LockResult
    data class NotAllowed(val message: String) : LockResult
}

/**
 * Lịch làm việc của bác sĩ: quản trị sinh khung giờ (QTV07) và khóa khung giờ; lịch hẹn bị ảnh hưởng
 * được giao cho lễ tân liên hệ (LienHeLichKham → LT13). Khung giờ đã có lịch hẹn KHÔNG tự bị hủy/dời.
 */
class LichLamViecRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
) {
    /** Đếm nhanh số khung giờ đang mở theo từng (MaBacSi, epochDay VN) trong [days] ngày từ [startDayEpoch] bằng 1 truy vấn. */
    suspend fun openSlotCounts(startDayEpoch: Long, days: Int): Map<Pair<String, Long>, Int> {
        val from = dayStartUtc(startDayEpoch)
        val to = from + days * 86_400_000L
        val out = HashMap<Pair<String, Long>, Int>()
        DbHelper.query(
            """SELECT MaBacSi, (CAST(ThoiDiemBatDau + interval '7 hours' AS date) - DATE '1970-01-01') AS NgayEpoch, COUNT(*) AS SoKhung
               FROM dbo.KhungGioKham
               WHERE BiKhoa = 0 AND ThoiDiemBatDau >= ? AND ThoiDiemBatDau < ?
               GROUP BY MaBacSi, CAST(ThoiDiemBatDau + interval '7 hours' AS date)""",
            Timestamp(from), Timestamp(to)
        ) {
            out[it.getString(1) to it.getLong(2)] = it.getInt(3)
        }
        return out
    }

    /** Khung giờ của bác sĩ trong một ngày (giờ VN), kèm trạng thái khóa và số lịch đang chiếm chỗ. */
    suspend fun slotsOfDay(doctorId: String, dayEpoch: Long): List<WorkSlot> {
        val from = dayStartUtc(dayEpoch)
        return DbHelper.query(
            """SELECT k.MaKhungGio, k.MaBacSi, k.ThoiDiemBatDau, k.ThoiDiemKetThuc, k.BiKhoa, k.LyDoKhoa,
                      (SELECT COUNT(*) FROM dbo.LichKham l WHERE l.MaKhungGio = k.MaKhungGio AND l.ChiemCho = 1) AS SoLich
               FROM dbo.KhungGioKham k WHERE k.MaBacSi = ? AND k.ThoiDiemBatDau >= ? AND k.ThoiDiemBatDau < ? ORDER BY k.ThoiDiemBatDau""",
            doctorId, Timestamp(from), Timestamp(from + 86_400_000L)
        ) {
            WorkSlot(it.getString(1), it.getString(2), it.getUtcMillis("ThoiDiemBatDau") ?: 0L, it.getUtcMillis("ThoiDiemKetThuc") ?: 0L,
                it.getBoolean(5), it.getString(6), it.getInt("SoLich"))
        }
    }

    /**
     * Sinh khung giờ cho [doctorId] ngày [dayEpoch] (giờ VN) từ [startMin] đến [endMin] (phút trong ngày), mỗi khung [lengthMin] phút.
     * Khung trùng/giao với khung đã có thì BỎ QUA (không ghi đè). Không sinh cho ngày đã qua.
     */
    suspend fun generate(adminId: String, doctorId: String, dayEpoch: Long, startMin: Int, endMin: Int, lengthMin: Int): GenerateResult {
        if (dayEpoch < DateUtil.todayVn()) return GenerateResult.NotAllowed("Không thể lập ca cho ngày đã qua.")
        if (lengthMin !in 10..180) return GenerateResult.NotAllowed("Độ dài mỗi khung phải từ 10 đến 180 phút.")
        if (startMin < 0 || endMin > 24 * 60 || endMin - startMin < lengthMin) return GenerateResult.NotAllowed("Giờ kết thúc phải sau giờ bắt đầu ít nhất một khung.")
        val count = (endMin - startMin) / lengthMin
        if (count > 48) return GenerateResult.NotAllowed("Mỗi lần chỉ lập tối đa 48 khung.")

        return DbHelper.transaction { tx ->
            if (tx.query("SELECT 1 FROM dbo.BacSi b JOIN dbo.NguoiDung n ON n.MaNguoiDung = b.MaBacSi WHERE b.MaBacSi = ? AND b.DangHoatDong = 1 AND n.TrangThai = 'ACTIVE'", doctorId) { it.getInt(1) }.isEmpty())
                return@transaction GenerateResult.NotAllowed("Không tìm thấy bác sĩ.")
            val base = dayStartUtc(dayEpoch)
            val ymd = DateUtil.fromEpochDay(dayEpoch)
            var created = 0; var skipped = 0
            for (i in 0 until count) {
                val s = startMin + i * lengthMin
                val start = base + s * 60_000L
                val end = start + lengthMin * 60_000L
                tx.lock("KHUNGGIO:$doctorId")   // hai quản trị viên cùng tạo khung giờ cho một bác sĩ: xếp hàng lần lượt
                val overlap = tx.query(
                    "SELECT COUNT(*) FROM dbo.KhungGioKham WHERE MaBacSi = ? AND ThoiDiemBatDau < ? AND ThoiDiemKetThuc > ?",
                    doctorId, Timestamp(end), Timestamp(start)
                ) { it.getInt(1) }.first()
                if (overlap > 0) { skipped++; continue }
                val id = "KG-$doctorId-%04d%02d%02d-%02d%02d".format(ymd.year, ymd.month, ymd.day, s / 60, s % 60)
                tx.execute(
                    "INSERT dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao) VALUES (?,?,?,?,?)",
                    id, doctorId, Timestamp(start), Timestamp(end), adminId
                )
                created++
            }
            nhatKy.logIn(tx, adminId, "KhungGioKham", "$doctorId-${DateUtil.formatDmy(dayEpoch)}", "GENERATE",
                newData = mapOf("bac_si" to doctorId, "so_khung" to created, "bo_qua" to skipped, "do_dai_phut" to lengthMin))
            GenerateResult.Done(created, skipped)
        }
    }

    /** Lịch BOOKED đang nằm trong khung giờ (sẽ bị ảnh hưởng nếu khóa khung). */
    suspend fun affected(slotId: String): List<AffectedAppointment> = DbHelper.query(
        """SELECT l.MaLichKham, nd.HoTen, k.ThoiDiemBatDau, l.TrangThai FROM dbo.LichKham l
           JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
           JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.MaKhungGio
           WHERE l.MaKhungGio = ? AND l.TrangThai = 'BOOKED' AND l.ChiemCho = 1""", slotId
    ) { AffectedAppointment(it.getString(1), it.getString(2), it.getUtcMillis("ThoiDiemBatDau") ?: 0L, it.getString(4)) }

    /**
     * Khóa khung giờ (LÝ DO BẮT BUỘC): khung không còn đặt được; mỗi lịch BOOKED trong khung được giao lễ tân liên hệ
     * và bệnh nhân nhận thông báo. Lịch hẹn KHÔNG tự bị dời hay hủy.
     */
    suspend fun lock(adminId: String, slotId: String, reason: String): LockResult {
        if (reason.isBlank()) return LockResult.NotAllowed("Vui lòng nhập lý do khóa khung giờ.")
        return DbHelper.transaction { tx ->
            val slot = tx.query("SELECT BiKhoa, ThoiDiemBatDau FROM dbo.KhungGioKham WITH (UPDLOCK) WHERE MaKhungGio = ?", slotId) {
                it.getBoolean(1) to (it.getUtcMillis("ThoiDiemBatDau") ?: 0L)
            }.firstOrNull() ?: return@transaction LockResult.NotAllowed("Không tìm thấy khung giờ.")
            if (slot.first) return@transaction LockResult.NotAllowed("Khung giờ này đã bị khóa.")

            tx.execute("UPDATE dbo.KhungGioKham SET BiKhoa = 1, LyDoKhoa = ? WHERE MaKhungGio = ?", reason.trim(), slotId)
            val rows = tx.query(
                """SELECT l.MaLichKham, nd.HoTen, h.MaBenhNhan, l.TrangThai FROM dbo.LichKham l
                   JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
                   WHERE l.MaKhungGio = ? AND l.TrangThai = 'BOOKED' AND l.ChiemCho = 1""", slotId
            ) { arrayOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4)) }
            rows.forEach { r ->
                tx.execute(
                    "INSERT dbo.LienHeLichKham (MaLienHe, MaLichKham, LyDo) VALUES (?,?,?)",
                    Ids.next("LH"), r[0], "Khung giờ bị khóa: ${reason.trim()}".take(300)
                )
                thongBao.createIn(
                    tx, r[2]!!, ThongBaoType.APPOINTMENT, "Lịch khám có thay đổi",
                    "Phòng khám sẽ liên hệ để thống nhất lịch mới. Lịch cũ được giữ cho đến khi mẹ đồng ý đổi.",
                    dedupKey = "LK-LOCK-${r[0]}-$slotId", lichKhamId = r[0]
                )
            }
            nhatKy.logIn(tx, adminId, "KhungGioKham", slotId, "LOCK", reason = reason.trim(), newData = mapOf("lich_bi_anh_huong" to rows.size))
            LockResult.Done(rows.map { AffectedAppointment(it[0]!!, it[1]!!, slot.second, it[3]!!) })
        }
    }

    /** Số lịch đang chờ lễ tân liên hệ của một bác sĩ (hiện ở BS03 "Lịch thay đổi"). */
    suspend fun pendingContactCount(doctorId: String): Int = DbHelper.queryOne(
        """SELECT COUNT(*) FROM dbo.LienHeLichKham c JOIN dbo.LichKham l ON l.MaLichKham = c.MaLichKham
           WHERE c.TrangThai = 'PENDING' AND l.MaBacSi = ?""", doctorId
    ) { it.getInt(1) } ?: 0

    private fun dayStartUtc(dayEpoch: Long): Long = dayEpoch * 86_400_000L - 7 * 3_600_000L

}
