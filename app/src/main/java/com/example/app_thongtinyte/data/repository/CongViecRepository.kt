package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.util.FollowUpStatusPolicy
import com.example.app_thongtinyte.core.util.Ids
import com.example.app_thongtinyte.core.util.getUtcMillis
import java.sql.Timestamp

/** Việc theo dõi sau khám do bác sĩ giao (BS10); bệnh nhân báo đã làm, bác sĩ xác nhận hoàn thành. */
data class CareTask(
    val id: String, val profileId: String, val title: String, val guide: String, val dueUtc: Long, val status: String,
    val reportedUtc: Long?, val completedUtc: Long?, val note: String?,
) {
    val code: String get() = "CV" + id.takeLast(5)
    val statusLabel: String get() = when (status) {
        "PENDING" -> "Chưa thực hiện"; "PATIENT_REPORTED" -> "Bệnh nhân đã báo"; "COMPLETED" -> "Đã hoàn thành"; else -> "Đã hủy"
    }
    val isOpen: Boolean get() = status == "PENDING" || status == "PATIENT_REPORTED"
}

sealed interface TaskResult {
    data class Done(val task: CareTask) : TaskResult
    data class NotAllowed(val message: String) : TaskResult
}

/** Chủ sở hữu CongViecTheoDoi. Bác sĩ chỉ giao/xác nhận việc của hồ sơ mình đang phụ trách (phân công còn hiệu lực). */
class CongViecRepository(
    private val nhatKy: NhatKyRepository = NhatKyRepository(),
    private val thongBao: ThongBaoRepository = ThongBaoRepository(),
) {
    private val select = """SELECT c.MaCongViec, c.MaHoSoThaiKy, c.TieuDe, c.HuongDanThucHien, c.HanXuLy, c.TrangThai,
        c.ThoiDiemBenhNhanBaoHoanTat, c.ThoiDiemHoanTat, c.GhiChuHoanTat FROM dbo.CongViecTheoDoi c"""

    private fun java.sql.ResultSet.toTask() = CareTask(
        getString(1), getString(2), getString(3), getString(4), getUtcMillis("HanXuLy") ?: 0L, getString(6),
        getUtcMillis("ThoiDiemBenhNhanBaoHoanTat"), getUtcMillis("ThoiDiemHoanTat"), getString(9),
    )

    private val activeAssignment = """EXISTS (SELECT 1 FROM dbo.PhanCongBacSi p WHERE p.MaHoSoThaiKy = c.MaHoSoThaiKy AND p.MaBacSi = ? AND p.ThoiDiemKetThuc IS NULL)"""

    // ------------------------------------------------------------------ bác sĩ

    suspend fun forDoctor(doctorId: String, profileId: String): List<CareTask> = DbHelper.query(
        "$select WHERE c.MaHoSoThaiKy = ? AND $activeAssignment ORDER BY CASE WHEN c.TrangThai IN ('PENDING','PATIENT_REPORTED') THEN 0 ELSE 1 END, c.HanXuLy",
        profileId, doctorId
    ) { it.toTask() }

    /** Giao việc mới (id = null) hoặc sửa việc chưa hoàn thành. Tiêu đề, hướng dẫn và hạn bắt buộc; hạn phải ở tương lai. */
    suspend fun save(doctorId: String, profileId: String, id: String?, title: String, guide: String, dueUtc: Long): TaskResult {
        if (title.isBlank()) return TaskResult.NotAllowed("Nhập tiêu đề việc cần làm.")
        if (guide.isBlank()) return TaskResult.NotAllowed("Nhập hướng dẫn thực hiện.")
        if (dueUtc <= System.currentTimeMillis()) return TaskResult.NotAllowed("Hạn xử lý phải ở tương lai.")
        return DbHelper.transaction { tx ->
            val patient = tx.query(
                "SELECT h.MaBenhNhan FROM dbo.HoSoThaiKy h WHERE h.MaHoSoThaiKy = ? AND EXISTS (SELECT 1 FROM dbo.PhanCongBacSi p WHERE p.MaHoSoThaiKy = h.MaHoSoThaiKy AND p.MaBacSi = ? AND p.ThoiDiemKetThuc IS NULL)",
                profileId, doctorId
            ) { it.getString(1) }.firstOrNull() ?: return@transaction TaskResult.NotAllowed("Bạn không phụ trách hồ sơ này.")
            val taskId: String
            if (id == null) {
                taskId = Ids.next("CV")
                tx.execute(
                    "INSERT dbo.CongViecTheoDoi (MaCongViec, MaHoSoThaiKy, MaBacSiPhuTrach, TieuDe, HuongDanThucHien, HanXuLy, MaNguoiTao) VALUES (?,?,?,?,?,?,?)",
                    taskId, profileId, doctorId, title.trim().take(200), guide.trim(), Timestamp(dueUtc), doctorId
                )
                thongBao.createIn(tx, patient, ThongBaoType.CARE_TASK, "Việc theo dõi mới", title.trim().take(120), dedupKey = "CV-NEW-$taskId", congViecId = taskId)
                nhatKy.logIn(tx, doctorId, "CongViecTheoDoi", taskId, "CREATE")
            } else {
                taskId = id
                val st = tx.query("SELECT TrangThai FROM dbo.CongViecTheoDoi WHERE MaCongViec = ? AND MaHoSoThaiKy = ?", id, profileId) { it.getString(1) }.firstOrNull()
                    ?: return@transaction TaskResult.NotAllowed("Không tìm thấy việc cần sửa.")
                if (st == "COMPLETED" || st == "CANCELLED") return@transaction TaskResult.NotAllowed("Việc đã đóng, không sửa được.")
                tx.execute("UPDATE dbo.CongViecTheoDoi SET TieuDe = ?, HuongDanThucHien = ?, HanXuLy = ? WHERE MaCongViec = ?", title.trim().take(200), guide.trim(), Timestamp(dueUtc), id)
                nhatKy.logIn(tx, doctorId, "CongViecTheoDoi", id, "UPDATE")
            }
            TaskResult.Done(tx.query("$select WHERE c.MaCongViec = ?", taskId) { it.toTask() }.first())
        }
    }

    /** Bác sĩ xác nhận hoàn thành (ghi chú bắt buộc). Chỉ đổi trạng thái theo dõi, không sửa bệnh án/chỉ số. */
    suspend fun confirm(doctorId: String, taskId: String, note: String): TaskResult {
        FollowUpStatusPolicy.validateScope("CongViecTheoDoi")?.let { return TaskResult.NotAllowed(it) }
        if (note.isBlank()) return TaskResult.NotAllowed("Nhập ghi chú xác nhận.")
        return DbHelper.transaction { tx ->
            val row = tx.query(
                "$select WHERE c.MaCongViec = ? AND $activeAssignment", taskId, doctorId
            ) { it.toTask() }.firstOrNull() ?: return@transaction TaskResult.NotAllowed("Bạn không phụ trách việc này.")
            FollowUpStatusPolicy.validateCareTaskTransition(row.status, "COMPLETED")?.let { return@transaction TaskResult.NotAllowed(it) }
            tx.execute("UPDATE dbo.CongViecTheoDoi SET TrangThai = 'COMPLETED', MaNguoiXacNhanHoanTat = ?, ThoiDiemHoanTat = SYSUTCDATETIME(), GhiChuHoanTat = ? WHERE MaCongViec = ?", doctorId, note.trim().take(900), taskId)
            nhatKy.logIn(tx, doctorId, "CongViecTheoDoi", taskId, "CONFIRM_DONE", reason = note.trim().take(900), oldData = mapOf("trang_thai" to row.status), newData = mapOf("trang_thai" to "COMPLETED"))
            TaskResult.Done(tx.query("$select WHERE c.MaCongViec = ?", taskId) { it.toTask() }.first())
        }
    }

    /** Yêu cầu bệnh nhân bổ sung căn cứ: việc quay về "chưa thực hiện" kèm ghi chú, bệnh nhân được báo. */
    suspend fun requestMore(doctorId: String, taskId: String, note: String): TaskResult {
        FollowUpStatusPolicy.validateScope("CongViecTheoDoi")?.let { return TaskResult.NotAllowed(it) }
        if (note.isBlank()) return TaskResult.NotAllowed("Nhập nội dung cần bổ sung.")
        return DbHelper.transaction { tx ->
            val row = tx.query(
                "SELECT c.TrangThai, h.MaBenhNhan FROM dbo.CongViecTheoDoi c JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = c.MaHoSoThaiKy WHERE c.MaCongViec = ? AND $activeAssignment", taskId, doctorId
            ) { it.getString(1) to it.getString(2) }.firstOrNull() ?: return@transaction TaskResult.NotAllowed("Bạn không phụ trách việc này.")
            if (row.first != "PATIENT_REPORTED" && row.first != "PENDING") return@transaction TaskResult.NotAllowed("Việc này đã đóng.")
            tx.execute("UPDATE dbo.CongViecTheoDoi SET TrangThai = 'PENDING', ThoiDiemBenhNhanBaoHoanTat = NULL, GhiChuHoanTat = ? WHERE MaCongViec = ?", note.trim().take(900), taskId)
            thongBao.createIn(tx, row.second, ThongBaoType.CARE_TASK, "Bác sĩ cần bổ sung căn cứ", note.trim().take(120), dedupKey = "CV-MORE-${Ids.next("N")}", congViecId = taskId)
            nhatKy.logIn(tx, doctorId, "CongViecTheoDoi", taskId, "REQUEST_MORE", reason = note.trim().take(900), oldData = mapOf("trang_thai" to row.first), newData = mapOf("trang_thai" to "PENDING"))
            TaskResult.Done(tx.query("$select WHERE c.MaCongViec = ?", taskId) { it.toTask() }.first())
        }
    }

    /** Bác sĩ hủy việc theo dõi chưa đóng (lý do bắt buộc); không thay đổi kết luận chuyên môn hay chỉ số y tế. */
    suspend fun cancel(doctorId: String, taskId: String, reason: String): TaskResult {
        FollowUpStatusPolicy.validateScope("CongViecTheoDoi")?.let { return TaskResult.NotAllowed(it) }
        if (reason.isBlank()) return TaskResult.NotAllowed("Nhập lý do hủy việc theo dõi.")
        return DbHelper.transaction { tx ->
            val row = tx.query(
                "SELECT c.TrangThai, h.MaBenhNhan FROM dbo.CongViecTheoDoi c JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = c.MaHoSoThaiKy WHERE c.MaCongViec = ? AND $activeAssignment", taskId, doctorId
            ) { it.getString(1) to it.getString(2) }.firstOrNull() ?: return@transaction TaskResult.NotAllowed("Bạn không phụ trách việc này.")
            FollowUpStatusPolicy.validateCareTaskTransition(row.first, "CANCELLED")?.let { return@transaction TaskResult.NotAllowed(it) }
            val cleanReason = reason.trim().take(900)
            tx.execute("UPDATE dbo.CongViecTheoDoi SET TrangThai = 'CANCELLED', GhiChuHoanTat = ? WHERE MaCongViec = ?", cleanReason, taskId)
            thongBao.createIn(tx, row.second, ThongBaoType.CARE_TASK, "Việc theo dõi đã được hủy", cleanReason.take(120), dedupKey = "CV-CANCEL-$taskId", congViecId = taskId)
            nhatKy.logIn(tx, doctorId, "CongViecTheoDoi", taskId, "CANCEL", reason = cleanReason, oldData = mapOf("trang_thai" to row.first), newData = mapOf("trang_thai" to "CANCELLED"))
            TaskResult.Done(tx.query("$select WHERE c.MaCongViec = ?", taskId) { it.toTask() }.first())
        }
    }

    // ------------------------------------------------------------------ bệnh nhân

    suspend fun forPatient(patientId: String, profileId: String): List<CareTask> = DbHelper.query(
        "$select JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = c.MaHoSoThaiKy WHERE h.MaBenhNhan = ? AND c.MaHoSoThaiKy = ? AND c.TrangThai <> 'CANCELLED' ORDER BY c.HanXuLy",
        patientId, profileId
    ) { it.toTask() }

    /** Bệnh nhân báo đã thực hiện; bác sĩ phụ trách được báo để xác nhận. */
    suspend fun report(patientId: String, taskId: String): TaskResult {
        FollowUpStatusPolicy.validateScope("CongViecTheoDoi")?.let { return TaskResult.NotAllowed(it) }
        return DbHelper.transaction { tx ->
            val row = tx.query(
                "SELECT c.TrangThai, c.MaBacSiPhuTrach FROM dbo.CongViecTheoDoi c JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = c.MaHoSoThaiKy WHERE c.MaCongViec = ? AND h.MaBenhNhan = ?", taskId, patientId
            ) { it.getString(1) to it.getString(2) }.firstOrNull() ?: return@transaction TaskResult.NotAllowed("Không tìm thấy việc này.")
            FollowUpStatusPolicy.validateCareTaskTransition(row.first, "PATIENT_REPORTED")?.let { return@transaction TaskResult.NotAllowed(it) }
            tx.execute("UPDATE dbo.CongViecTheoDoi SET TrangThai = 'PATIENT_REPORTED', ThoiDiemBenhNhanBaoHoanTat = SYSUTCDATETIME() WHERE MaCongViec = ?", taskId)
            thongBao.createIn(tx, row.second, ThongBaoType.CARE_TASK, "Bệnh nhân đã báo hoàn thành việc", "Việc CV${taskId.takeLast(5)} chờ bác sĩ xác nhận.", dedupKey = "CV-REP-$taskId-${Ids.next("N")}", congViecId = taskId)
            nhatKy.logIn(tx, patientId, "CongViecTheoDoi", taskId, "PATIENT_REPORT", oldData = mapOf("trang_thai" to row.first), newData = mapOf("trang_thai" to "PATIENT_REPORTED"))
            TaskResult.Done(tx.query("$select WHERE c.MaCongViec = ?", taskId) { it.toTask() }.first())
        }
    }
}
