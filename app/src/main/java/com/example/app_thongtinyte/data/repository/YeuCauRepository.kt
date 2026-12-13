package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getUtcMillis
import java.sql.Timestamp

/** Yêu cầu sau khám (hỏi bác sĩ / thủ tục). [adminReplied]: lễ tân đã trả lời thủ tục, chưa chuyển bác sĩ. */
data class Ticket(
    val id: String, val profileId: String, val patientName: String, val doctorId: String?, val doctorName: String?,
    val group: String, val title: String, val description: String, val status: String, val dueUtc: Long?, val createdUtc: Long,
    val resolvedUtc: Long?, val adminReplied: Boolean,
) {
    val code: String get() = "YC" + id.takeLast(5)
    /** Nhãn trạng thái hiển thị cho người xem. */
    val statusLabel: String get() = when {
        status == "CANCELLED" -> "Đã hủy"
        status == "RESOLVED" -> "Đã phản hồi"
        status == "NEEDS_INFO" -> "Cần bổ sung"
        adminReplied -> "Đã phản hồi"
        doctorId != null -> "Đã chuyển bác sĩ"
        else -> "Lễ tân tiếp nhận"
    }
    val isOpen: Boolean get() = status != "CANCELLED" && status != "RESOLVED"
}

data class TicketMessage(val id: String, val senderName: String, val senderRole: String, val content: String, val type: String, val createdUtc: Long)

data class TicketThread(val ticket: Ticket, val messages: List<TicketMessage>)

sealed interface TicketResult {
    data class Done(val id: String) : TicketResult
    data class NotAllowed(val message: String) : TicketResult
}

/**
 * Yêu cầu sau khám (BN14/15, LT11/12, BS11/12). QUY TẮC RIÊNG TƯ: khi yêu cầu đã chuyển bác sĩ, lễ tân CHỈ thấy tiêu đề,
 * nhóm và trạng thái – không đọc nội dung chuyên môn. Bác sĩ chỉ mở yêu cầu được giao cho mình và có phân công còn hiệu lực.
 */
class YeuCauRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
    private val cauHinh: CauHinhRepository = CauHinhRepository(),
) {
    companion object { val GROUPS = listOf("Kết quả khám", "Thuốc & đơn thuốc", "Triệu chứng", "Thủ tục & lịch hẹn", "Thanh toán", "Khác") }

    private val select = """
        SELECT y.MaYeuCau, y.MaHoSoThaiKy, nd.HoTen, y.MaBacSiPhuTrach, bs.HoTen, y.NhomYeuCau, y.TieuDeYeuCau, y.MoTa, y.TrangThai,
               y.HanXuLy, y.ThoiDiemTao, y.ThoiDiemGiaiQuyet,
               CASE WHEN y.MaBacSiPhuTrach IS NULL AND EXISTS (SELECT 1 FROM dbo.TinNhanSauKham t WHERE t.MaYeuCau = y.MaYeuCau AND t.LoaiTinNhan = 'REPLY') THEN 1 ELSE 0 END
        FROM dbo.YeuCauSauKham y
        JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = y.MaHoSoThaiKy
        JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = h.MaBenhNhan
        LEFT JOIN dbo.NguoiDung bs ON bs.MaNguoiDung = y.MaBacSiPhuTrach
    """

    private fun java.sql.ResultSet.toTicket() = Ticket(
        getString(1), getString(2), getString(3), getString(4), getString(5), getString(6), getString(7), getString(8), getString(9),
        getUtcMillis("HanXuLy"), getUtcMillis("ThoiDiemTao") ?: 0L, getUtcMillis("ThoiDiemGiaiQuyet"), getInt(13) == 1,
    )

    private suspend fun messages(id: String): List<TicketMessage> = DbHelper.query(
        """SELECT t.MaTinNhan, nd.HoTen, nd.VaiTro, t.NoiDung, t.LoaiTinNhan, t.ThoiDiemTao FROM dbo.TinNhanSauKham t
           JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = t.MaNguoiGui WHERE t.MaYeuCau = ? ORDER BY t.ThoiDiemTao, t.MaTinNhan""", id
    ) { TicketMessage(it.getString(1), it.getString(2), it.getString(3), it.getString(4), it.getString(5), it.getUtcMillis("ThoiDiemTao") ?: 0L) }

    private fun addMessage(tx: DbHelper.Tx, ticketId: String, senderId: String, content: String, type: String) =
        tx.execute("INSERT dbo.TinNhanSauKham (MaTinNhan, MaYeuCau, MaNguoiGui, NoiDung, LoaiTinNhan) VALUES (?,?,?,?,?)", Ids.next("TN"), ticketId, senderId, content.trim(), type)

    // ------------------------------------------------------------------ bệnh nhân (BN14, BN15)

    suspend fun listForPatient(patientId: String): List<Ticket> = DbHelper.query(
        select + " WHERE h.MaBenhNhan = ? ORDER BY y.ThoiDiemTao DESC", patientId
    ) { it.toTicket() }

    suspend fun threadForPatient(patientId: String, id: String): TicketThread? =
        DbHelper.queryOne(select + " WHERE y.MaYeuCau = ? AND h.MaBenhNhan = ?", id, patientId) { it.toTicket() }?.let { TicketThread(it, messages(id)) }

    suspend fun create(patientId: String, profileId: String, group: String, title: String, description: String): TicketResult {
        if (title.isBlank()) return TicketResult.NotAllowed("Nhập tiêu đề yêu cầu.")
        if (description.isBlank()) return TicketResult.NotAllowed("Nhập nội dung yêu cầu.")
        if (group !in GROUPS) return TicketResult.NotAllowed("Chọn nhóm yêu cầu.")
        val hours = cauHinh.getInt("FORM_DEADLINE_HOURS", 4)
        val id = Ids.next("YC")
        return DbHelper.transaction { tx ->
            if (tx.query("SELECT 1 FROM dbo.HoSoThaiKy WHERE MaHoSoThaiKy = ? AND MaBenhNhan = ?", profileId, patientId) { it.getInt(1) }.isEmpty())
                return@transaction TicketResult.NotAllowed("Hồ sơ không thuộc tài khoản của bạn.")
            tx.execute(
                """INSERT dbo.YeuCauSauKham (MaYeuCau, MaHoSoThaiKy, NhomYeuCau, TieuDeYeuCau, MoTa, TrangThai, HanXuLy, MaNguoiTao)
                   VALUES (?,?,?,?,?,'NEW',?,?)""",
                id, profileId, group, title.trim().take(200), description.trim(), Timestamp(System.currentTimeMillis() + hours * 3_600_000L), patientId
            )
            addMessage(tx, id, patientId, description, "QUESTION")
            nhatKy.logIn(tx, patientId, "YeuCauSauKham", id, "CREATE", newData = mapOf("nhom" to group))
            TicketResult.Done(id)
        }
    }

    /** Bệnh nhân gửi thêm thông tin / câu hỏi; yêu cầu đã phản hồi sẽ mở lại. */
    suspend fun supplement(patientId: String, id: String, text: String): TicketResult {
        if (text.isBlank()) return TicketResult.NotAllowed("Nhập nội dung bổ sung.")
        return DbHelper.transaction { tx ->
            val cur = tx.query(
                """SELECT y.TrangThai, y.MaBacSiPhuTrach FROM dbo.YeuCauSauKham y WITH (UPDLOCK) JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = y.MaHoSoThaiKy
                   WHERE y.MaYeuCau = ? AND h.MaBenhNhan = ?""", id, patientId
            ) { it.getString(1) to it.getString(2) }.firstOrNull() ?: return@transaction TicketResult.NotAllowed("Không tìm thấy yêu cầu.")
            if (cur.first == "CANCELLED") return@transaction TicketResult.NotAllowed("Yêu cầu đã hủy.")
            addMessage(tx, id, patientId, text, "SUPPLEMENT")
            val next = if (cur.second == null) "NEW" else "IN_PROGRESS"
            tx.execute("UPDATE dbo.YeuCauSauKham SET TrangThai = ?, ThoiDiemGiaiQuyet = NULL WHERE MaYeuCau = ?", next, id)
            cur.second?.let { thongBao.createIn(tx, it, ThongBaoType.FOLLOW_UP, "Bệnh nhân bổ sung yêu cầu", "Yêu cầu YC${id.takeLast(5)} có thông tin mới.", dedupKey = "YC-SUP-${Ids.next("N")}") }
            nhatKy.logIn(tx, patientId, "YeuCauSauKham", id, "SUPPLEMENT")
            TicketResult.Done(id)
        }
    }

    suspend fun cancel(patientId: String, id: String): TicketResult = DbHelper.transaction { tx ->
        val st = tx.query(
            "SELECT y.TrangThai FROM dbo.YeuCauSauKham y JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = y.MaHoSoThaiKy WHERE y.MaYeuCau = ? AND h.MaBenhNhan = ?", id, patientId
        ) { it.getString(1) }.firstOrNull() ?: return@transaction TicketResult.NotAllowed("Không tìm thấy yêu cầu.")
        if (st == "RESOLVED" || st == "CANCELLED") return@transaction TicketResult.NotAllowed("Yêu cầu này không còn hủy được.")
        tx.execute("UPDATE dbo.YeuCauSauKham SET TrangThai = 'CANCELLED' WHERE MaYeuCau = ?", id)
        nhatKy.logIn(tx, patientId, "YeuCauSauKham", id, "CANCEL")
        TicketResult.Done(id)
    }

    // ------------------------------------------------------------------ lễ tân (LT11, LT12)

    /** Hộp thư tiếp nhận: yêu cầu còn xử lý, mới nhất trước. Chỉ trả thông tin hành chính (tiêu đề, nhóm, trạng thái). */
    suspend fun inbox(): List<Ticket> = DbHelper.query(
        select.replace("y.MoTa,", "N'' AS MoTa,") + " WHERE y.TrangThai IN ('NEW','IN_PROGRESS','NEEDS_INFO') ORDER BY CASE y.TrangThai WHEN 'NEW' THEN 0 ELSE 1 END, y.ThoiDiemTao DESC"
    ) { it.toTicket() }

    /** Nội dung tiếp nhận: CHỈ khi chưa chuyển bác sĩ. Đã chuyển → lễ tân không đọc được nội dung. */
    suspend fun intake(id: String): TicketThread? {
        val t = DbHelper.queryOne(select + " WHERE y.MaYeuCau = ?", id) { it.toTicket() } ?: return null
        return if (t.doctorId == null) TicketThread(t, messages(id)) else TicketThread(t.copy(description = ""), emptyList())
    }

    /** Bác sĩ đang phụ trách hồ sơ (phân công còn hiệu lực), nếu có. */
    suspend fun responsibleDoctor(profileId: String): Pair<String, String>? = DbHelper.queryOne(
        """SELECT TOP 1 p.MaBacSi, nd.HoTen FROM dbo.PhanCongBacSi p JOIN dbo.NguoiDung nd ON nd.MaNguoiDung = p.MaBacSi
           WHERE p.MaHoSoThaiKy = ? AND p.ThoiDiemKetThuc IS NULL ORDER BY p.ThoiDiemBatDau DESC""", profileId
    ) { it.getString(1) to it.getString(2) }

    /** Chuyển yêu cầu chuyên môn cho bác sĩ phụ trách hồ sơ; bác sĩ nhận thông báo và hạn phản hồi tính lại. */
    suspend fun routeToDoctor(staffId: String, id: String): TicketResult {
        val days = cauHinh.getInt("DOCTOR_REPLY_DAYS", 1)
        return DbHelper.transaction { tx ->
            val cur = tx.query("SELECT TrangThai, MaHoSoThaiKy, MaBacSiPhuTrach FROM dbo.YeuCauSauKham WITH (UPDLOCK) WHERE MaYeuCau = ?", id) {
                arrayOf(it.getString(1), it.getString(2), it.getString(3))
            }.firstOrNull() ?: return@transaction TicketResult.NotAllowed("Không tìm thấy yêu cầu.")
            if (cur[0] == "CANCELLED" || cur[0] == "RESOLVED") return@transaction TicketResult.NotAllowed("Yêu cầu này đã đóng.")
            if (cur[2] != null) return@transaction TicketResult.NotAllowed("Yêu cầu đã được chuyển cho bác sĩ.")
            val doctor = tx.query("SELECT TOP 1 MaBacSi FROM dbo.PhanCongBacSi WHERE MaHoSoThaiKy = ? AND ThoiDiemKetThuc IS NULL ORDER BY ThoiDiemBatDau DESC", cur[1]) { it.getString(1) }
                .firstOrNull() ?: return@transaction TicketResult.NotAllowed("Hồ sơ chưa có bác sĩ phụ trách. Nhờ quản trị phân công trước.")
            tx.execute("UPDATE dbo.YeuCauSauKham SET MaBacSiPhuTrach = ?, TrangThai = 'IN_PROGRESS', HanXuLy = ? WHERE MaYeuCau = ?",
                doctor, Timestamp(System.currentTimeMillis() + days * 86_400_000L), id)
            thongBao.createIn(tx, doctor, ThongBaoType.FOLLOW_UP, "Yêu cầu được chuyển", "Yêu cầu YC${id.takeLast(5)} cần bác sĩ phản hồi.", dedupKey = "YC-ROUTE-$id")
            nhatKy.logIn(tx, staffId, "YeuCauSauKham", id, "ROUTE_TO_DOCTOR", newData = mapOf("bac_si" to doctor))
            TicketResult.Done(id)
        }
    }

    /** Lễ tân trả lời thủ tục hành chính (chỉ khi CHƯA chuyển bác sĩ); bệnh nhân nhận thông báo. */
    suspend fun replyAdmin(staffId: String, id: String, text: String): TicketResult {
        if (text.isBlank()) return TicketResult.NotAllowed("Nhập nội dung phản hồi.")
        return DbHelper.transaction { tx ->
            val cur = tx.query(
                """SELECT y.TrangThai, y.MaBacSiPhuTrach, h.MaBenhNhan FROM dbo.YeuCauSauKham y WITH (UPDLOCK) JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = y.MaHoSoThaiKy
                   WHERE y.MaYeuCau = ?""", id) { arrayOf(it.getString(1), it.getString(2), it.getString(3)) }.firstOrNull() ?: return@transaction TicketResult.NotAllowed("Không tìm thấy yêu cầu.")
            if (cur[1] != null) return@transaction TicketResult.NotAllowed("Yêu cầu đã chuyển bác sĩ; lễ tân không trả lời nội dung chuyên môn.")
            if (cur[0] == "CANCELLED") return@transaction TicketResult.NotAllowed("Yêu cầu đã hủy.")
            addMessage(tx, id, staffId, text, "REPLY")
            tx.execute("UPDATE dbo.YeuCauSauKham SET TrangThai = 'IN_PROGRESS' WHERE MaYeuCau = ?", id)
            thongBao.createIn(tx, cur[2]!!, ThongBaoType.FOLLOW_UP, "Phòng khám đã phản hồi", "Yêu cầu YC${id.takeLast(5)} đã có phản hồi.", dedupKey = "YC-REPLY-${Ids.next("N")}")
            nhatKy.logIn(tx, staffId, "YeuCauSauKham", id, "REPLY_ADMIN")
            TicketResult.Done(id)
        }
    }

    /** Xin bệnh nhân bổ sung thông tin (lễ tân khi chưa chuyển, hoặc bác sĩ phụ trách). */
    suspend fun requestInfo(actorId: String, id: String, text: String, asDoctor: Boolean): TicketResult {
        if (text.isBlank()) return TicketResult.NotAllowed("Nhập nội dung cần bổ sung.")
        return DbHelper.transaction { tx ->
            val cur = tx.query(
                """SELECT y.TrangThai, y.MaBacSiPhuTrach, h.MaBenhNhan, y.MaHoSoThaiKy FROM dbo.YeuCauSauKham y WITH (UPDLOCK) JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = y.MaHoSoThaiKy
                   WHERE y.MaYeuCau = ?""", id) { arrayOf(it.getString(1), it.getString(2), it.getString(3), it.getString(4)) }.firstOrNull() ?: return@transaction TicketResult.NotAllowed("Không tìm thấy yêu cầu.")
            if (cur[0] == "CANCELLED" || cur[0] == "RESOLVED") return@transaction TicketResult.NotAllowed("Yêu cầu đã đóng.")
            if (asDoctor) {
                if (cur[1] != actorId) return@transaction TicketResult.NotAllowed("Yêu cầu này không được giao cho bạn.")
                val assigned = tx.query("SELECT 1 FROM dbo.PhanCongBacSi WHERE MaHoSoThaiKy = ? AND MaBacSi = ? AND ThoiDiemKetThuc IS NULL", cur[3], actorId) { it.getInt(1) }
                if (assigned.isEmpty()) return@transaction TicketResult.NotAllowed("Bạn không còn phụ trách hồ sơ này.")
            }
            if (!asDoctor && cur[1] != null) return@transaction TicketResult.NotAllowed("Yêu cầu đã chuyển bác sĩ.")
            addMessage(tx, id, actorId, text, "REQUEST_INFO")
            tx.execute("UPDATE dbo.YeuCauSauKham SET TrangThai = 'NEEDS_INFO' WHERE MaYeuCau = ?", id)
            thongBao.createIn(tx, cur[2]!!, ThongBaoType.FOLLOW_UP, "Cần bổ sung thông tin", "Yêu cầu YC${id.takeLast(5)} cần bạn bổ sung.", dedupKey = "YC-INFO-${Ids.next("N")}")
            nhatKy.logIn(tx, actorId, "YeuCauSauKham", id, "REQUEST_INFO")
            TicketResult.Done(id)
        }
    }

    // ------------------------------------------------------------------ bác sĩ (BS11, BS12)

    private val doctorScope = """ y.MaBacSiPhuTrach = ? AND EXISTS (SELECT 1 FROM dbo.PhanCongBacSi p
        WHERE p.MaHoSoThaiKy = y.MaHoSoThaiKy AND p.MaBacSi = y.MaBacSiPhuTrach AND p.ThoiDiemKetThuc IS NULL) """

    suspend fun inboxForDoctor(doctorId: String): List<Ticket> = DbHelper.query(
        select + " WHERE $doctorScope AND y.TrangThai <> 'CANCELLED' ORDER BY CASE y.TrangThai WHEN 'RESOLVED' THEN 1 ELSE 0 END, y.HanXuLy", doctorId
    ) { it.toTicket() }

    suspend fun threadForDoctor(doctorId: String, id: String): TicketThread? =
        DbHelper.queryOne(select + " WHERE y.MaYeuCau = ? AND $doctorScope", id, doctorId) { it.toTicket() }?.let { TicketThread(it, messages(id)) }

    suspend fun replyAsDoctor(doctorId: String, id: String, text: String): TicketResult {
        if (text.isBlank()) return TicketResult.NotAllowed("Nhập nội dung phản hồi.")
        return DbHelper.transaction { tx ->
            val cur = tx.query(
                "SELECT y.TrangThai, h.MaBenhNhan FROM dbo.YeuCauSauKham y WITH (UPDLOCK) JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = y.MaHoSoThaiKy WHERE y.MaYeuCau = ? AND $doctorScope", id, doctorId
            ) { it.getString(1) to it.getString(2) }.firstOrNull() ?: return@transaction TicketResult.NotAllowed("Yêu cầu này không được giao cho bạn.")
            if (cur.first == "CANCELLED") return@transaction TicketResult.NotAllowed("Yêu cầu đã hủy.")
            addMessage(tx, id, doctorId, text, "REPLY")
            tx.execute("UPDATE dbo.YeuCauSauKham SET TrangThai = 'RESOLVED', ThoiDiemGiaiQuyet = SYSUTCDATETIME() WHERE MaYeuCau = ?", id)
            thongBao.createIn(tx, cur.second, ThongBaoType.FOLLOW_UP, "Bác sĩ đã phản hồi", "Yêu cầu YC${id.takeLast(5)} đã có phản hồi từ bác sĩ.", dedupKey = "YC-DR-${Ids.next("N")}")
            nhatKy.logIn(tx, doctorId, "YeuCauSauKham", id, "REPLY_DOCTOR")
            TicketResult.Done(id)
        }
    }

    // ------------------------------------------------------------------ mẫu phản hồi (LT12, QTV10)

    suspend fun templates(): List<Triple<String, String, String>> = DbHelper.query(
        "SELECT MaMau, Ten, NoiDung FROM dbo.MauPhanHoi WHERE DangHoatDong = 1 ORDER BY Nhom, Ten"
    ) { Triple(it.getString(1), it.getString(2), it.getString(3)) }
}
