package com.example.app_thongtinyte.core.util

import com.example.app_thongtinyte.core.model.CongViecStatus
import com.example.app_thongtinyte.core.model.LichKhamStatus

/**
 * Quy tắc cập nhật trạng thái lịch hẹn và việc theo dõi (NV3).
 * Chỉ cho phép đổi trạng thái trong phạm vi lịch hẹn/theo dõi (LichKham, MocHen, CongViecTheoDoi),
 * tuyệt đối không thay đổi kết luận chuyên môn (BenhAn) hay chỉ số y tế (ChiSoThaiKy).
 */
object FollowUpStatusPolicy {

    val ALLOWED_STATUS_TARGETS = setOf("LichKham", "MocHen", "CongViecTheoDoi")
    val PROTECTED_CLINICAL_TARGETS = setOf("BenhAn", "ChiSoThaiKy")

    private val appointmentTransitions = mapOf(
        LichKhamStatus.BOOKED to setOf(LichKhamStatus.CHECKED_IN, LichKhamStatus.CANCELLED, LichKhamStatus.NO_SHOW),
        LichKhamStatus.CHECKED_IN to setOf(LichKhamStatus.IN_PROGRESS, LichKhamStatus.CANCELLED),
        LichKhamStatus.IN_PROGRESS to setOf(LichKhamStatus.COMPLETED),
    )

    private val mocTransitions = mapOf(
        "PENDING" to setOf("DONE", "CANCELLED"),
    )

    private val careTaskTransitions = mapOf(
        CongViecStatus.PENDING.name to setOf(
            CongViecStatus.PATIENT_REPORTED.name,
            CongViecStatus.COMPLETED.name,
            CongViecStatus.CANCELLED.name,
        ),
        CongViecStatus.PATIENT_REPORTED.name to setOf(
            CongViecStatus.PENDING.name,
            CongViecStatus.COMPLETED.name,
            CongViecStatus.CANCELLED.name,
        ),
    )
    fun validateScope(targetTable: String): String? = when (targetTable) {
        in PROTECTED_CLINICAL_TARGETS -> "Không được phép thay đổi kết luận chuyên môn hoặc chỉ số y tế khi cập nhật trạng thái."
        in ALLOWED_STATUS_TARGETS -> null
        else -> "Đối tượng không thuộc phạm vi cập nhật trạng thái lịch hẹn/theo dõi."
    }
    fun validateAppointmentTransition(
        from: LichKhamStatus, to: LichKhamStatus): String? {
        if (from == to) return "Lịch khám đã ở trạng thái ${to.label}."
        val allowed = appointmentTransitions[from].orEmpty()
        return if (to in allowed) null
        else "Không thể chuyển trạng thái lịch khám từ ${from.label} sang ${to.label}."
    }
    fun validateMocTransition(from: String, to: String): String? {
        if (to != "DONE" && to != "CANCELLED") return "Trạng thái lịch hẹn không hợp lệ."
        if (from == to) return "Lịch hẹn đã ở trạng thái này."
        return if (to in mocTransitions[from].orEmpty()) null
        else "Chỉ cập nhật được lịch hẹn đang chờ xử lý."
    }
    fun validateCareTaskTransition(from: String, to: String): String? {
        if (CongViecStatus.entries.none { it.name == to }) return "Trạng thái việc theo dõi không hợp lệ."
        if (from == to) return "Việc theo dõi đã ở trạng thái này."
        return if (to in careTaskTransitions[from].orEmpty()) null
        else "Việc theo dõi đã đóng hoặc không thể chuyển sang trạng thái yêu cầu."
    }
}
