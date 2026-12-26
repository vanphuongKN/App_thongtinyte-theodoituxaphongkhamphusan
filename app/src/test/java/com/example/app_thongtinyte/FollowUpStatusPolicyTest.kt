package com.example.app_thongtinyte

import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.util.FollowUpStatusPolicy
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Kiểm thử quy tắc cập nhật trạng thái lịch hẹn/theo dõi (không cần CSDL). */
class FollowUpStatusPolicyTest {

    @Test fun scope_allows_only_appointment_and_followup_tables() {
        assertNull(FollowUpStatusPolicy.validateScope("LichKham"))
        assertNull(FollowUpStatusPolicy.validateScope("MocHen"))
        assertNull(FollowUpStatusPolicy.validateScope("CongViecTheoDoi"))
    }

    @Test fun scope_blocks_clinical_conclusion_and_health_metrics() {
        assertNotNull(FollowUpStatusPolicy.validateScope("BenhAn"))
        assertNotNull(FollowUpStatusPolicy.validateScope("ChiSoThaiKy"))
        assertNotNull(FollowUpStatusPolicy.validateScope("DonThuoc"))
    }

    @Test fun appointment_status_transitions() {
        assertNull(FollowUpStatusPolicy.validateAppointmentTransition(LichKhamStatus.BOOKED, LichKhamStatus.CHECKED_IN))
        assertNull(FollowUpStatusPolicy.validateAppointmentTransition(LichKhamStatus.BOOKED, LichKhamStatus.CANCELLED))
        assertNull(FollowUpStatusPolicy.validateAppointmentTransition(LichKhamStatus.BOOKED, LichKhamStatus.NO_SHOW))
        assertNull(FollowUpStatusPolicy.validateAppointmentTransition(LichKhamStatus.CHECKED_IN, LichKhamStatus.IN_PROGRESS))
        assertNull(FollowUpStatusPolicy.validateAppointmentTransition(LichKhamStatus.IN_PROGRESS, LichKhamStatus.COMPLETED))

        assertNotNull(FollowUpStatusPolicy.validateAppointmentTransition(LichKhamStatus.COMPLETED, LichKhamStatus.CANCELLED))
        assertNotNull(FollowUpStatusPolicy.validateAppointmentTransition(LichKhamStatus.CANCELLED, LichKhamStatus.BOOKED))
        assertNotNull(FollowUpStatusPolicy.validateAppointmentTransition(LichKhamStatus.NO_SHOW, LichKhamStatus.CHECKED_IN))
    }

    @Test fun moc_status_transitions() {
        assertNull(FollowUpStatusPolicy.validateMocTransition("PENDING", "DONE"))
        assertNull(FollowUpStatusPolicy.validateMocTransition("PENDING", "CANCELLED"))

        assertNotNull(FollowUpStatusPolicy.validateMocTransition("DONE", "CANCELLED"))
        assertNotNull(FollowUpStatusPolicy.validateMocTransition("CANCELLED", "DONE"))
        assertNotNull(FollowUpStatusPolicy.validateMocTransition("PENDING", "UNKNOWN"))
    }

    @Test fun care_task_status_transitions() {
        assertNull(FollowUpStatusPolicy.validateCareTaskTransition("PENDING", "PATIENT_REPORTED"))
        assertNull(FollowUpStatusPolicy.validateCareTaskTransition("PENDING", "COMPLETED"))
        assertNull(FollowUpStatusPolicy.validateCareTaskTransition("PENDING", "CANCELLED"))
        assertNull(FollowUpStatusPolicy.validateCareTaskTransition("PATIENT_REPORTED", "PENDING"))
        assertNull(FollowUpStatusPolicy.validateCareTaskTransition("PATIENT_REPORTED", "COMPLETED"))
        assertNull(FollowUpStatusPolicy.validateCareTaskTransition("PATIENT_REPORTED", "CANCELLED"))

        assertNotNull(FollowUpStatusPolicy.validateCareTaskTransition("COMPLETED", "CANCELLED"))
        assertNotNull(FollowUpStatusPolicy.validateCareTaskTransition("CANCELLED", "PENDING"))
        assertNotNull(FollowUpStatusPolicy.validateCareTaskTransition("PENDING", "INVALID"))
    }
}
