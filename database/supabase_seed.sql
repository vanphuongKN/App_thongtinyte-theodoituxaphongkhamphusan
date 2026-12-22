-- =============================================================
-- AN TÂM – DỮ LIỆU MẪU CHO SUPABASE / POSTGRESQL (chạy SAU supabase_schema.sql)
-- Mật khẩu mọi tài khoản mẫu: 123456 (băm SHA-256, giống app).
--   Quản trị  : 0901234567
--   Bác sĩ    : 0902000001 (Lan) · 0902000002 (Anh) · 0902000003 (Hân)
--   Lễ tân    : 0903000001 (Hà) · 0903000002 (Lan Anh) · 0903000003 (Nam – đang bị khóa)
--   Bệnh nhân : 0905000025 (Linh) · 0905000026 (Mai) · 0905000027 (Nhung) · 0905000029 (Ngân)
--               0905000028 (Trúc: hồ sơ tạo tại quầy, chưa có tài khoản; mã liên kết 123456)
-- Ngày giờ tính theo NGÀY CHẠY SCRIPT (hôm nay, hôm qua, tuần sau…). Giờ lưu UTC, giờ Việt Nam = UTC+7.
-- Chỉ chạy được một lần trên CSDL trống (đã có người dùng AD001 thì dừng).
-- =============================================================
SET search_path TO dbo, public;

DO $seed$
DECLARE
    h       text      := encode(sha256(convert_to('123456', 'UTF8')), 'hex');
    now_ts  timestamp := date_trunc('second', timezone('utc', now()));
    today   date      := (date_trunc('second', timezone('utc', now())) + interval '7 hours')::date;
    v_i     int;
    v_m     int;
    v_dy    date;
    v_doc   text;
    f1 text; f2 text; f3 text; f4 text; f5 text; f6 text;
BEGIN
    IF EXISTS (SELECT 1 FROM dbo.NguoiDung WHERE MaNguoiDung = 'AD001') THEN
        RAISE EXCEPTION 'CSDL đã có dữ liệu mẫu (AD001). Dùng CSDL trống.';
    END IF;

    -- ---------- 1. Nhân sự, bệnh nhân, danh mục cơ bản ----------
    INSERT INTO dbo.NguoiDung (MaNguoiDung, MaTraCuu, HoTen, NgaySinh, SoDienThoai, ThuDienTu, DiaChi, MatKhauBam, VaiTro, TrangThai) VALUES
    ('AD001', 'AD001', 'Võ Văn Phương',   '1990-05-12', '0901234567', 'phuong.admin@antam.vn',   'Đà Nẵng', h, 'ADMIN',     'ACTIVE'),
    ('LT001', 'LT001', 'Trần Thu Hà',     '1995-03-08', '0903000001', 'ha.letan@antam.vn',       'Đà Nẵng', h, 'RECEPTION', 'ACTIVE'),
    ('BS001', 'BS001', 'Lê Hoàng Lan',    '1985-09-20', '0902000001', 'lan.bacsi@antam.vn',      'Đà Nẵng', h, 'DOCTOR',    'ACTIVE'),
    ('BS002', 'BS002', 'Nguyễn Minh Anh', '1988-01-15', '0902000002', 'anh.bacsi@antam.vn',      'Đà Nẵng', h, 'DOCTOR',    'ACTIVE'),
    ('BN025', 'BN025', 'Trần Ngọc Linh',  '1996-11-02', '0905000025', 'linh.tran@example.com',   'Hải Châu, Đà Nẵng', h, 'PATIENT', 'ACTIVE'),
    ('BS003', 'BS003', 'Phạm Gia Hân',    '1990-07-04', '0902000003', 'han.bacsi@antam.vn',      'Đà Nẵng', h, 'DOCTOR',    'ACTIVE'),
    ('LT002', 'LT002', 'Nguyễn Lan Anh',  '1997-12-21', '0903000002', 'lananh.letan@antam.vn',   'Đà Nẵng', h, 'RECEPTION', 'ACTIVE'),
    ('LT003', 'LT003', 'Hoàng Văn Nam',   '1993-02-17', '0903000003', 'nam.letan@antam.vn',      'Đà Nẵng', h, 'RECEPTION', 'LOCKED'),
    ('BN026', 'BN026', 'Nguyễn Thị Mai',  '1994-04-09', '0905000026', 'mai.nguyen@example.com',  'Thanh Khê, Đà Nẵng', h, 'PATIENT', 'ACTIVE'),
    ('BN027', 'BN027', 'Phạm Hồng Nhung', '1992-08-30', '0905000027', 'nhung.pham@example.com',  'Sơn Trà, Đà Nẵng',   h, 'PATIENT', 'ACTIVE'),
    ('BN029', 'BN029', 'Đặng Kim Ngân',   '1998-01-25', '0905000029', 'ngan.dang@example.com',   'Liên Chiểu, Đà Nẵng', h, 'PATIENT', 'ACTIVE');
    INSERT INTO dbo.NguoiDung (MaNguoiDung, MaTraCuu, HoTen, NgaySinh, SoDienThoai, DiaChi, MatKhauBam, VaiTro, TrangThai)
    VALUES ('BN028', 'BN028', 'Võ Thanh Trúc', '1995-06-14', '0905000028', 'Cẩm Lệ, Đà Nẵng', NULL, 'PATIENT', 'INACTIVE');

    INSERT INTO dbo.ChuyenKhoa (MaChuyenKhoa, Ten) VALUES ('CK01', 'Sản phụ khoa'), ('CK02', 'Siêu âm sản khoa');
    INSERT INTO dbo.BacSi (MaBacSi, MaChuyenKhoa, ChucDanh, MoTa, PhongKham) VALUES
    ('BS001', 'CK01', 'BS. Sản phụ khoa',     'Khám thai và theo dõi thai kỳ', 'Phòng 02'),
    ('BS002', 'CK01', 'BS. Sản phụ khoa',     'Khám phụ khoa',                 'Phòng 01'),
    ('BS003', 'CK02', 'BS. Siêu âm sản khoa', 'Siêu âm thai, đo thai và sàng lọc hình thái', 'Phòng 03');
    INSERT INTO dbo.BenhNhan (MaBenhNhan, TenNguoiLienHeKhanCap, SoDienThoaiKhanCap) VALUES
    ('BN025', 'Nguyễn Văn Nam', '0905999999'), ('BN026', 'Trần Văn Hùng', '0905888001'),
    ('BN027', 'Lê Thị Hoa', '0905888002'),     ('BN028', 'Võ Văn Tâm',    '0905888003'),
    ('BN029', 'Đặng Văn Khoa', '0905888004');

    INSERT INTO dbo.DichVu (MaDichVu, Ten, MoTa, DonGia, ThoiLuongPhut) VALUES
    ('DV001', 'Khám thai định kỳ', 'Theo dõi sức khỏe mẹ và bé theo từng giai đoạn thai kỳ', 300000, 30),
    ('DV002', 'Siêu âm thai',      'Siêu âm theo dõi thai kỳ',                          400000, 30),
    ('DV003', 'Khám phụ khoa',     'Khám và tư vấn phụ khoa',                           250000, 30),
    ('DV004', 'Khám sau sinh',     'Kiểm tra sức khỏe mẹ sau sinh',                     280000, 30),
    ('DV005', 'Tư vấn dinh dưỡng thai kỳ', 'Hướng dẫn chế độ ăn và bổ sung vi chất',    200000, 20);
    INSERT INTO dbo.DichVuBacSi (MaBacSi, MaDichVu) VALUES
    ('BS001','DV001'),('BS001','DV002'),('BS001','DV003'),('BS002','DV001'),('BS002','DV003'),
    ('BS001','DV004'),('BS002','DV004'),('BS002','DV005'),
    ('BS003','DV001'),('BS003','DV002'),('BS003','DV003'),('BS003','DV005');

    INSERT INTO dbo.Thuoc (MaThuoc, Ten, HoatChat, HamLuong, DangBaoChe, DonViTinh) VALUES
    ('T001', 'Thuốc minh họa A', 'Hoạt chất demo A', 'Hàm lượng demo', 'Viên nén', 'viên'),
    ('T002', 'Thuốc minh họa B', 'Hoạt chất demo B', 'Hàm lượng demo', 'Viên nang', 'viên'),
    ('T003', 'Viên sắt (minh họa)',   'Sắt fumarat',    '60 mg',  'Viên nén bao phim', 'viên'),
    ('T004', 'Acid folic (minh họa)', 'Acid folic',     '5 mg',   'Viên nén',          'viên'),
    ('T005', 'Canxi (minh họa)',      'Canxi carbonat', '500 mg', 'Viên nhai',         'viên');

    INSERT INTO dbo.MauPhanHoi (MaMau, Ten, Nhom, NoiDung, MaNguoiCapNhat) VALUES
    ('MPH01', 'Hướng dẫn đổi lịch',   'Lịch hẹn',   'Anh/chị vui lòng chọn khung giờ trống trong mục Lịch khám để dời lịch.', 'AD001'),
    ('MPH02', 'Thủ tục hoàn phí',     'Thanh toán', 'Phòng khám sẽ kiểm tra giao dịch và phản hồi trong 1 ngày làm việc.', 'AD001'),
    ('MPH03', 'Hướng dẫn gửi tệp',    'Hồ sơ',      'Anh/chị có thể đính kèm tệp ảnh hoặc PDF dung lượng tối đa 2 MB.', 'AD001'),
    ('MPH04', 'Giờ làm việc',         'Lịch hẹn',   'Phòng khám làm việc từ 07:30 đến 17:00, thứ Hai đến thứ Bảy. Chủ nhật nghỉ.', 'AD001'),
    ('MPH05', 'Hướng dẫn thanh toán', 'Thanh toán', 'Anh/chị có thể thanh toán trong ứng dụng hoặc tại quầy lễ tân sau khi bác sĩ hoàn tất ca khám.', 'AD001');

    -- ---------- 2. Hồ sơ thai kỳ + phân công ----------
    INSERT INTO dbo.HoSoThaiKy (MaHoSoThaiKy, MaBenhNhan, TenHoSo, NgayDauKyKinhCuoi, NgayDuSinh, CanCuTinhTuoiThai, MaBacSiXacNhan, ThoiDiemXacNhan, TienSuSanKhoa, GhiChuTienSu, GhiChuDiUng) VALUES
    ('HS025','BN025','Thai kỳ lần 1', today-140, today+140, 'Theo ngày kinh cuối',  'BS001', now_ts, 'Chưa sinh lần nào', 'Không ghi nhận', 'Không dị ứng'),
    ('HS027','BN026','Thai kỳ lần 1', today-84,  today+196, 'Theo ngày kinh cuối',  'BS001', now_ts - interval '70 days',  'Chưa sinh lần nào', 'Không ghi nhận', 'Dị ứng penicillin'),
    ('HS028','BN027','Thai kỳ lần 2', today-196, today+84,  'Theo siêu âm tuần 12', 'BS002', now_ts - interval '150 days', 'Đã sinh 1 lần (sinh thường)', 'Thiếu máu nhẹ', 'Không dị ứng'),
    ('HS030','BN029','Thai kỳ lần 1', today-119, today+161, 'Theo ngày kinh cuối',  'BS003', now_ts - interval '100 days', 'Chưa sinh lần nào', 'Không ghi nhận', 'Không dị ứng');
    INSERT INTO dbo.HoSoThaiKy (MaHoSoThaiKy, MaBenhNhan, TenHoSo, NgayDauKyKinhCuoi, TienSuSanKhoa)
    VALUES ('HS029','BN028','Thai kỳ lần 1', today-42, 'Chưa sinh lần nào');
    INSERT INTO dbo.PhanCongBacSi (MaPhanCong, MaHoSoThaiKy, MaBacSi, ThoiDiemBatDau, MaNguoiPhanCong, LyDo) VALUES
    ('PC001','HS025','BS001', now_ts - interval '100 days', 'AD001', 'Phân công ban đầu'),
    ('PC002','HS027','BS001', now_ts - interval '70 days',  'AD001', 'Phân công ban đầu'),
    ('PC003','HS028','BS002', now_ts - interval '150 days', 'AD001', 'Bệnh nhân từng khám với bác sĩ này'),
    ('PC004','HS030','BS003', now_ts - interval '100 days', 'AD001', 'Hồ sơ cần theo dõi siêu âm');
    INSERT INTO dbo.DeNghiPhanCong (MaDeNghi, MaHoSoThaiKy, GhiChuLeTan, TrangThai, MaNguoiGui) VALUES
    ('DN-DM-2', 'HS029', 'Hồ sơ mới tạo tại quầy, cần phân công bác sĩ', 'PENDING', 'LT001');

    -- ---------- 3. Khung giờ 14 ngày tới (giờ VN): BS001 sáng 07:30-11:30 + chiều 13:30-17:00, BS002 và BS003 chỉ chiều; bỏ Chủ nhật ----------
    FOR v_i IN 0..13 LOOP
        v_dy := today + v_i;
        IF extract(dow FROM v_dy) <> 0 THEN
            FOREACH v_doc IN ARRAY ARRAY['BS001','BS002','BS003'] LOOP
                v_m := CASE WHEN v_doc = 'BS001' THEN 450 ELSE 810 END;
                WHILE v_m < 1020 LOOP
                    IF v_m < 690 OR v_m >= 810 THEN
                        INSERT INTO dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao)
                        VALUES ('KG-' || v_doc || '-' || to_char(v_dy, 'YYYYMMDD') || '-' || lpad((v_m/60)::text, 2, '0') || lpad((v_m%60)::text, 2, '0'),
                                v_doc, v_dy::timestamp + make_interval(mins => v_m - 420), v_dy::timestamp + make_interval(mins => v_m - 420 + 30), 'AD001');
                    END IF;
                    v_m := v_m + 30;
                END LOOP;
            END LOOP;
        END IF;
    END LOOP;

    -- khung "mẫu" hôm nay / quá khứ để có lịch sử
    CREATE TEMP TABLE sl (ma varchar(50), doc varchar(50), d int, m int) ON COMMIT DROP;
    INSERT INTO sl VALUES
    ('KG-DM-T1','BS001',   0,  420), ('KG-DM-T2','BS001',   0, 1050), ('KG-DM-T3','BS002',   0, 1050), ('KG-DM-T4','BS003',   0, 1050),
    ('KG-DM-P1','BS001', -21,  540), ('KG-DM-P2','BS001',  -7,  540), ('KG-DM-P3','BS001', -10,  600), ('KG-DM-P4','BS002',  -5,  840),
    ('KG-DM-P5','BS003',  -3,  900), ('KG-DM-P6','BS001', -30,  540), ('KG-DM-P7','BS001',  -2,  900), ('KG-DM-P8','BS002',  -4,  900);
    INSERT INTO dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao)
    SELECT ma, doc, (today + d)::timestamp + make_interval(mins => m - 420), (today + d)::timestamp + make_interval(mins => m - 420 + 30), 'AD001' FROM sl;

    -- khung giờ sắp tới còn trống, dùng cho các lịch đã đặt trước
    SELECT (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS001' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= (today + 2)::timestamp - interval '420 minutes' ORDER BY k.ThoiDiemBatDau OFFSET 2 LIMIT 1) INTO f1;
    SELECT (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS002' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= (today + 9)::timestamp - interval '420 minutes' ORDER BY k.ThoiDiemBatDau OFFSET 1 LIMIT 1) INTO f2;
    SELECT (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS001' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= (today + 1)::timestamp - interval '420 minutes' ORDER BY k.ThoiDiemBatDau OFFSET 4 LIMIT 1) INTO f3;
    SELECT (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS002' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= (today + 3)::timestamp - interval '420 minutes' ORDER BY k.ThoiDiemBatDau OFFSET 2 LIMIT 1) INTO f4;
    SELECT (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS003' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= (today + 5)::timestamp - interval '420 minutes' ORDER BY k.ThoiDiemBatDau OFFSET 1 LIMIT 1) INTO f5;
    SELECT (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS002' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= (today + 1)::timestamp - interval '420 minutes' ORDER BY k.ThoiDiemBatDau OFFSET 3 LIMIT 1) INTO f6;

    -- ---------- 4. Lịch hẹn đủ mọi trạng thái ----------
    CREATE TEMP TABLE lk (ma varchar(50), hs varchar(50), slot varchar(50), doc varchar(50), dv varchar(50), ly varchar(300), gia decimal(18,2),
                          tt varchar(20), kenh varchar(20), nguoi varchar(50), huy varchar(300)) ON COMMIT DROP;
    INSERT INTO lk VALUES
    ('LK-DM-C1','HS025','KG-DM-P1','BS001','DV001', 'Khám thai định kỳ tuần 17',   300000,'COMPLETED','APP',    'BN025', NULL),
    ('LK-DM-C2','HS025','KG-DM-P2','BS001','DV001', 'Khám thai định kỳ tuần 19',   300000,'COMPLETED','APP',    'BN025', NULL),
    ('LK-DM-C3','HS025','KG-DM-T1','BS001','DV001', 'Khám thai định kỳ tuần 20',   300000,'COMPLETED','COUNTER','LT001', NULL),
    ('LK-DM-C4','HS027','KG-DM-P3','BS001','DV001', 'Khám thai lần đầu',            300000,'COMPLETED','APP',    'BN026', NULL),
    ('LK-DM-C5','HS028','KG-DM-P4','BS002','DV001', 'Khám thai tuần 27',            300000,'COMPLETED','PHONE',  'LT001', NULL),
    ('LK-DM-C6','HS030','KG-DM-P5','BS003','DV002', 'Siêu âm thai tuần 16',         400000,'COMPLETED','APP',    'BN029', NULL),
    ('LK-DM-C7','HS025','KG-DM-P6','BS001','DV001', 'Khám thai định kỳ tuần 15',   300000,'COMPLETED','APP',    'BN025', NULL),
    ('LK-DM-T1','HS027','KG-DM-T2','BS001','DV001', 'Khám thai định kỳ',            300000,'BOOKED',     'APP',    'BN026', NULL),
    ('LK-DM-T2','HS028','KG-DM-T3','BS002','DV001', 'Khám thai định kỳ',            300000,'CHECKED_IN', 'APP',    'BN027', NULL),
    ('LK-DM-T3','HS030','KG-DM-T4','BS003','DV002', 'Siêu âm thai',                 400000,'IN_PROGRESS','APP',    'BN029', NULL),
    ('LK-DM-N1','HS027','KG-DM-P7','BS001','DV001', 'Khám thai định kỳ',            300000,'NO_SHOW',    'APP',    'BN026', NULL),
    ('LK-DM-X1','HS028','KG-DM-P8','BS002','DV001', 'Khám thai định kỳ',            300000,'CANCELLED',  'APP',    'BN027', 'Bận việc đột xuất, xin đổi lịch');
    IF f1 IS NOT NULL THEN INSERT INTO lk VALUES ('LK-DM-F1','HS025',f1,'BS001','DV001', 'Khám thai định kỳ tuần 22',  300000,'BOOKED','APP',    'BN025', NULL); END IF;
    IF f2 IS NOT NULL THEN INSERT INTO lk VALUES ('LK-DM-F2','HS025',f2,'BS002','DV005', 'Tư vấn dinh dưỡng',          200000,'BOOKED','APP',    'BN025', NULL); END IF;
    IF f3 IS NOT NULL THEN INSERT INTO lk VALUES ('LK-DM-F3','HS027',f3,'BS001','DV001', 'Khám thai tuần 13',          300000,'BOOKED','APP',    'BN026', NULL); END IF;
    IF f4 IS NOT NULL THEN INSERT INTO lk VALUES ('LK-DM-F4','HS028',f4,'BS002','DV001', 'Khám thai tuần 31',          300000,'BOOKED','APP',    'BN027', NULL); END IF;
    IF f5 IS NOT NULL THEN INSERT INTO lk VALUES ('LK-DM-F5','HS030',f5,'BS003','DV001', 'Khám thai tuần 20',          300000,'BOOKED','APP',    'BN029', NULL); END IF;
    IF f6 IS NOT NULL THEN INSERT INTO lk VALUES ('LK-DM-F6','HS029',f6,'BS002','DV003', 'Khám phụ khoa (đặt tại quầy)',250000,'BOOKED','COUNTER','LT001', NULL); END IF;

    INSERT INTO dbo.LichKham (MaLichKham, MaHoSoThaiKy, MaKhungGio, MaBacSi, MaDichVu, LyDo, DonGiaLucDat, TrangThai, ChiemCho, MaBamQR, MaNguoiTao, ThoiDiemTao,
                              MaNguoiHuy, ThoiDiemHuy, LyDoHuy, ThoiDiemBatDauKham, ThoiDiemHoanTat, KenhDat)
    SELECT l.ma, l.hs, l.slot, l.doc, l.dv, l.ly, l.gia, l.tt, CASE WHEN l.tt IN ('CANCELLED','NO_SHOW') THEN 0 ELSE 1 END,
           sha256(convert_to(gen_random_uuid()::text, 'UTF8')), l.nguoi,
           LEAST(k.ThoiDiemBatDau, now_ts) - interval '2 days',
           CASE WHEN l.tt = 'CANCELLED' THEN l.nguoi END, CASE WHEN l.tt = 'CANCELLED' THEN k.ThoiDiemBatDau - interval '6 hours' END, l.huy,
           CASE WHEN l.tt IN ('COMPLETED','IN_PROGRESS') THEN k.ThoiDiemBatDau + interval '5 minutes' END,
           CASE WHEN l.tt = 'COMPLETED' THEN k.ThoiDiemBatDau + interval '30 minutes' END, l.kenh
    FROM lk l JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.slot;
    INSERT INTO dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioMoi, TrangThaiMoi, MaNguoiThayDoi)
    SELECT 'LS-' || l.ma, l.ma, 'CREATE', l.slot, 'BOOKED', l.nguoi FROM lk l;
    INSERT INTO dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioCu, TrangThaiCu, TrangThaiMoi, LyDo, MaNguoiThayDoi)
    SELECT 'LS-' || l.ma || '-S', l.ma, CASE WHEN l.tt = 'CANCELLED' THEN 'CANCEL' ELSE 'STATUS_CHANGE' END, l.slot, 'BOOKED', l.tt, l.huy, 'LT001'
    FROM lk l WHERE l.tt IN ('CANCELLED','NO_SHOW');

    -- hàng đợi hôm nay
    INSERT INTO dbo.HangDoiKham (MaLuotCho, MaLichKham, MaBacSi, NgayXepHang, SoThuTu, TrangThai, MaNguoiTiepNhan, ThoiDiemGoiLuot) VALUES
    ('Q-DM-C3', 'LK-DM-C3', 'BS001', today, 1, 'DONE',        'LT001', now_ts - interval '1 hour'),
    ('Q-DM-T2', 'LK-DM-T2', 'BS002', today, 1, 'WAITING',     'LT001', NULL),
    ('Q-DM-T3', 'LK-DM-T3', 'BS003', today, 1, 'IN_PROGRESS', 'LT002', now_ts - interval '10 minutes');

    -- khung bị khóa có lịch hẹn → lễ tân cần liên hệ
    IF f4 IS NOT NULL THEN
        UPDATE dbo.KhungGioKham SET BiKhoa = 1, LyDoKhoa = 'Bác sĩ có việc đột xuất' WHERE MaKhungGio = f4;
        INSERT INTO dbo.LienHeLichKham (MaLienHe, MaLichKham, LyDo) VALUES ('LH-DM-1', 'LK-DM-F4', 'Khung giờ bị khóa: Bác sĩ có việc đột xuất');
    END IF;
    IF f5 IS NOT NULL THEN
        INSERT INTO dbo.LienHeLichKham (MaLienHe, MaLichKham, LyDo, TrangThai, KenhLienHe, KetQuaLienHe, MaNguoiLienHe, ThoiDiemLienHe)
        VALUES ('LH-DM-2', 'LK-DM-F5', 'Bác sĩ đổi ca làm', 'DONE', 'PHONE', 'Đã gọi, bệnh nhân giữ nguyên lịch', 'LT001', now_ts - interval '5 hours');
    END IF;

    -- ---------- 5. Kết quả khám, đơn thuốc, chỉ số, tệp ----------
    INSERT INTO dbo.BenhAn (MaBenhAn, MaLichKham, MaHoSoThaiKy, MaBacSi, SoPhienBan, TrieuChung, KetQuaKham, KetLuan, LoiKhuyen, NgayHenTaiKham, TrangThai, ThoiDiemKy, ThoiDiemTao)
    SELECT 'BA-' || right(l.ma, 2), l.ma, l.hs, l.doc, 1,
           'Khám thai theo lịch hẹn, mẹ khỏe, không đau bụng, không ra huyết',
           'Tim thai đều, ối đủ, huyết áp bình thường',
           CASE l.ma WHEN 'LK-DM-C5' THEN 'Thai 27 tuần phát triển bình thường, mẹ thiếu máu nhẹ' WHEN 'LK-DM-C6' THEN 'Hình thái thai bình thường' ELSE 'Thai phát triển bình thường theo tuổi thai' END,
           'Uống đủ nước, ăn đa dạng, nghỉ ngơi hợp lý; đến ngay phòng khám nếu đau bụng hoặc ra huyết.',
           (k.ThoiDiemBatDau + interval '420 minutes' + interval '14 days')::date, 'SIGNED', k.ThoiDiemBatDau + interval '25 minutes', k.ThoiDiemBatDau + interval '10 minutes'
    FROM lk l JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.slot WHERE l.tt = 'COMPLETED';
    INSERT INTO dbo.BenhAn (MaBenhAn, MaLichKham, MaHoSoThaiKy, MaBacSi, SoPhienBan, TrieuChung, KetQuaKham, TrangThai)
    VALUES ('BA-DM-D3', 'LK-DM-T3', 'HS030', 'BS003', 1, 'Siêu âm thai tuần 20, không triệu chứng bất thường', 'Đang đo các chỉ số thai', 'DRAFT');
    UPDATE dbo.BenhAn SET TrangThai = 'VOID' WHERE MaBenhAn = 'BA-C4';
    INSERT INTO dbo.BenhAn (MaBenhAn, MaLichKham, MaHoSoThaiKy, MaBacSi, SoPhienBan, MaBenhAnTruoc, LyDoDieuChinh, TrieuChung, KetQuaKham, KetLuan, LoiKhuyen, TrangThai, ThoiDiemKy, ThoiDiemTao)
    SELECT 'BA-C4-V2', 'LK-DM-C4', 'HS027', 'BS001', 2, 'BA-C4', 'Bổ sung kết quả xét nghiệm máu', 'Khám thai lần đầu, mẹ khỏe', 'Tim thai đều; xét nghiệm máu bình thường',
           'Thai phát triển bình thường, đã bổ sung kết quả xét nghiệm', 'Bổ sung acid folic theo đơn; tái khám sau 4 tuần.', 'SIGNED', k.ThoiDiemBatDau + interval '4 hours', k.ThoiDiemBatDau + interval '3 hours'
    FROM dbo.KhungGioKham k WHERE k.MaKhungGio = 'KG-DM-P3';

    INSERT INTO dbo.ChiSoThaiKy (MaChiSo, MaBenhAn, MaHoSoThaiKy, TuoiThaiTheoNgay, CanNangThaiUocTinhGram, NhipTimThai, ThoiDiemDo, NguonKetQua, MaBacSiKiemChung, ThoiDiemKiemChung)
    SELECT 'CS-DM-' || v.ma, 'BA-' || v.ma, v.hs, v.tuoi, v.can, v.tim, k.ThoiDiemBatDau + interval '15 minutes', 'Siêu âm tại phòng khám', v.bs, k.ThoiDiemBatDau + interval '20 minutes'
    FROM (VALUES ('C7','HS025','BS001',110,  120.0, 156, 'KG-DM-P6'), ('C1','HS025','BS001',119, 150.0, 154, 'KG-DM-P1'), ('C2','HS025','BS001',133, 250.0, 152, 'KG-DM-P2'),
                 ('C3','HS025','BS001',140, 300.0, 150, 'KG-DM-T1'), ('C5','HS028','BS002',191,1000.0, 142, 'KG-DM-P4'), ('C6','HS030','BS003',116, 110.0, 158, 'KG-DM-P5')) v(ma,hs,bs,tuoi,can,tim,slot)
    JOIN dbo.KhungGioKham k ON k.MaKhungGio = v.slot;
    INSERT INTO dbo.ChiSoThaiKy (MaChiSo, MaBenhAn, MaHoSoThaiKy, TuoiThaiTheoNgay, NhipTimThai, ThoiDiemDo, NguonKetQua, MaBacSiKiemChung, ThoiDiemKiemChung)
    SELECT 'CS-DM-C4', 'BA-C4-V2', 'HS027', 74, 165, k.ThoiDiemBatDau + interval '15 minutes', 'Siêu âm tại phòng khám', 'BS001', k.ThoiDiemBatDau + interval '20 minutes' FROM dbo.KhungGioKham k WHERE k.MaKhungGio = 'KG-DM-P3';
    -- bổ sung chỉ số mở rộng cho các lần đo của HS025
    UPDATE dbo.ChiSoThaiKy c SET
        CanNangMeKg = v.mekg, HuyetApTamThu = v.ts, HuyetApTamTruong = v.tt, CaoTuCungCm = v.ctc, VongBungCm = v.vb, DuongHuyetMmol = v.dh
    FROM (SELECT MaChiSo, row_number() OVER (ORDER BY ThoiDiemDo) AS rn FROM dbo.ChiSoThaiKy WHERE MaHoSoThaiKy = 'HS025' AND DaVoHieu = 0) r
    JOIN (VALUES (1, 54.5, 108, 68, 14.0, 78.0, 4.6), (2, 55.8, 110, 70, 16.0, 81.0, 4.7), (3, 57.0, 112, 72, 18.0, 84.0, 4.8), (4, 58.2, 110, 70, 20.0, 87.0, 4.9))
         v(rn, mekg, ts, tt, ctc, vb, dh) ON v.rn = r.rn
    WHERE c.MaChiSo = r.MaChiSo;

    INSERT INTO dbo.DonThuoc (MaDonThuoc, MaBenhAn, MaBacSi, SoPhienBan, TrangThai, ThoiDiemTao, ThoiDiemPhatHanh)
    SELECT 'DT-' || v.ma, v.ba, v.bs, 1, 'ISSUED', k.ThoiDiemBatDau + interval '12 minutes', k.ThoiDiemBatDau + interval '24 minutes'
    FROM (VALUES ('C7','BA-C7','BS001','KG-DM-P6'), ('C2','BA-C2','BS001','KG-DM-P2'), ('C3','BA-C3','BS001','KG-DM-T1'),
                 ('C4','BA-C4-V2','BS001','KG-DM-P3'), ('C6','BA-C6','BS003','KG-DM-P5')) v(ma,ba,bs,slot) JOIN dbo.KhungGioKham k ON k.MaKhungGio = v.slot;
    INSERT INTO dbo.ChiTietDonThuoc (MaChiTietDonThuoc, MaDonThuoc, MaThuoc, TenThuocLucKe, HamLuongLucKe, DangBaoCheLucKe, DonViTinhLucKe, LieuDung, DuongDung, HuongDanSuDung, SoLuong, NgayBatDau, NgayKetThuc, SoLanMoiNgay)
    SELECT v.ct, 'DT-' || v.ma, v.t, v.ten, v.hl, v.dang, 'viên', v.lieu, 'Uống', v.hd, v.sl, today + v.d0, today + v.d1, v.lan
    FROM (VALUES
      ('CT-DM-C7','C7','T003','Viên sắt (minh họa)',   '60 mg',  'Viên nén bao phim', '1 viên', 'Uống sau bữa ăn sáng',          30.0, -30, -1, 1),
      ('CT-DM-C2','C2','T004','Acid folic (minh họa)', '5 mg',   'Viên nén',          '1 viên', 'Uống buổi sáng sau ăn',          14.0,  -7, 6, 1),
      ('CT-DM-C3','C3','T003','Viên sắt (minh họa)',   '60 mg',  'Viên nén bao phim', '1 viên', 'Uống sau bữa ăn, tránh uống cùng trà', 28.0, 0, 13, 2),
      ('CT-DM-C3B','C3','T005','Canxi (minh họa)',     '500 mg', 'Viên nhai',         '1 viên', 'Nhai sau bữa tối',                14.0,  0, 13, 1),
      ('CT-DM-C4','C4','T004','Acid folic (minh họa)', '5 mg',   'Viên nén',          '1 viên', 'Uống buổi sáng',                  28.0, -10, 17, 1),
      ('CT-DM-C6','C6','T005','Canxi (minh họa)',      '500 mg', 'Viên nhai',         '1 viên', 'Nhai sau bữa tối',                30.0,  -3, 26, 1)
    ) v(ct,ma,t,ten,hl,dang,lieu,hd,sl,d0,d1,lan);
    INSERT INTO dbo.NhacUongThuoc (MaNhacThuoc, MaChiTietDonThuoc, GioNhac) VALUES
    ('NT-DM-1','CT-DM-C2','08:00'), ('NT-DM-2','CT-DM-C3','08:00'), ('NT-DM-3','CT-DM-C3','20:00'), ('NT-DM-4','CT-DM-C3B','20:00'), ('NT-DM-5','CT-DM-C6','20:00');

    INSERT INTO dbo.TepDinhKem (MaTep, MaBenhAn, TenTep, KhoaLuuTru, KieuNoiDungTep, DungLuongByte, NoiDung, ChoPhepBenhNhanXem, MaNguoiCongBo, ThoiDiemCongBo, MaNguoiTaiLen)
    SELECT 'TP-DM-1', 'BA-C3', 'ket-qua-sieu-am.txt', 'db/TP-DM-1', 'text/plain', octet_length(b.x), b.x, 1, 'BS001', k.ThoiDiemBatDau + interval '28 minutes', 'BS001'
    FROM dbo.KhungGioKham k, (SELECT convert_to('KET QUA SIEU AM (mau)  Tuoi thai 20 tuan 0 ngay. Tim thai 150 lan/phut. Nuoc oi du. Nhau bam thanh sau.', 'UTF8') AS x) b WHERE k.MaKhungGio = 'KG-DM-T1';
    INSERT INTO dbo.TepDinhKem (MaTep, MaBenhAn, TenTep, KhoaLuuTru, KieuNoiDungTep, DungLuongByte, NoiDung, ChoPhepBenhNhanXem, MaNguoiTaiLen)
    SELECT 'TP-DM-2', 'BA-C2', 'ghi-chu-noi-bo.txt', 'db/TP-DM-2', 'text/plain', octet_length(b.x), b.x, 0, 'BS001'
    FROM (SELECT convert_to('Ghi chu noi bo cua bac si (benh nhan khong xem)', 'UTF8') AS x) b;

    -- ---------- 6. Hóa đơn, thanh toán, hoàn phí ----------
    INSERT INTO dbo.HoaDon (MaHoaDon, SoHoaDon, MaLichKham, SoTienPhaiThu, MaNguoiTao, ThoiDiemTao)
    SELECT 'HD-DM-' || right(l.ma, 2), 'HDDM' || right(l.ma, 2), l.ma, l.gia, l.doc, k.ThoiDiemBatDau + interval '32 minutes' FROM lk l JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.slot WHERE l.tt = 'COMPLETED';
    INSERT INTO dbo.ThanhToan (MaThanhToan, MaHoaDon, KenhThanhToan, MaThamChieuCongThanhToan, MaGiaoDichCongThanhToan, KhoaXuLyMotLan, SoTien, TrangThai, MaNguoiThuTien, ThoiDiemTao, ThoiDiemThanhToan)
    SELECT 'TT-DM-' || right(v.ma, 2), 'HD-DM-' || right(v.ma, 2), v.kenh, CASE WHEN v.kenh = 'VNPAY_SANDBOX' THEN 'TT-DM-' || right(v.ma, 2) END,
           CASE WHEN v.kenh = 'VNPAY_SANDBOX' THEN 'SIM1400' || right(v.ma, 2) END, 'DM-PAY-' || v.ma, hd.SoTienPhaiThu, 'SUCCEEDED',
           CASE WHEN v.kenh = 'CASH_SIMULATED' THEN 'LT001' END, k.ThoiDiemBatDau + interval '35 minutes', k.ThoiDiemBatDau + interval '36 minutes'
    FROM (VALUES ('LK-DM-C1','CASH_SIMULATED','KG-DM-P1'), ('LK-DM-C2','VNPAY_SANDBOX','KG-DM-P2'), ('LK-DM-C4','VNPAY_SANDBOX','KG-DM-P3'),
                 ('LK-DM-C5','CASH_SIMULATED','KG-DM-P4'), ('LK-DM-C6','VNPAY_SANDBOX','KG-DM-P5'), ('LK-DM-C7','CASH_SIMULATED','KG-DM-P6')) v(ma,kenh,slot)
    JOIN dbo.HoaDon hd ON hd.MaHoaDon = 'HD-DM-' || right(v.ma, 2) JOIN dbo.KhungGioKham k ON k.MaKhungGio = v.slot;

    INSERT INTO dbo.YeuCauHoanPhi (MaHoanPhi, MaThanhToan, KhoaXuLyMotLan, SoTien, LyDo, TrangThai, MaNguoiYeuCau, ThoiDiemYeuCau, GhiChuKetQua) VALUES
    ('HP-DM-4', 'TT-DM-C4', 'DM-RF-4', 150000, 'Thu phí hai lần cho một buổi khám',     'REQUESTED', 'BN026', now_ts - interval '20 hours', 'Đã đối chiếu: khớp giao dịch VNPAY, số tiền 300.000 đ'),
    ('HP-DM-5', 'TT-DM-C5', 'DM-RF-5', 100000, 'Bác sĩ miễn một phần phí tư vấn',       'REQUESTED', 'BN027', now_ts - interval '3 hours',  NULL);
    INSERT INTO dbo.YeuCauHoanPhi (MaHoanPhi, MaThanhToan, KhoaXuLyMotLan, SoTien, LyDo, TrangThai, MaNguoiYeuCau, ThoiDiemYeuCau, MaNguoiXetDuyet, ThoiDiemXetDuyet, GhiChuXetDuyet, GhiChuKetQua)
    VALUES ('HP-DM-6', 'TT-DM-C6', 'DM-RF-6', 100000, 'Dịch vụ siêu âm chỉ thực hiện một phần', 'APPROVED', 'BN029', now_ts - interval '1 day', 'AD001', now_ts - interval '8 hours', 'Đồng ý hoàn một phần', 'Đã đối chiếu: khớp giao dịch');
    INSERT INTO dbo.YeuCauHoanPhi (MaHoanPhi, MaThanhToan, KhoaXuLyMotLan, SoTien, LyDo, TrangThai, MaNguoiYeuCau, ThoiDiemYeuCau, MaNguoiXetDuyet, ThoiDiemXetDuyet, GhiChuXetDuyet, MaNguoiXuLy, ThoiDiemHoanTat, MaThamChieuHoanPhi, GhiChuKetQua)
    VALUES ('HP-DM-7', 'TT-DM-C7', 'DM-RF-7', 100000, 'Thu nhầm dịch vụ', 'SUCCEEDED', 'BN025', now_ts - interval '20 days', 'AD001', now_ts - interval '19 days', 'Đồng ý', 'LT001', now_ts - interval '19 days', 'HP-DM-7',
            'Đã đối chiếu: khớp giao dịch · Đã hoàn (mô phỏng) mã HP-DM-7');

    -- ---------- 7. Sau khám: yêu cầu, trao đổi, việc theo dõi, sàng lọc EPDS ----------
    INSERT INTO dbo.YeuCauSauKham (MaYeuCau, MaHoSoThaiKy, MaBacSiPhuTrach, NhomYeuCau, TieuDeYeuCau, MoTa, TrangThai, HanXuLy, MaNguoiTao, ThoiDiemTao, ThoiDiemGiaiQuyet) VALUES
    ('YC-DM-1', 'HS025', NULL,     'Thủ tục & lịch hẹn', 'Hỏi giờ làm việc dịp lễ',          'Phòng khám có làm việc dịp lễ sắp tới không ạ? Em muốn đặt lịch khám.',             'NEW',         now_ts + interval '2 hours',  'BN025', now_ts - interval '2 hours', NULL),
    ('YC-DM-2', 'HS025', 'BS001',   'Kết quả khám',       'Xin giải thích chỉ số cân nặng thai', 'Cân nặng thai trong lần khám gần nhất có phù hợp với tuổi thai không ạ?',     'IN_PROGRESS', now_ts + interval '1 day',    'BN025', now_ts - interval '5 hours', NULL),
    ('YC-DM-3', 'HS027', 'BS001',   'Thuốc & đơn thuốc',  'Uống acid folic cùng thuốc khác',     'Em có được uống acid folic cùng canxi không ạ?',                                     'RESOLVED',    now_ts - interval '1 day',    'BN026', now_ts - interval '3 days',  now_ts - interval '2 days'),
    ('YC-DM-4', 'HS028', 'BS002',   'Triệu chứng',        'Hay chóng mặt buổi sáng',             'Mấy ngày nay em hay chóng mặt khi đứng dậy buổi sáng.',                              'NEEDS_INFO',  now_ts + interval '1 day',    'BN027', now_ts - interval '1 day',   NULL),
    ('YC-DM-5', 'HS027', NULL,      'Thanh toán',         'Hướng dẫn thanh toán trong ứng dụng', 'Em thanh toán phí khám bằng cách nào ạ?',                                            'IN_PROGRESS', now_ts + interval '6 hours',  'BN026', now_ts - interval '7 hours', NULL);
    INSERT INTO dbo.TinNhanSauKham (MaTinNhan, MaYeuCau, MaNguoiGui, NoiDung, LoaiTinNhan, ThoiDiemTao) VALUES
    ('TN-DM-1',  'YC-DM-1', 'BN025', 'Phòng khám có làm việc dịp lễ sắp tới không ạ? Em muốn đặt lịch khám.',          'QUESTION',     now_ts - interval '2 hours'),
    ('TN-DM-2',  'YC-DM-2', 'BN025', 'Cân nặng thai trong lần khám gần nhất có phù hợp với tuổi thai không ạ?',        'QUESTION',     now_ts - interval '5 hours'),
    ('TN-DM-3',  'YC-DM-3', 'BN026', 'Em có được uống acid folic cùng canxi không ạ?',                                   'QUESTION',     now_ts - interval '3 days'),
    ('TN-DM-4',  'YC-DM-3', 'BS001', 'Có thể uống cùng nhưng nên cách nhau khoảng 2 giờ. Mẹ làm theo đơn thuốc đã kê nhé.', 'REPLY',    now_ts - interval '2 days'),
    ('TN-DM-5',  'YC-DM-4', 'BN027', 'Mấy ngày nay em hay chóng mặt khi đứng dậy buổi sáng.',                            'QUESTION',     now_ts - interval '1 day'),
    ('TN-DM-6',  'YC-DM-4', 'BS002', 'Mẹ cho bác sĩ biết huyết áp đo gần nhất và mẹ có ăn sáng đầy đủ không?',          'REQUEST_INFO', now_ts - interval '20 hours'),
    ('TN-DM-7',  'YC-DM-5', 'BN026', 'Em thanh toán phí khám bằng cách nào ạ?',                                          'QUESTION',     now_ts - interval '7 hours'),
    ('TN-DM-8',  'YC-DM-5', 'LT001', 'Anh/chị có thể thanh toán trong ứng dụng (mục Thanh toán) hoặc tại quầy lễ tân sau khi bác sĩ hoàn tất ca khám.', 'REPLY', now_ts - interval '6 hours');

    INSERT INTO dbo.CongViecTheoDoi (MaCongViec, MaHoSoThaiKy, MaBacSiPhuTrach, TieuDe, HuongDanThucHien, HanXuLy, TrangThai, MaNguoiTao, ThoiDiemTao, ThoiDiemBenhNhanBaoHoanTat, MaNguoiXacNhanHoanTat, ThoiDiemHoanTat, GhiChuHoanTat) VALUES
    ('CV-DM-1', 'HS025', 'BS001', 'Gửi kết quả xét nghiệm đường huyết', 'Chụp rõ kết quả xét nghiệm và báo lại khi đã thực hiện xong.', now_ts + interval '3 days', 'PENDING',          'BS001', now_ts - interval '1 day',   NULL, NULL, NULL, NULL),
    ('CV-DM-2', 'HS027', 'BS001', 'Đo huyết áp tại nhà 3 ngày',         'Mỗi sáng đo huyết áp và ghi lại số liệu.',                        now_ts + interval '2 days', 'PATIENT_REPORTED','BS001', now_ts - interval '4 days',  now_ts - interval '3 hours', NULL, NULL, NULL),
    ('CV-DM-3', 'HS025', 'BS001', 'Đăng ký lớp tiền sản',               'Đăng ký lớp tiền sản tại phòng khám và báo lại.',                 now_ts - interval '5 days', 'COMPLETED',       'BS001', now_ts - interval '12 days', now_ts - interval '8 days', 'BS001', now_ts - interval '7 days', 'Đã xác nhận bệnh nhân tham gia lớp');

    INSERT INTO dbo.KetQuaSangLoc (MaKetQua, MaHoSoThaiKy, DiemEPDS, CoDauHieuKhan, CauTraLoi, TrangThai, ThoiDiemLam) VALUES
    ('SL-DM-01', 'HS027', 14, 1, '[1,2,1,2,1,2,2,1,1,1]', 'ALERT', now_ts - interval '4 hours'),
    ('SL-DM-02', 'HS025',  6, 0, '[1,1,1,0,1,1,0,1,0,0]', 'NEW',   now_ts - interval '2 days');
    INSERT INTO dbo.KetQuaSangLoc (MaKetQua, MaHoSoThaiKy, DiemEPDS, CoDauHieuKhan, CauTraLoi, TrangThai, ThoiDiemLam, MaBacSiLienHe, ThoiDiemLienHe, GhiNhanLienHe)
    VALUES ('SL-DM-03', 'HS028', 12, 1, '[1,1,2,1,2,1,1,2,1,1]', 'CONTACTED', now_ts - interval '6 days', 'BS002', now_ts - interval '6 days', 'Đã gọi điện, hẹn khám sớm và tư vấn tâm lý');

    -- ---------- 8. Thông báo, mã liên kết, nhật ký ----------
    INSERT INTO dbo.ThongBao (MaThongBao, MaNguoiDung, LoaiThongBao, TieuDe, NoiDung, MaLichKham, ThoiDiemDuKienGui, ThoiDiemDaGui, ThoiDiemDaDoc, TrangThai, KhoaChongTrung) VALUES
    ('TB-DM-1', 'BN025', 'APPOINTMENT', 'Đặt lịch thành công',        'Lịch khám sắp tới của bạn đã được xác nhận.',  (SELECT MaLichKham FROM dbo.LichKham WHERE MaLichKham = 'LK-DM-F1'), now_ts - interval '1 day', now_ts - interval '1 day', NULL, 'SENT', 'DM-TB-1'),
    ('TB-DM-2', 'BN025', 'MEDICATION',  'Đến giờ uống thuốc',         'Uống thuốc theo đơn của bác sĩ.',              NULL, now_ts - interval '1 hour', now_ts - interval '1 hour', NULL, 'SENT', 'DM-TB-2'),
    ('TB-DM-3', 'BN025', 'PAYMENT',     'Thanh toán thành công',      'Đã ghi nhận 300.000 đ cho hóa đơn của bạn.',   NULL, now_ts - interval '7 days', now_ts - interval '7 days', now_ts - interval '7 days', 'SENT', 'DM-TB-3'),
    ('TB-DM-4', 'BN025', 'FOLLOW_UP',   'Bác sĩ đã phản hồi',         'Yêu cầu của bạn đã có phản hồi từ bác sĩ.',    NULL, now_ts - interval '3 hours', now_ts - interval '3 hours', NULL, 'SENT', 'DM-TB-4'),
    ('TB-DM-5', 'BS001', 'FOLLOW_UP',   'Cảnh báo sàng lọc tinh thần','Hồ sơ Nguyễn Thị Mai: câu 10 có điểm. Hãy liên hệ bệnh nhân sớm.', NULL, now_ts - interval '4 hours', now_ts - interval '4 hours', NULL, 'SENT', 'DM-TB-5'),
    ('TB-DM-6', 'BN027', 'APPOINTMENT', 'Lịch khám có thay đổi',      'Phòng khám sẽ liên hệ để thống nhất lịch mới.', (SELECT MaLichKham FROM dbo.LichKham WHERE MaLichKham = 'LK-DM-F4'), now_ts - interval '2 hours', now_ts - interval '2 hours', NULL, 'SENT', 'DM-TB-6');
    INSERT INTO dbo.MaXacThuc (MaXacThuc, MaNguoiDung, LoaiMa, MaBamXacThuc, MaNguoiTao, ThoiDiemTao, ThoiDiemHetHan)
    VALUES ('MX-DM-1', 'BN028', 'LINK', sha256(convert_to('123456', 'UTF8')), 'LT001', now_ts, now_ts + interval '30 days');

    INSERT INTO dbo.NhatKyHeThong (MaNhatKy, MaNguoiThucHien, TenDoiTuong, MaDoiTuong, HanhDong, LyDo, DuLieuCu, DuLieuMoi, ThoiDiemTao) VALUES
    ('DM-NK-01', 'AD001', 'NguoiDung',   'BS003',    'CREATE_STAFF',  NULL, NULL, '{"vai_tro":"DOCTOR"}',                          now_ts - interval '20 days'),
    ('DM-NK-02', 'AD001', 'NguoiDung',   'LT003',    'LOCK',          'Tạm khóa trong thời gian nghỉ phép', NULL, '{"trang_thai":"LOCKED"}', now_ts - interval '2 days'),
    ('DM-NK-03', 'AD001', 'DichVu',      'DV002',    'UPDATE',        NULL, '{"don_gia":380000}', '{"don_gia":400000}',           now_ts - interval '15 days'),
    ('DM-NK-04', 'AD001', 'PhanCongBacSi','PC004',   'ASSIGN',        'Hồ sơ cần theo dõi siêu âm', NULL, '{"bac_si":"BS003","ho_so":"HS030"}', now_ts - interval '100 days'),
    ('DM-NK-05', 'AD001', 'CauHinhPhongKham','BOOKING_MIN_HOURS','UPDATE', NULL, '{"gia_tri":"1"}', '{"gia_tri":"2"}',            now_ts - interval '30 days'),
    ('DM-NK-06', 'AD001', 'KhungGioKham','KG-DM-LOCK','LOCK',         'Bác sĩ có việc đột xuất', NULL, '{"lich_bi_anh_huong":1}', now_ts - interval '2 hours'),
    ('DM-NK-07', 'BN026', 'YeuCauHoanPhi','HP-DM-4', 'REQUEST',       'Thu phí hai lần cho một buổi khám', NULL, '{"so_tien":150000}', now_ts - interval '20 hours'),
    ('DM-NK-08', 'LT001', 'YeuCauHoanPhi','HP-DM-4', 'RECONCILE',     'Đã đối chiếu: khớp giao dịch VNPAY', NULL, NULL,          now_ts - interval '18 hours'),
    ('DM-NK-09', 'AD001', 'YeuCauHoanPhi','HP-DM-6', 'APPROVE',       'Đồng ý hoàn một phần', NULL, NULL,                          now_ts - interval '8 hours'),
    ('DM-NK-10', 'LT001', 'YeuCauHoanPhi','HP-DM-7', 'REFUND_DONE',   NULL, NULL, '{"so_tien":100000,"ma_tham_chieu":"HP-DM-7"}',  now_ts - interval '19 days'),
    ('DM-NK-11', 'BS001', 'BenhAn',      'BA-C4-V2', 'SIGN_ADJUSTED', 'Bổ sung kết quả xét nghiệm máu', NULL, NULL,                now_ts - interval '10 days'),
    ('DM-NK-12', 'LT001', 'LichKham',    'LK-DM-N1', 'NO_SHOW',       'Không liên lạc được', NULL, NULL,                           now_ts - interval '2 days'),
    ('DM-NK-13', 'BN027', 'LichKham',    'LK-DM-X1', 'CANCEL',        'Bận việc đột xuất, xin đổi lịch', NULL, NULL,               now_ts - interval '4 days'),
    ('DM-NK-14', 'BS002', 'KetQuaSangLoc','SL-DM-03','EPDS_CONTACTED','Đã gọi điện, hẹn khám sớm', NULL, NULL,                      now_ts - interval '6 days');

    -- ---------- 9. Mốc hẹn siêu âm / xét nghiệm / tiêm chủng ----------
    INSERT INTO dbo.MocHen (MaMoc, MaHoSoThaiKy, Loai, TieuDe, NgayHen, GhiChu, TrangThai, VaiTroTao, MaNguoiTao, ThoiDiemHoanTat) VALUES
    ('MH-DM-01', 'HS025', 'ULTRASOUND', 'Siêu âm hình thái học',          today + 9,  'Nhịn ăn nhẹ, mang theo sổ khám thai.', 'PENDING', 'DOCTOR',  'BS001', NULL),
    ('MH-DM-02', 'HS025', 'LAB',        'Nghiệm pháp dung nạp đường huyết', today + 16, 'Nhịn ăn 8 giờ trước khi lấy máu.',   'PENDING', 'DOCTOR',  'BS001', NULL),
    ('MH-DM-03', 'HS025', 'VACCINE',    'Tiêm phòng uốn ván (mũi 1)',      today + 23, NULL,                                   'PENDING', 'PATIENT', 'BN025', NULL),
    ('MH-DM-04', 'HS025', 'ULTRASOUND', 'Siêu âm đo độ mờ da gáy',        today - 20, 'Kết quả bình thường.',                  'DONE',    'DOCTOR',  'BS001', now_ts),
    ('MH-DM-05', 'HS027', 'ULTRASOUND', 'Siêu âm sàng lọc quý I',         today + 3,  'Đến sớm 15 phút để đăng ký.',          'PENDING', 'DOCTOR',  'BS001', NULL),
    ('MH-DM-06', 'HS027', 'LAB',        'Xét nghiệm máu tổng quát',        today + 5,  NULL,                                   'PENDING', 'PATIENT', 'BN026', NULL),
    ('MH-DM-07', 'HS028', 'VACCINE',    'Tiêm phòng cúm mùa',              today + 7,  'Mang theo sổ tiêm chủng.',              'PENDING', 'DOCTOR',  'BS001', NULL);

    RAISE NOTICE 'Đã nạp dữ liệu mẫu.';
END
$seed$;
