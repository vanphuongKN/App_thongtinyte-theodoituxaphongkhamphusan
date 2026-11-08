package com.example.app_thongtinyte.core.model

/**
 * Các trạng thái dùng trong DB. Tên hằng số TRÙNG GIÁ TRỊ trong ràng buộc CHECK của bảng
 * (ví dụ LichKham.TrangThai IN ('BOOKED','CHECKED_IN',...)), nên ghi DB bằng `.name` và đọc bằng [parse].
 */
interface Labeled { val label: String }

/** Đọc giá trị chuỗi từ DB thành enum; null nếu không khớp. */
inline fun <reified E> parse(db: String?): E? where E : Enum<E>, E : Labeled =
    enumValues<E>().firstOrNull { it.name == db }

enum class AccountStatus(override val label: String) : Labeled {
    ACTIVE("Đang hoạt động"), LOCKED("Đã khóa"), INACTIVE("Chưa kích hoạt")
}

enum class LichKhamStatus(override val label: String, val occupiesSlot: Boolean) : Labeled {
    BOOKED("Đã đặt", true), CHECKED_IN("Đã check-in", true), IN_PROGRESS("Đang khám", true),
    COMPLETED("Hoàn tất", true), CANCELLED("Đã hủy", false), NO_SHOW("Không đến", false)
}

enum class HangDoiStatus(override val label: String) : Labeled {
    WAITING("Chờ khám"), CALLED("Đã gọi"), IN_PROGRESS("Đang khám"), DONE("Xong"), SKIPPED("Bỏ qua"), CANCELLED("Đã hủy")
}

enum class ThanhToanStatus(override val label: String) : Labeled {
    PENDING("Đang xử lý"), SUCCEEDED("Thành công"), FAILED("Thất bại"), CANCELLED("Đã hủy")
}

enum class KenhThanhToan(override val label: String) : Labeled {
    VNPAY_SANDBOX("VNPAY"), CASH_SIMULATED("Tại quầy")
}

enum class HoanPhiStatus(override val label: String) : Labeled {
    REQUESTED("Chờ kiểm tra"), APPROVED("Đã duyệt"), PROCESSING("Đang hoàn"), SUCCEEDED("Đã hoàn"),
    REJECTED("Từ chối"), FAILED("Thất bại"), CANCELLED("Đã hủy")
}

enum class YeuCauStatus(override val label: String) : Labeled {
    NEW("Chờ tiếp nhận"), IN_PROGRESS("Đang xử lý"), NEEDS_INFO("Cần bổ sung"), RESOLVED("Đã giải quyết"), CANCELLED("Đã hủy")
}

enum class BenhAnStatus(override val label: String) : Labeled {
    DRAFT("Bản nháp"), SIGNED("Đã xác nhận"), VOID("Vô hiệu")
}

enum class DonThuocStatus(override val label: String) : Labeled {
    DRAFT("Bản nháp"), ISSUED("Đã phát hành"), VOID("Vô hiệu")
}

enum class CongViecStatus(override val label: String) : Labeled {
    PENDING("Chờ thực hiện"), PATIENT_REPORTED("Đã báo hoàn tất"), COMPLETED("Hoàn thành"), CANCELLED("Đã hủy")
}

enum class SangLocStatus(override val label: String) : Labeled {
    NEW("Mới"), ALERT("Cảnh báo"), CONTACTED("Đã liên hệ")
}

enum class KenhDat(override val label: String) : Labeled {
    APP("Ứng dụng"), PHONE("Điện thoại"), COUNTER("Tại quầy")
}

enum class ThongBaoType(override val label: String) : Labeled {
    APPOINTMENT("Lịch khám"), MEDICATION("Thuốc"), CARE_TASK("Việc theo dõi"),
    FOLLOW_UP("Sau khám"), PAYMENT("Thanh toán"), SYSTEM("Hệ thống")
}
