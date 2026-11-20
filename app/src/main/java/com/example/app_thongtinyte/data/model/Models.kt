package com.example.app_thongtinyte.data.model

import com.example.app_thongtinyte.core.model.AccountStatus
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.session.Role

/** Một dòng nhật ký hoạt động (NhatKyHeThong). Thời gian là mili-giây UTC; hiển thị qua TimeUtil. */
data class NhatKy(
    val id: String,
    val actorId: String?,
    val actorName: String?,      // null = tác vụ hệ thống
    val objectName: String,
    val objectId: String,
    val action: String,
    val reason: String?,
    val createdUtc: Long,
)

/** Một thông báo trong ứng dụng (ThongBao). */
data class ThongBao(
    val id: String,
    val userId: String,
    val type: ThongBaoType?,
    val title: String,
    val body: String,
    val scheduledUtc: Long,
    val readUtc: Long?,
    val lichKhamId: String?,
    val congViecId: String?,
    val yeuCauId: String?,
) {
    val isRead get() = readUtc != null
}

/** Nhân sự (bác sĩ / lễ tân / quản trị) cho màn QTV04. */
data class StaffAccount(
    val id: String,
    val fullName: String,
    val role: Role?,
    val phone: String,
    val email: String?,
    val status: AccountStatus?,
)

/** Dịch vụ khám (DichVu). Giá tính bằng đồng (VND). */
data class Service(
    val id: String,
    val name: String,
    val description: String?,
    val price: Long,
    val durationMin: Int,
)

/** Bác sĩ thực hiện một dịch vụ. */
data class Doctor(
    val id: String,
    val name: String,
    val title: String?,
    val specialty: String?,
    val room: String?,
    val description: String?,
) {
    /** Chữ cái đầu để vẽ ảnh đại diện: "Lê Hoàng Lan" -> "LH" (hai chữ đầu, như Figma). */
    val initials: String
        get() = name.trim().split(" ").filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase().ifEmpty { "?" }
}

/** Một khung giờ khám của bác sĩ; [available] = còn trống và chưa bị khóa. Thời gian là mili-giây UTC. */
data class Slot(
    val id: String,
    val doctorId: String,
    val startUtc: Long,
    val endUtc: Long,
    val available: Boolean,
)

/** Hồ sơ thai kỳ. Ngày lưu dạng epoch day (xem DateUtil). [confirmed] = bác sĩ đã xác nhận. */
data class PregnancyProfile(
    val id: String,
    val patientId: String,
    val name: String,
    val lmpDay: Long?,
    val dueDay: Long?,
    val confirmed: Boolean,
    val history: String?,
    val allergy: String?,
    val createdUtc: Long,
)

/** Lịch khám của bệnh nhân (kèm thông tin để hiển thị). */
data class Appointment(
    val id: String,
    val profileId: String,
    val profileName: String,
    val slotId: String,
    val doctorId: String,
    val doctorName: String,
    val specialty: String?,
    val room: String?,
    val serviceId: String,
    val serviceName: String,
    val price: Long,
    val durationMin: Int,
    val reason: String?,
    val status: LichKhamStatus?,
    val qrToken: String?,        // hex của MaBamQR; nội dung mã QR
    val startUtc: Long,
    val endUtc: Long,
    val queueNo: Int?,           // số thứ tự sau check-in
    val servingNo: Int?,         // số đang khám
)

/**
 * Lịch khám nhìn từ quầy lễ tân. CHỈ chứa thông tin hành chính (người, giờ, dịch vụ, trạng thái),
 * KHÔNG có chẩn đoán, đơn thuốc hay nội dung chuyên môn.
 */
data class CounterAppointment(
    val id: String,
    val profileId: String,
    val profileName: String,
    val patientId: String,
    val patientName: String,
    val patientPhone: String?,
    val doctorId: String,
    val doctorName: String,
    val room: String?,
    val serviceName: String,
    val price: Long,
    val status: LichKhamStatus?,
    val late: Boolean,
    val qrToken: String?,
    val startUtc: Long,
    val endUtc: Long,
    val queueNo: Int?,
    val queueId: String?,
) {
    /** Mã ngắn dễ đọc/nhập tại quầy, ví dụ "LK2ES0D". */
    val code: String get() = "LK" + id.takeLast(5)
}

/** Một lượt chờ trong hàng đợi hôm nay (HangDoiKham). [priority] > 0 = được ưu tiên xếp trước. */
data class QueueEntry(
    val id: String,
    val appointmentId: String,
    val code: String,
    val patientName: String,
    val doctorId: String,
    val doctorName: String,
    val room: String?,
    val serviceName: String,
    val number: Int,
    val priority: Int,
    val status: String,
    val checkedInUtc: Long,
)

/** Một ca trong hàng đợi / danh sách của bác sĩ. Bác sĩ chỉ thấy ca của chính mình. */
data class DoctorCase(
    val appointmentId: String,
    val profileId: String,
    val profileName: String,
    val lmpDay: Long?,
    val patientId: String,
    val patientName: String,
    val reason: String?,
    val serviceName: String,
    val price: Long,
    val status: LichKhamStatus?,
    val startUtc: Long,
    val queueId: String?,
    val queueNo: Int?,
    val queueStatus: String?,
    val priority: Int,
) {
    val code: String get() = "CK" + appointmentId.takeLast(5)
}

/** Một phiên bản bệnh án. [status]: DRAFT (nháp) / SIGNED (đã xác nhận) / VOID (bị thay bằng bản mới). */
data class BenhAn(
    val id: String,
    val appointmentId: String,
    val version: Int,
    val previousId: String?,
    val adjustReason: String?,
    val symptoms: String?,
    val findings: String?,
    val conclusion: String?,
    val advice: String?,
    val followUpDay: Long?,
    val status: String,
    val signedUtc: Long?,
) {
    val isDraft get() = status == "DRAFT"
    val isSigned get() = status == "SIGNED"
}

/** Hồ sơ thai kỳ nhìn từ bác sĩ có quyền xem. */
data class DoctorProfileView(
    val profile: PregnancyProfile,
    val patientName: String,
    val assignedDoctorName: String?,
    val assignmentActive: Boolean,
    val basis: String?,
    val confirmedUtc: Long?,
)

/** Hóa đơn của một ca khám. */
data class Invoice(val id: String, val number: String, val amount: Long, val status: String, val createdUtc: Long)

/** Bệnh nhân nhìn từ quầy lễ tân (LT05). Chỉ thông tin hành chính. */
data class CounterPatient(
    val id: String,
    val name: String,
    val phone: String,
    val birthDay: Long?,
    val status: AccountStatus?,
    val profileId: String?,
    val profileName: String?,
    val profileConfirmed: Boolean,
) {
    /** SĐT che bớt để đối chiếu định danh: 0905 *** 025. */
    val maskedPhone: String get() = if (phone.length >= 7) phone.take(4) + " ••• " + phone.takeLast(3) else phone
    val hasAccount: Boolean get() = status == AccountStatus.ACTIVE
}

/** Thuốc trong danh mục (Thuoc). */
data class Medicine(val id: String, val name: String, val strength: String, val form: String, val unit: String)

/** Một dòng thuốc trong đơn. Thông tin thuốc được CHỤP LẠI lúc kê (đổi danh mục sau này không ảnh hưởng đơn cũ). */
data class RxItem(
    val medicineId: String,
    val name: String,
    val strength: String,
    val form: String,
    val unit: String,
    val dose: String,
    val route: String?,
    val instructions: String,
    val quantity: Double?,
    val startDay: Long,
    val endDay: Long,
    val timesPerDay: Int?,
)

/** Một phiên bản đơn thuốc. [status]: DRAFT / ISSUED / VOID. */
data class Prescription(
    val id: String,
    val appointmentId: String,
    val version: Int,
    val previousId: String?,
    val adjustReason: String?,
    val status: String,
    val issuedUtc: Long?,
    val items: List<RxItem>,
) {
    val isDraft get() = status == "DRAFT"
    val isIssued get() = status == "ISSUED"
    val code: String get() = "DT" + id.takeLast(5)
}

/** Một lần đo thai kỳ (ChiSoThaiKy). */
data class Metric(
    val id: String,
    val measuredUtc: Long,
    val ageDays: Int,
    val weightG: Double?,
    val fetalHeartRate: Int?,
    val source: String,
    val verified: Boolean,
    val motherKg: Double? = null,       // cân nặng mẹ (kg)
    val systolic: Int? = null,          // huyết áp tâm thu (mmHg)
    val diastolic: Int? = null,         // huyết áp tâm trương (mmHg)
    val fundalCm: Double? = null,       // cao tử cung (cm)
    val bellyCm: Double? = null,        // vòng bụng (cm)
    val glucose: Double? = null,        // đường huyết (mmol/L)
) {
    /** "21+3" (tuần + ngày). */
    val ageText: String get() = "${ageDays / 7}+${ageDays % 7}"
}

/** Tệp đính kèm của ca khám (TepDinhKem). Nội dung chỉ tải khi cần mở. */
data class CaseFile(val id: String, val name: String, val mime: String, val size: Long, val patientCanView: Boolean, val uploadedUtc: Long)

/** Lịch hẹn bị ảnh hưởng khi khóa một khung giờ. */
data class AffectedAppointment(val appointmentId: String, val patientName: String, val startUtc: Long, val status: String)

/** Khung giờ làm việc kèm trạng thái khóa / đã có lịch (QTV07, BS03). */
data class WorkSlot(
    val id: String, val doctorId: String, val startUtc: Long, val endUtc: Long,
    val locked: Boolean, val lockReason: String?, val bookedCount: Int,
)
