# AN TÂM – Thông tin y tế và theo dõi từ xa cho phòng khám phụ sản

Ứng dụng Android (Kotlin, View/XML, Material 3) dùng cơ sở dữ liệu **PostgreSQL trên Supabase** dùng chung cho cả nhóm, với 4 vai trò: **bệnh nhân, bác sĩ, lễ tân, quản trị**. Một màn đăng nhập chung, ứng dụng tự mở đúng giao diện theo vai trò. Nhiều máy thao tác cùng lúc vẫn thấy cùng một dữ liệu: màn lịch hẹn và hàng chờ tự tải lại mỗi 5–10 giây, và hai máy không thể đặt trùng một khung giờ.

## 1. Yêu cầu

| Thành phần | Ghi chú |
|---|---|
| Android Studio | Bản hỗ trợ Android Gradle Plugin 9.3.3 |
| JDK | 17 trở lên (dùng JDK đi kèm Android Studio là được) |
| Android SDK | API 37 để build |
| Thiết bị chạy | Máy ảo hoặc điện thoại Android 8.0 (API 26) trở lên, có Internet |
| Tài khoản Supabase | Gói miễn phí là đủ |

## 2. Dựng CSDL trên Supabase (một người làm, một lần)

1. Vào [supabase.com](https://supabase.com) → *New project*. Chọn vùng **Southeast Asia (Singapore)**, đặt mật khẩu database và lưu lại.
2. Mở *SQL Editor*, chạy lần lượt hai file (dán nội dung rồi bấm *Run*):
   1. [`database/supabase_schema.sql`](database/supabase_schema.sql): tạo bảng, chỉ mục (gồm chỉ mục chống đặt trùng khung giờ), view và role `antam_app`.
   2. [`database/supabase_seed.sql`](database/supabase_seed.sql): dữ liệu mẫu và tài khoản demo. Chỉ chạy trên CSDL trống, chạy lại sẽ không ghi đè.
3. Đặt mật khẩu cho role của ứng dụng (tự chọn mật khẩu mạnh, **không ghi vào file nào trong dự án**):

   ```sql
   ALTER ROLE antam_app WITH PASSWORD '<mật khẩu của bạn>';
   ```
4. Vào *Project Settings → Database → Connection string*, chọn **Session pooler** (dùng được qua IPv4, cổng 5432). Ghi lại *host* và *project ref*.

> Gói miễn phí tự **tạm dừng sau 7 ngày không hoạt động**. Nếu app không kết nối được, vào dashboard bấm *Restore project*.

## 3. Cấu hình kết nối (mỗi thành viên, trên máy mình)

Sao chép file mẫu rồi điền thông số:

```powershell
Copy-Item db.properties.example db.properties
```

```properties
db.host=aws-0-ap-southeast-1.pooler.supabase.com
db.port=5432
db.name=postgres
db.user=antam_app.<project-ref>
db.password=<mật khẩu đã đặt ở bước 2.3>
db.sslmode=require
```

`db.host` là host của Session pooler; `db.user` có đuôi `.<project-ref>` khi dùng pooler. Mỗi giá trị nằm trên một dòng riêng, không ghi chú cùng dòng.

- `db.properties` đã nằm trong `.gitignore`, **không bao giờ commit** file này. Người dựng CSDL gửi các giá trị trên cho thành viên qua kênh riêng.
- Sau khi sửa file, build lại ứng dụng để thông số có hiệu lực.
- Chạy CSDL cục bộ thay vì Supabase: đặt `db.host=127.0.0.1`, `db.sslmode=disable`, rồi `adb reverse tcp:<cổng> tcp:<cổng>` cho máy ảo/điện thoại.

## 4. Chạy ứng dụng

1. Mở thư mục dự án bằng Android Studio và chờ Gradle đồng bộ.
2. Mở máy ảo, hoặc cắm điện thoại đã bật *USB debugging*.
3. Bấm **Run**, hoặc cài bằng dòng lệnh:

   ```powershell
   .\gradlew :app:installDebug
   ```

Chỉ build file APK: `.\gradlew :app:assembleDebug`, kết quả ở `app\build\outputs\apk\debug\app-debug.apk`.

## 5. Tài khoản mẫu

Đăng nhập bằng số điện thoại. Mật khẩu của mọi tài khoản mẫu là **`123456`**.

| Vai trò | Số điện thoại | Ghi chú |
|---|---|---|
| Quản trị | 0901234567 | |
| Bác sĩ | 0902000001 · 0902000002 · 0902000003 | Lan · Anh · Hân |
| Lễ tân | 0903000001 · 0903000002 | 0903000003 đang bị khóa, để thử "Mở khóa" |
| Bệnh nhân | 0905000025 · 0905000026 · 0905000027 · 0905000029 | |
| Hồ sơ tại quầy chưa có tài khoản | 0905000028 | Liên kết bằng mã `123456` |

**Thanh toán** dùng cổng VNPAY **mô phỏng**, không phát sinh tiền thật: thẻ `9704198526191432198`, OTP `123456`. Mã xác thực đăng ký và khôi phục mật khẩu cũng được mô phỏng, hiện ngay trên màn hình.

**Đặt lịch** cần có khung giờ còn trống. Nếu màn đặt lịch báo hết khung giờ, đăng nhập quản trị → *Lịch khám* → *Thiết lập ca làm* để tạo thêm.

## 6. Làm việc nhiều máy cùng lúc

- Màn **lịch hẹn, hàng chờ, trang chủ, lịch làm việc, chọn khung giờ** tự tải lại mỗi 5–10 giây và ngay khi quay lại màn hình. Việc tải chạy nền, không hiện vòng chờ nên không làm đơ giao diện; lỗi mạng thoáng qua không xóa dữ liệu đang hiển thị.
- **Chống đặt trùng:** CSDL có chỉ mục duy nhất `UX_LichKham_KhungGioChiemCho`, mỗi khung giờ chỉ có một lịch đang giữ chỗ. Máy đến sau nhận thông báo "khung giờ vừa có người đặt" và danh sách khung giờ được làm mới.
- **Số thứ tự hàng chờ** được cấp trong giao dịch có khóa theo bác sĩ và ngày nên hai quầy check-in cùng lúc không bị trùng số.

## 7. Kiểm thử

> **Cảnh báo:** các bài kiểm thử tích hợp chạy trực tiếp trên CSDL cấu hình trong `db.properties` và **để lại dữ liệu** (tên bắt đầu bằng `UT-`). Lệnh `.\gradlew :app:testDebugUnitTest` chạy cả các bài này. Hãy trỏ `db.properties` sang một CSDL thử riêng (ví dụ PostgreSQL cục bộ), đừng chạy trên CSDL Supabase dùng để demo.

```powershell
# Chỉ kiểm thử đơn giản, không đụng CSDL
.\gradlew :app:testDebugUnitTest --tests "*.ExampleUnitTest" --tests "*.SqlDialectTest"

# Luồng nghiệp vụ trên CSDL thật
.\gradlew :app:testDebugUnitTest --tests "*.BusinessFlowsSqlIntegrationTest"

# Nhiều máy cùng lúc: đặt trùng khung giờ, cấp số thứ tự hàng chờ
.\gradlew :app:testDebugUnitTest --tests "*.ConcurrencyIntegrationTest"
```

## 8. Lỗi thường gặp

| Hiện tượng | Cách xử lý |
|---|---|
| App báo không kết nối được CSDL | Kiểm tra mạng và `db.properties`; project Supabase có thể đã tạm dừng (bước 2); thử Session pooler thay vì Direct connection (Direct chỉ có IPv6) |
| `password authentication failed` / `Tenant or user not found` | Sai mật khẩu, hoặc `db.user` thiếu đuôi `.<project-ref>` khi dùng pooler |
| Thay `db.properties` mà app vẫn như cũ | Build và cài lại ứng dụng, thông số được nhúng lúc build |
| Màn hình báo "khung giờ vừa có người đặt" | Bình thường: máy khác đặt trước; chọn khung giờ khác |
| Tiếng Việt bị lỗi font trong SQL Editor | Dán lại file ở dạng UTF-8 |

## 9. Cấu trúc thư mục

```
app/src/main/java/com/example/app_thongtinyte/
  core/       kết nối CSDL (pool, chuyển cú pháp SQL), phiên đăng nhập, thanh toán mô phỏng, tự tải lại màn hình
  data/       model và repository (truy vấn SQL)
  feature/    màn hình theo nghiệp vụ và vai trò (patient, doctor, reception, admin, ...)
database/     script CSDL: supabase_schema.sql, supabase_seed.sql (đang dùng); ClinicDb_PhuSanTuNhan.sql (SQL Server cũ, chỉ để tham khảo)
db.properties.example   mẫu cấu hình kết nối
```
