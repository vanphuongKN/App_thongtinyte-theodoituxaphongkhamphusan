package com.example.app_thongtinyte.core.db

/**
 * Cấu hình kết nối SQL Server – chỉ sửa ở MỘT chỗ này.
 *
 * Cách dev (khuyến nghị, KHÔNG cần mở tường lửa): HOST = "127.0.0.1" và mỗi lần mở máy ảo/cắm máy thật chạy:
 *     adb reverse tcp:1433 tcp:1433
 * Cách khác: HOST = IP LAN của máy chạy SQL Server (máy thật) hoặc "10.0.2.2" (máy ảo), và phải mở
 * tường lửa Windows cho cổng 1433 (cân nhắc rủi ro bảo mật).
 */
object DbConfig {
    const val HOST = "127.0.0.1"
    const val PORT = 1433
    const val DATABASE = "ClinicDb_PhuSanTuNhan"
    const val USER = "antam_app"
    const val PASSWORD = "AnTam@2026"
    const val LOGIN_TIMEOUT_SECONDS = 8

    /** jTDS, ssl=off: không mã hóa (phù hợp đồ án chạy mạng nội bộ). jTDS gửi chuỗi dạng Unicode đúng với NVARCHAR. */
    val url: String
        get() = "jdbc:jtds:sqlserver://$HOST:$PORT/$DATABASE;ssl=off;loginTimeout=$LOGIN_TIMEOUT_SECONDS;socketTimeout=30"
}

