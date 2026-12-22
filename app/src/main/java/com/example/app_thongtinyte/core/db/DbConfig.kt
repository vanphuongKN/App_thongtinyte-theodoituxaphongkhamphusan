package com.example.app_thongtinyte.core.db

import com.example.app_thongtinyte.BuildConfig

/**
 * Cấu hình kết nối CSDL dùng chung (Supabase / PostgreSQL). Giá trị đọc từ `db.properties` ở thư mục gốc dự án
 * lúc build (xem db.properties.example) – KHÔNG ghi mật khẩu vào mã nguồn và KHÔNG commit db.properties.
 *
 * Supabase: dùng "Session pooler" (IPv4, cổng 5432), user dạng `antam_app.<project-ref>`, sslmode=require.
 * PostgreSQL trên máy: sslmode=disable; máy ảo/điện thoại cần `adb reverse tcp:<cổng> tcp:<cổng>` và host 127.0.0.1.
 */
object DbConfig {
    val HOST: String get() = BuildConfig.DB_HOST
    val PORT: Int get() = BuildConfig.DB_PORT
    val DATABASE: String get() = BuildConfig.DB_NAME
    val USER: String get() = BuildConfig.DB_USER
    val PASSWORD: String get() = BuildConfig.DB_PASSWORD
    val SSL_MODE: String get() = BuildConfig.DB_SSLMODE

    val isConfigured: Boolean get() = HOST.isNotBlank() && USER.isNotBlank()

    /**
     * - stringtype=unspecified: tham số chuỗi do server tự suy ra kiểu (so sánh/ghi DATE, TIMESTAMP bằng chuỗi vẫn đúng).
     * - prepareThreshold=0: không dùng prepared statement phía server → chạy được cả qua Transaction pooler (cổng 6543).
     */
    val url: String
        get() = "jdbc:postgresql://$HOST:$PORT/$DATABASE?sslmode=$SSL_MODE&connectTimeout=8&loginTimeout=8" +
            "&socketTimeout=30&tcpKeepAlive=true&stringtype=unspecified&prepareThreshold=0&ApplicationName=AnTam"
}
