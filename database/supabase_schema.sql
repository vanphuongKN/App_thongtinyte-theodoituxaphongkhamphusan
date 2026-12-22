-- =============================================================
-- AN TÂM – CẤU TRÚC CSDL CHO SUPABASE / POSTGRESQL (thay ClinicDb_PhuSanTuNhan.sql của SQL Server)
-- Chạy MỘT LẦN trên CSDL trống: Supabase → SQL Editor → dán toàn bộ tệp → Run.
-- Sau đó chạy supabase_seed.sql (dữ liệu mẫu) và đặt mật khẩu cho role antam_app (xem README, mục Supabase).
--
-- Quy ước chuyển đổi so với bản SQL Server:
--   * Giữ nguyên tên bảng/cột và schema "dbo" để code Kotlin không phải đổi tên.
--   * NVARCHAR → varchar/text, DATETIME2(0) → timestamp(0) (luôn lưu giờ UTC), VARBINARY → bytea.
--   * BIT → smallint 0/1 (kiểu dbo.bit01) để các câu "= 1", "= 0" và setBoolean của app chạy không đổi.
--   * ROWVERSION bị bỏ (app không dùng tới).
--   * Thời điểm mặc định = giờ UTC cắt về giây (không làm tròn lên) để không bao giờ nằm ở tương lai.
--   * Chống đặt trùng lịch: chỉ số duy nhất UX_LichKham_KhungGioChiemCho (MaKhungGio WHERE ChiemCho = 1).
-- =============================================================
CREATE SCHEMA IF NOT EXISTS dbo;
SET search_path TO dbo, public;

-- BIT của SQL Server: 0 hoặc 1
CREATE DOMAIN dbo.bit01 AS smallint CHECK (VALUE IN (0, 1));

-- Kiểm tra chuỗi JSON hợp lệ (thay ISJSON)
CREATE OR REPLACE FUNCTION dbo.is_json(v text) RETURNS boolean
LANGUAGE plpgsql IMMUTABLE AS $$
BEGIN
    PERFORM v::jsonb;
    RETURN true;
EXCEPTION WHEN others THEN
    RETURN false;
END $$;

-- =============================================================
-- 1. TÀI KHOẢN, DANH MỤC NHÂN SỰ
-- =============================================================
CREATE TABLE dbo.NguoiDung (
    MaNguoiDung VARCHAR(50) NOT NULL PRIMARY KEY,
    MaTraCuu VARCHAR(50) NOT NULL UNIQUE,
    HoTen VARCHAR(100) NOT NULL,
    NgaySinh DATE NULL,
    SoDienThoai VARCHAR(20) NOT NULL UNIQUE,
    ThuDienTu VARCHAR(254) NULL,
    DiaChi VARCHAR(300) NULL,
    MatKhauBam VARCHAR(512) NULL,
    VaiTro VARCHAR(20) NOT NULL CHECK (VaiTro IN ('PATIENT','DOCTOR','RECEPTION','ADMIN')),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (TrangThai IN ('ACTIVE','LOCKED','INACTIVE')),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    ThoiDiemCapNhat TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    CONSTRAINT UQ_NguoiDung_Ma_VaiTro UNIQUE (MaNguoiDung, VaiTro),
    CONSTRAINT CK_NguoiDung_MatKhau CHECK (MatKhauBam IS NOT NULL OR TrangThai = 'INACTIVE')
);
CREATE UNIQUE INDEX UX_NguoiDung_ThuDienTu ON dbo.NguoiDung(ThuDienTu) WHERE ThuDienTu IS NOT NULL;

CREATE TABLE dbo.BenhNhan (
    MaBenhNhan VARCHAR(50) NOT NULL PRIMARY KEY,
    VaiTroNguoiDung VARCHAR(20) NOT NULL DEFAULT 'PATIENT' CHECK (VaiTroNguoiDung = 'PATIENT'),
    TenNguoiLienHeKhanCap VARCHAR(100) NULL,
    SoDienThoaiKhanCap VARCHAR(20) NULL,
    FOREIGN KEY (MaBenhNhan, VaiTroNguoiDung) REFERENCES dbo.NguoiDung(MaNguoiDung, VaiTro)
);
CREATE TABLE dbo.ChuyenKhoa (
    MaChuyenKhoa VARCHAR(50) NOT NULL PRIMARY KEY,
    Ten VARCHAR(100) NOT NULL UNIQUE,
    DangHoatDong dbo.bit01 NOT NULL DEFAULT 1
);
CREATE TABLE dbo.BacSi (
    MaBacSi VARCHAR(50) NOT NULL PRIMARY KEY,
    VaiTroNguoiDung VARCHAR(20) NOT NULL DEFAULT 'DOCTOR' CHECK (VaiTroNguoiDung = 'DOCTOR'),
    MaChuyenKhoa VARCHAR(50) NULL REFERENCES dbo.ChuyenKhoa(MaChuyenKhoa),
    ChucDanh VARCHAR(100) NULL,
    MoTa TEXT NULL,
    DangHoatDong dbo.bit01 NOT NULL DEFAULT 1,
    PhongKham VARCHAR(50) NULL,
    FOREIGN KEY (MaBacSi, VaiTroNguoiDung) REFERENCES dbo.NguoiDung(MaNguoiDung, VaiTro)
);
CREATE TABLE dbo.MaXacThuc (
    MaXacThuc VARCHAR(50) NOT NULL PRIMARY KEY,
    MaNguoiDung VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    LoaiMa VARCHAR(20) NOT NULL CHECK (LoaiMa IN ('REGISTER','RECOVER','LINK')),
    MaBamXacThuc BYTEA NOT NULL,
    SoLanSai INT NOT NULL DEFAULT 0 CHECK (SoLanSai >= 0),
    MaNguoiTao VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    ThoiDiemHetHan TIMESTAMP(0) NOT NULL,
    ThoiDiemDaDung TIMESTAMP(0) NULL,
    CHECK (ThoiDiemHetHan > ThoiDiemTao)
);
CREATE INDEX IX_MaXacThuc_NguoiDung ON dbo.MaXacThuc(MaNguoiDung, LoaiMa, ThoiDiemDaDung);

-- =============================================================
-- 2. DỊCH VỤ, THUỐC, CẤU HÌNH, KHUNG GIỜ
-- =============================================================
CREATE TABLE dbo.DichVu (
    MaDichVu VARCHAR(50) NOT NULL PRIMARY KEY,
    Ten VARCHAR(200) NOT NULL,
    MoTa VARCHAR(1000) NULL,
    DonGia DECIMAL(18,2) NOT NULL CHECK (DonGia >= 0),
    ThoiLuongPhut INT NOT NULL DEFAULT 30 CHECK (ThoiLuongPhut > 0),
    DangHoatDong dbo.bit01 NOT NULL DEFAULT 1,
    ThoiDiemCapNhat TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp()))
);
CREATE TABLE dbo.Thuoc (
    MaThuoc VARCHAR(50) NOT NULL PRIMARY KEY,
    Ten VARCHAR(200) NOT NULL,
    HoatChat VARCHAR(200) NULL,
    HamLuong VARCHAR(100) NOT NULL,
    DangBaoChe VARCHAR(100) NOT NULL,
    DonViTinh VARCHAR(50) NOT NULL,
    DangHoatDong dbo.bit01 NOT NULL DEFAULT 1
);
CREATE TABLE dbo.CauHinhPhongKham (
    KhoaCauHinh VARCHAR(100) NOT NULL PRIMARY KEY,
    GiaTriCauHinh VARCHAR(1000) NOT NULL,
    MoTa VARCHAR(500) NOT NULL,
    MaNguoiCapNhat VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemCapNhat TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp()))
);
INSERT INTO dbo.CauHinhPhongKham (KhoaCauHinh, GiaTriCauHinh, MoTa) VALUES
('TIME_ZONE',              'SE Asia Standard Time',     'Múi giờ hiển thị và cấp số thứ tự: Việt Nam'),
('PAYMENT_ENVIRONMENT',    'SANDBOX',                   'Chỉ dùng thanh toán thử nghiệm trong đồ án'),
('BOOKING_MIN_HOURS',      '2',                         'Đặt lịch trước giờ khám tối thiểu (giờ)'),
('CANCEL_BEFORE_HOURS',    '4',                         'Hủy lịch trước giờ khám (giờ), chưa check-in'),
('RESCHEDULE_BEFORE_HOURS','4',                         'Dời lịch trước giờ khám (giờ)'),
('FORM_DEADLINE_HOURS',    '4',                         'Hạn tiếp nhận biểu mẫu (giờ làm việc)'),
('DOCTOR_REPLY_DAYS',      '1',                         'Hạn bác sĩ phản hồi (ngày làm việc)'),
('CLINIC_NAME',            'AN TÂM',                    'Tên phòng khám'),
('CLINIC_LOCATION',        'Đà Nẵng',                   'Địa điểm phòng khám'),
('OPENING_HOURS',          '07:30-11:30;13:30-17:00',   'Giờ mở cửa'),
('CLINIC_PHONE',           '0236 123 4567',             'Số điện thoại phòng khám (nút gọi khi cảnh báo EPDS)');
CREATE TABLE dbo.DichVuBacSi (
    MaBacSi VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    MaDichVu VARCHAR(50) NOT NULL REFERENCES dbo.DichVu(MaDichVu),
    DangHoatDong dbo.bit01 NOT NULL DEFAULT 1,
    PRIMARY KEY (MaBacSi, MaDichVu)
);
CREATE TABLE dbo.KhungGioKham (
    MaKhungGio VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBacSi VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemBatDau TIMESTAMP(0) NOT NULL,
    ThoiDiemKetThuc TIMESTAMP(0) NOT NULL,
    BiKhoa dbo.bit01 NOT NULL DEFAULT 0,
    LyDoKhoa VARCHAR(300) NULL,
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    CHECK (ThoiDiemKetThuc > ThoiDiemBatDau),
    CONSTRAINT UQ_KhungGio_BacSi_BatDau UNIQUE (MaBacSi, ThoiDiemBatDau),
    CONSTRAINT UQ_KhungGio_Ma_BacSi UNIQUE (MaKhungGio, MaBacSi)
);
CREATE INDEX IX_KhungGio_BatDau ON dbo.KhungGioKham(ThoiDiemBatDau);

-- =============================================================
-- 3. HỒ SƠ THAI KỲ, PHÂN CÔNG, LỊCH HẸN, HÀNG CHỜ
-- =============================================================
CREATE TABLE dbo.HoSoThaiKy (
    MaHoSoThaiKy VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBenhNhan VARCHAR(50) NOT NULL REFERENCES dbo.BenhNhan(MaBenhNhan),
    TenHoSo VARCHAR(100) NULL,
    NgayDauKyKinhCuoi DATE NULL,
    NgayDuSinh DATE NULL,
    CanCuTinhTuoiThai VARCHAR(200) NULL,
    MaBacSiXacNhan VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemXacNhan TIMESTAMP(0) NULL,
    TienSuSanKhoa TEXT NULL,
    GhiChuTienSu TEXT NULL,
    GhiChuDiUng TEXT NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (TrangThai IN ('ACTIVE','COMPLETED','CLOSED')),
    ThoiDiemDong TIMESTAMP(0) NULL,
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    CHECK ((MaBacSiXacNhan IS NULL AND ThoiDiemXacNhan IS NULL) OR
           (MaBacSiXacNhan IS NOT NULL AND ThoiDiemXacNhan IS NOT NULL)),
    CHECK (NgayDauKyKinhCuoi IS NULL OR NgayDuSinh IS NULL OR NgayDuSinh > NgayDauKyKinhCuoi)
);
CREATE INDEX IX_HoSo_BenhNhan ON dbo.HoSoThaiKy(MaBenhNhan);
CREATE TABLE dbo.PhanCongBacSi (
    MaPhanCong VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    MaBacSi VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemBatDau TIMESTAMP(0) NOT NULL,
    ThoiDiemKetThuc TIMESTAMP(0) NULL,
    MaNguoiPhanCong VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    LyDo VARCHAR(500) NOT NULL,
    CHECK (ThoiDiemKetThuc IS NULL OR ThoiDiemKetThuc > ThoiDiemBatDau)
);
CREATE INDEX IX_PhanCong_QuyenTruyCap ON dbo.PhanCongBacSi(MaHoSoThaiKy, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc);

CREATE TABLE dbo.LichKham (
    MaLichKham VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    MaKhungGio VARCHAR(50) NOT NULL,
    MaBacSi VARCHAR(50) NOT NULL,
    MaDichVu VARCHAR(50) NOT NULL,
    LyDo VARCHAR(500) NULL,
    DonGiaLucDat DECIMAL(18,2) NOT NULL CHECK (DonGiaLucDat >= 0),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'BOOKED'
        CHECK (TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS','COMPLETED','CANCELLED','NO_SHOW')),
    ChiemCho dbo.bit01 NOT NULL DEFAULT 1,
    MaBamQR BYTEA NULL,
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    MaNguoiHuy VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemHuy TIMESTAMP(0) NULL,
    LyDoHuy VARCHAR(500) NULL,
    ThoiDiemBatDauKham TIMESTAMP(0) NULL,
    ThoiDiemHoanTat TIMESTAMP(0) NULL,
    KenhDat VARCHAR(20) NOT NULL DEFAULT 'APP' CHECK (KenhDat IN ('APP','PHONE','COUNTER')),
    DenTre dbo.bit01 NOT NULL DEFAULT 0,
    FOREIGN KEY (MaKhungGio, MaBacSi) REFERENCES dbo.KhungGioKham(MaKhungGio, MaBacSi),
    FOREIGN KEY (MaBacSi, MaDichVu) REFERENCES dbo.DichVuBacSi(MaBacSi, MaDichVu),
    CONSTRAINT UQ_LichKham_Ma_HoSo_BacSi UNIQUE (MaLichKham, MaHoSoThaiKy, MaBacSi),
    CONSTRAINT UQ_LichKham_Ma_BacSi UNIQUE (MaLichKham, MaBacSi),
    CHECK ((TrangThai IN ('CANCELLED','NO_SHOW') AND ChiemCho = 0) OR
           (TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS','COMPLETED') AND ChiemCho = 1)),
    CHECK (TrangThai <> 'CANCELLED' OR
           (MaNguoiHuy IS NOT NULL AND ThoiDiemHuy IS NOT NULL AND LyDoHuy IS NOT NULL)),
    CHECK (TrangThai <> 'COMPLETED' OR (ThoiDiemBatDauKham IS NOT NULL AND ThoiDiemHoanTat IS NOT NULL)),
    CHECK (ThoiDiemHoanTat IS NULL OR (ThoiDiemBatDauKham IS NOT NULL AND ThoiDiemHoanTat >= ThoiDiemBatDauKham))
);
-- CHỐNG ĐẶT TRÙNG: một khung giờ chỉ có tối đa MỘT lịch đang chiếm chỗ, dù hai máy đặt cùng lúc.
CREATE UNIQUE INDEX UX_LichKham_KhungGioChiemCho ON dbo.LichKham(MaKhungGio) WHERE ChiemCho = 1;
CREATE UNIQUE INDEX UX_LichKham_MaBamQR ON dbo.LichKham(MaBamQR) WHERE MaBamQR IS NOT NULL;
CREATE INDEX IX_LichKham_HoSo ON dbo.LichKham(MaHoSoThaiKy, TrangThai);
CREATE INDEX IX_LichKham_BacSi_TrangThai ON dbo.LichKham(MaBacSi, TrangThai);

CREATE TABLE dbo.LichSuLichKham (
    MaLichSu VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLichKham VARCHAR(50) NOT NULL REFERENCES dbo.LichKham(MaLichKham),
    HanhDong VARCHAR(30) NOT NULL CHECK (HanhDong IN ('CREATE','RESCHEDULE','STATUS_CHANGE','CANCEL')),
    MaKhungGioCu VARCHAR(50) NULL REFERENCES dbo.KhungGioKham(MaKhungGio),
    MaKhungGioMoi VARCHAR(50) NULL REFERENCES dbo.KhungGioKham(MaKhungGio),
    TrangThaiCu VARCHAR(20) NULL,
    TrangThaiMoi VARCHAR(20) NOT NULL,
    LyDo VARCHAR(500) NULL,
    MaNguoiThayDoi VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemThayDoi TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp()))
);
CREATE TABLE dbo.HangDoiKham (
    MaLuotCho VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLichKham VARCHAR(50) NOT NULL UNIQUE,
    MaBacSi VARCHAR(50) NOT NULL,
    NgayXepHang DATE NOT NULL,
    SoThuTu INT NOT NULL CHECK (SoThuTu > 0),
    MucUuTien INT NOT NULL DEFAULT 0 CHECK (MucUuTien >= 0),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'WAITING'
        CHECK (TrangThai IN ('WAITING','CALLED','IN_PROGRESS','DONE','SKIPPED','CANCELLED')),
    ThoiDiemTiepNhan TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    MaNguoiTiepNhan VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemGoiLuot TIMESTAMP(0) NULL,
    FOREIGN KEY (MaLichKham, MaBacSi) REFERENCES dbo.LichKham(MaLichKham, MaBacSi),
    UNIQUE (MaBacSi, NgayXepHang, SoThuTu)
);
CREATE INDEX IX_HangDoi_Ngay ON dbo.HangDoiKham(NgayXepHang, MaBacSi, TrangThai);
CREATE TABLE dbo.LichSuHangDoi (
    MaLichSu VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLuotCho VARCHAR(50) NOT NULL REFERENCES dbo.HangDoiKham(MaLuotCho),
    MucUuTienCu INT NOT NULL,
    MucUuTienMoi INT NOT NULL,
    TrangThaiCu VARCHAR(20) NOT NULL,
    TrangThaiMoi VARCHAR(20) NOT NULL,
    LyDo VARCHAR(500) NOT NULL,
    MaNguoiThayDoi VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemThayDoi TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp()))
);

-- =============================================================
-- 4. HÓA ĐƠN, THANH TOÁN, HOÀN PHÍ
-- =============================================================
CREATE TABLE dbo.HoaDon (
    MaHoaDon VARCHAR(50) NOT NULL PRIMARY KEY,
    SoHoaDon VARCHAR(50) NOT NULL UNIQUE,
    MaLichKham VARCHAR(50) NOT NULL UNIQUE REFERENCES dbo.LichKham(MaLichKham),
    SoTienPhaiThu DECIMAL(18,2) NOT NULL CHECK (SoTienPhaiThu >= 0),
    DonViTienTe CHAR(3) NOT NULL DEFAULT 'VND' CHECK (DonViTienTe = 'VND'),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'ISSUED' CHECK (TrangThai IN ('ISSUED','VOID')),
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    LyDoVoHieu VARCHAR(500) NULL,
    CHECK (TrangThai <> 'VOID' OR LyDoVoHieu IS NOT NULL)
);
CREATE TABLE dbo.ThanhToan (
    MaThanhToan VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoaDon VARCHAR(50) NOT NULL REFERENCES dbo.HoaDon(MaHoaDon),
    KenhThanhToan VARCHAR(20) NOT NULL CHECK (KenhThanhToan IN ('VNPAY_SANDBOX','CASH_SIMULATED')),
    MaThamChieuCongThanhToan VARCHAR(100) NULL,
    MaGiaoDichCongThanhToan VARCHAR(100) NULL,
    KhoaXuLyMotLan VARCHAR(100) NOT NULL UNIQUE,
    SoTien DECIMAL(18,2) NOT NULL CHECK (SoTien > 0),
    DonViTienTe CHAR(3) NOT NULL DEFAULT 'VND' CHECK (DonViTienTe = 'VND'),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','SUCCEEDED','FAILED','CANCELLED')),
    MaNguoiThuTien VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    ThoiDiemThanhToan TIMESTAMP(0) NULL,
    LyDoThatBai VARCHAR(500) NULL,
    CHECK (TrangThai <> 'SUCCEEDED' OR ThoiDiemThanhToan IS NOT NULL),
    CHECK (KenhThanhToan <> 'VNPAY_SANDBOX' OR MaThamChieuCongThanhToan IS NOT NULL),
    CHECK (KenhThanhToan <> 'CASH_SIMULATED' OR TrangThai <> 'SUCCEEDED' OR MaNguoiThuTien IS NOT NULL)
);
CREATE UNIQUE INDEX UX_ThanhToan_ThamChieu ON dbo.ThanhToan(KenhThanhToan, MaThamChieuCongThanhToan)
    WHERE MaThamChieuCongThanhToan IS NOT NULL;
CREATE UNIQUE INDEX UX_ThanhToan_GiaoDich ON dbo.ThanhToan(KenhThanhToan, MaGiaoDichCongThanhToan)
    WHERE MaGiaoDichCongThanhToan IS NOT NULL;
CREATE INDEX IX_ThanhToan_HoaDon ON dbo.ThanhToan(MaHoaDon, TrangThai);
CREATE TABLE dbo.YeuCauHoanPhi (
    MaHoanPhi VARCHAR(50) NOT NULL PRIMARY KEY,
    MaThanhToan VARCHAR(50) NOT NULL REFERENCES dbo.ThanhToan(MaThanhToan),
    KhoaXuLyMotLan VARCHAR(100) NOT NULL UNIQUE,
    SoTien DECIMAL(18,2) NOT NULL CHECK (SoTien > 0),
    LyDo VARCHAR(1000) NOT NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'REQUESTED'
        CHECK (TrangThai IN ('REQUESTED','APPROVED','PROCESSING','SUCCEEDED','REJECTED','FAILED','CANCELLED')),
    MaNguoiYeuCau VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemYeuCau TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    MaNguoiXetDuyet VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemXetDuyet TIMESTAMP(0) NULL,
    GhiChuXetDuyet VARCHAR(1000) NULL,
    MaNguoiXuLy VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemHoanTat TIMESTAMP(0) NULL,
    MaThamChieuHoanPhi VARCHAR(100) NULL,
    GhiChuKetQua VARCHAR(1000) NULL,
    CHECK (TrangThai NOT IN ('APPROVED','PROCESSING','SUCCEEDED','REJECTED','FAILED') OR
           (MaNguoiXetDuyet IS NOT NULL AND ThoiDiemXetDuyet IS NOT NULL)),
    CHECK (TrangThai <> 'SUCCEEDED' OR
           (MaNguoiXuLy IS NOT NULL AND ThoiDiemHoanTat IS NOT NULL AND GhiChuKetQua IS NOT NULL))
);
CREATE UNIQUE INDEX UX_HoanPhi_ThamChieu ON dbo.YeuCauHoanPhi(MaThamChieuHoanPhi) WHERE MaThamChieuHoanPhi IS NOT NULL;
CREATE INDEX IX_HoanPhi_ThanhToan ON dbo.YeuCauHoanPhi(MaThanhToan, TrangThai);

-- =============================================================
-- 5. BỆNH ÁN, CHỈ SỐ, ĐƠN THUỐC
-- =============================================================
CREATE TABLE dbo.BenhAn (
    MaBenhAn VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLichKham VARCHAR(50) NOT NULL,
    MaHoSoThaiKy VARCHAR(50) NOT NULL,
    MaBacSi VARCHAR(50) NOT NULL,
    SoPhienBan INT NOT NULL CHECK (SoPhienBan > 0),
    MaBenhAnTruoc VARCHAR(50) NULL,
    LyDoDieuChinh VARCHAR(1000) NULL,
    TrieuChung TEXT NULL,
    KetQuaKham TEXT NULL,
    KetLuan TEXT NULL,
    LoiKhuyen TEXT NULL,
    NgayHenTaiKham DATE NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (TrangThai IN ('DRAFT','SIGNED','VOID')),
    ThoiDiemKy TIMESTAMP(0) NULL,
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    FOREIGN KEY (MaLichKham, MaHoSoThaiKy, MaBacSi) REFERENCES dbo.LichKham(MaLichKham, MaHoSoThaiKy, MaBacSi),
    UNIQUE (MaLichKham, SoPhienBan),
    CONSTRAINT UQ_BenhAn_Ma_LichKham UNIQUE (MaBenhAn, MaLichKham),
    CONSTRAINT UQ_BenhAn_Ma_HoSo UNIQUE (MaBenhAn, MaHoSoThaiKy),
    CONSTRAINT UQ_BenhAn_Ma_BacSi UNIQUE (MaBenhAn, MaBacSi),
    FOREIGN KEY (MaBenhAnTruoc, MaLichKham) REFERENCES dbo.BenhAn(MaBenhAn, MaLichKham),
    CHECK (MaBenhAnTruoc IS NULL OR (MaBenhAnTruoc <> MaBenhAn AND LyDoDieuChinh IS NOT NULL)),
    CHECK (TrangThai <> 'SIGNED' OR (ThoiDiemKy IS NOT NULL AND KetLuan IS NOT NULL))
);
CREATE TABLE dbo.ChiSoThaiKy (
    MaChiSo VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBenhAn VARCHAR(50) NOT NULL,
    MaHoSoThaiKy VARCHAR(50) NOT NULL,
    TuoiThaiTheoNgay INT NOT NULL CHECK (TuoiThaiTheoNgay >= 0),
    CanNangThaiUocTinhGram DECIMAL(10,2) NULL CHECK (CanNangThaiUocTinhGram > 0),
    NhipTimThai INT NULL CHECK (NhipTimThai > 0),
    ThoiDiemDo TIMESTAMP(0) NOT NULL,
    NguonKetQua VARCHAR(500) NOT NULL,
    MaBacSiKiemChung VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemKiemChung TIMESTAMP(0) NULL,
    DaVoHieu dbo.bit01 NOT NULL DEFAULT 0,
    LyDoVoHieu VARCHAR(500) NULL,
    CanNangMeKg DECIMAL(5,1) NULL,
    HuyetApTamThu INT NULL,
    HuyetApTamTruong INT NULL,
    CaoTuCungCm DECIMAL(4,1) NULL,
    VongBungCm DECIMAL(5,1) NULL,
    DuongHuyetMmol DECIMAL(4,1) NULL,
    FOREIGN KEY (MaBenhAn, MaHoSoThaiKy) REFERENCES dbo.BenhAn(MaBenhAn, MaHoSoThaiKy),
    UNIQUE (MaChiSo, MaHoSoThaiKy),
    CHECK ((MaBacSiKiemChung IS NULL AND ThoiDiemKiemChung IS NULL) OR
           (MaBacSiKiemChung IS NOT NULL AND ThoiDiemKiemChung IS NOT NULL)),
    CHECK (DaVoHieu = 0 OR LyDoVoHieu IS NOT NULL),
    CONSTRAINT CK_ChiSo_GiaTriMoRong CHECK (
        (CanNangMeKg IS NULL OR CanNangMeKg BETWEEN 25 AND 250) AND
        (HuyetApTamThu IS NULL OR HuyetApTamThu BETWEEN 60 AND 260) AND
        (HuyetApTamTruong IS NULL OR HuyetApTamTruong BETWEEN 30 AND 160) AND
        ((HuyetApTamThu IS NULL AND HuyetApTamTruong IS NULL) OR (HuyetApTamThu IS NOT NULL AND HuyetApTamTruong IS NOT NULL)) AND
        (CaoTuCungCm IS NULL OR CaoTuCungCm BETWEEN 5 AND 60) AND
        (VongBungCm IS NULL OR VongBungCm BETWEEN 40 AND 200) AND
        (DuongHuyetMmol IS NULL OR DuongHuyetMmol BETWEEN 1 AND 40)),
    CONSTRAINT CK_ChiSo_CoItNhatMotGiaTri CHECK (
        CanNangThaiUocTinhGram IS NOT NULL OR NhipTimThai IS NOT NULL OR CanNangMeKg IS NOT NULL OR HuyetApTamThu IS NOT NULL
        OR CaoTuCungCm IS NOT NULL OR VongBungCm IS NOT NULL OR DuongHuyetMmol IS NOT NULL)
);
CREATE INDEX IX_ChiSo_HoSo ON dbo.ChiSoThaiKy(MaHoSoThaiKy, ThoiDiemDo);
CREATE TABLE dbo.DonThuoc (
    MaDonThuoc VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBenhAn VARCHAR(50) NOT NULL,
    MaBacSi VARCHAR(50) NOT NULL,
    SoPhienBan INT NOT NULL CHECK (SoPhienBan > 0),
    MaDonThuocTruoc VARCHAR(50) NULL REFERENCES dbo.DonThuoc(MaDonThuoc),
    LyDoDieuChinh VARCHAR(1000) NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (TrangThai IN ('DRAFT','ISSUED','VOID')),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    ThoiDiemPhatHanh TIMESTAMP(0) NULL,
    FOREIGN KEY (MaBenhAn, MaBacSi) REFERENCES dbo.BenhAn(MaBenhAn, MaBacSi),
    UNIQUE (MaBenhAn, SoPhienBan),
    CHECK (TrangThai <> 'ISSUED' OR ThoiDiemPhatHanh IS NOT NULL),
    CHECK (MaDonThuocTruoc IS NULL OR (MaDonThuocTruoc <> MaDonThuoc AND LyDoDieuChinh IS NOT NULL))
);
CREATE TABLE dbo.ChiTietDonThuoc (
    MaChiTietDonThuoc VARCHAR(50) NOT NULL PRIMARY KEY,
    MaDonThuoc VARCHAR(50) NOT NULL REFERENCES dbo.DonThuoc(MaDonThuoc),
    MaThuoc VARCHAR(50) NOT NULL REFERENCES dbo.Thuoc(MaThuoc),
    TenThuocLucKe VARCHAR(200) NOT NULL,
    HamLuongLucKe VARCHAR(100) NOT NULL,
    DangBaoCheLucKe VARCHAR(100) NOT NULL,
    DonViTinhLucKe VARCHAR(50) NOT NULL,
    LieuDung VARCHAR(200) NOT NULL,
    DuongDung VARCHAR(100) NULL,
    HuongDanSuDung VARCHAR(1000) NOT NULL,
    SoLuong DECIMAL(10,2) NULL CHECK (SoLuong > 0),
    NgayBatDau DATE NOT NULL,
    NgayKetThuc DATE NOT NULL,
    SoLanMoiNgay INT NULL CHECK (SoLanMoiNgay > 0),
    CHECK (NgayKetThuc >= NgayBatDau)
);
CREATE INDEX IX_ChiTietDonThuoc_DonThuoc ON dbo.ChiTietDonThuoc(MaDonThuoc);
CREATE TABLE dbo.NhacUongThuoc (
    MaNhacThuoc VARCHAR(50) NOT NULL PRIMARY KEY,
    MaChiTietDonThuoc VARCHAR(50) NOT NULL REFERENCES dbo.ChiTietDonThuoc(MaChiTietDonThuoc),
    GioNhac TIME(0) NOT NULL,
    MuiGio VARCHAR(100) NOT NULL DEFAULT 'SE Asia Standard Time',
    DaBat dbo.bit01 NOT NULL DEFAULT 1,
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    UNIQUE (MaChiTietDonThuoc, GioNhac)
);

-- =============================================================
-- 6. VIỆC THEO DÕI, YÊU CẦU, PHẢN HỒI SAU KHÁM, SÀNG LỌC
-- =============================================================
CREATE TABLE dbo.CongViecTheoDoi (
    MaCongViec VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    MaBenhAn VARCHAR(50) NULL,
    MaBacSiPhuTrach VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    TieuDe VARCHAR(200) NOT NULL,
    HuongDanThucHien TEXT NOT NULL,
    HanXuLy TIMESTAMP(0) NOT NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (TrangThai IN ('PENDING','PATIENT_REPORTED','COMPLETED','CANCELLED')),
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    ThoiDiemBenhNhanBaoHoanTat TIMESTAMP(0) NULL,
    MaNguoiXacNhanHoanTat VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemHoanTat TIMESTAMP(0) NULL,
    GhiChuHoanTat VARCHAR(1000) NULL,
    FOREIGN KEY (MaBenhAn, MaHoSoThaiKy) REFERENCES dbo.BenhAn(MaBenhAn, MaHoSoThaiKy),
    UNIQUE (MaCongViec, MaHoSoThaiKy),
    CHECK (TrangThai <> 'COMPLETED' OR (MaNguoiXacNhanHoanTat IS NOT NULL AND ThoiDiemHoanTat IS NOT NULL))
);
CREATE TABLE dbo.YeuCauSauKham (
    MaYeuCau VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    MaBacSiPhuTrach VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
    MaCongViecLienQuan VARCHAR(50) NULL,
    MaChiSoLienQuan VARCHAR(50) NULL,
    NhomYeuCau VARCHAR(100) NOT NULL,
    TieuDeYeuCau VARCHAR(200) NOT NULL,
    MoTa TEXT NOT NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'NEW'
        CHECK (TrangThai IN ('NEW','IN_PROGRESS','NEEDS_INFO','RESOLVED','CANCELLED')),
    HanXuLy TIMESTAMP(0) NULL,
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    ThoiDiemGiaiQuyet TIMESTAMP(0) NULL,
    HanBoSung TIMESTAMP(0) NULL,
    FOREIGN KEY (MaCongViecLienQuan, MaHoSoThaiKy) REFERENCES dbo.CongViecTheoDoi(MaCongViec, MaHoSoThaiKy),
    FOREIGN KEY (MaChiSoLienQuan, MaHoSoThaiKy) REFERENCES dbo.ChiSoThaiKy(MaChiSo, MaHoSoThaiKy),
    CHECK (TrangThai <> 'RESOLVED' OR (MaBacSiPhuTrach IS NOT NULL AND ThoiDiemGiaiQuyet IS NOT NULL))
);
CREATE INDEX IX_YeuCauSauKham_XuLy ON dbo.YeuCauSauKham(MaBacSiPhuTrach, TrangThai, HanXuLy);
CREATE TABLE dbo.TinNhanSauKham (
    MaTinNhan VARCHAR(50) NOT NULL PRIMARY KEY,
    MaYeuCau VARCHAR(50) NOT NULL REFERENCES dbo.YeuCauSauKham(MaYeuCau),
    MaNguoiGui VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    NoiDung TEXT NOT NULL,
    LoaiTinNhan VARCHAR(20) NOT NULL CHECK (LoaiTinNhan IN ('QUESTION','REPLY','REQUEST_INFO','SUPPLEMENT')),
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp()))
);
CREATE INDEX IX_TinNhan_YeuCau ON dbo.TinNhanSauKham(MaYeuCau, ThoiDiemTao);
CREATE TABLE dbo.KetQuaSangLoc (
    MaKetQua VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    DiemEPDS INT NOT NULL CHECK (DiemEPDS BETWEEN 0 AND 30),
    CoDauHieuKhan dbo.bit01 NOT NULL DEFAULT 0,
    CauTraLoi TEXT NOT NULL CHECK (dbo.is_json(CauTraLoi)),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'NEW' CHECK (TrangThai IN ('NEW','ALERT','CONTACTED')),
    ThoiDiemLam TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    MaBacSiLienHe VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemLienHe TIMESTAMP(0) NULL,
    GhiNhanLienHe VARCHAR(1000) NULL,
    CHECK (TrangThai <> 'CONTACTED' OR (MaBacSiLienHe IS NOT NULL AND ThoiDiemLienHe IS NOT NULL))
);
CREATE INDEX IX_SangLoc_HoSo ON dbo.KetQuaSangLoc(MaHoSoThaiKy, ThoiDiemLam);
CREATE TABLE dbo.MauPhanHoi (
    MaMau VARCHAR(50) NOT NULL PRIMARY KEY,
    Ten VARCHAR(200) NOT NULL,
    Nhom VARCHAR(100) NOT NULL,
    NoiDung VARCHAR(2000) NOT NULL,
    DangHoatDong dbo.bit01 NOT NULL DEFAULT 1,
    MaNguoiCapNhat VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemCapNhat TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp()))
);
CREATE TABLE dbo.DeNghiPhanCong (
    MaDeNghi VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    MaYeuCau VARCHAR(50) NULL REFERENCES dbo.YeuCauSauKham(MaYeuCau),
    GhiChuLeTan VARCHAR(1000) NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','ASSIGNED','REJECTED')),
    MaNguoiGui VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemGui TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    MaNguoiXuLy VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemXuLy TIMESTAMP(0) NULL,
    LyDoTuChoi VARCHAR(500) NULL,
    MaPhanCong VARCHAR(50) NULL REFERENCES dbo.PhanCongBacSi(MaPhanCong),
    CHECK (TrangThai <> 'REJECTED' OR LyDoTuChoi IS NOT NULL),
    CHECK (TrangThai = 'PENDING' OR (MaNguoiXuLy IS NOT NULL AND ThoiDiemXuLy IS NOT NULL))
);
CREATE TABLE dbo.LienHeLichKham (
    MaLienHe VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLichKham VARCHAR(50) NOT NULL REFERENCES dbo.LichKham(MaLichKham),
    LyDo VARCHAR(300) NOT NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','DONE')),
    KenhLienHe VARCHAR(20) NULL CHECK (KenhLienHe IN ('PHONE','SMS','IN_PERSON','OTHER')),
    KetQuaLienHe VARCHAR(500) NULL,
    MaNguoiLienHe VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemLienHe TIMESTAMP(0) NULL,
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    CHECK (TrangThai <> 'DONE' OR (KenhLienHe IS NOT NULL AND ThoiDiemLienHe IS NOT NULL AND MaNguoiLienHe IS NOT NULL))
);
CREATE TABLE dbo.MocHen (
    MaMoc VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    Loai VARCHAR(20) NOT NULL CHECK (Loai IN ('ULTRASOUND','LAB','VACCINE')),
    TieuDe VARCHAR(150) NOT NULL,
    NgayHen DATE NOT NULL,
    GhiChu VARCHAR(500) NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','DONE','CANCELLED')),
    VaiTroTao VARCHAR(20) NOT NULL CHECK (VaiTroTao IN ('PATIENT','DOCTOR')),
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    DaBatNhac dbo.bit01 NOT NULL DEFAULT 1,
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    ThoiDiemHoanTat TIMESTAMP(0) NULL,
    CHECK (TrangThai <> 'DONE' OR ThoiDiemHoanTat IS NOT NULL)
);
CREATE INDEX IX_MocHen_HoSo ON dbo.MocHen(MaHoSoThaiKy, TrangThai, NgayHen);

-- =============================================================
-- 7. TỆP, THÔNG BÁO, NHẬT KÝ
-- =============================================================
CREATE TABLE dbo.TepDinhKem (
    MaTep VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBenhAn VARCHAR(50) NULL REFERENCES dbo.BenhAn(MaBenhAn),
    MaYeuCau VARCHAR(50) NULL REFERENCES dbo.YeuCauSauKham(MaYeuCau),
    MaTinNhan VARCHAR(50) NULL REFERENCES dbo.TinNhanSauKham(MaTinNhan),
    MaHoanPhi VARCHAR(50) NULL REFERENCES dbo.YeuCauHoanPhi(MaHoanPhi),
    TenTep VARCHAR(255) NOT NULL,
    KhoaLuuTru VARCHAR(450) NOT NULL UNIQUE,
    KieuNoiDungTep VARCHAR(100) NOT NULL,
    DungLuongByte BIGINT NOT NULL CHECK (DungLuongByte > 0),
    ChoPhepBenhNhanXem dbo.bit01 NOT NULL DEFAULT 0,
    MaNguoiCongBo VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemCongBo TIMESTAMP(0) NULL,
    MaNguoiTaiLen VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTaiLen TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    NoiDung BYTEA NULL CHECK (NoiDung IS NULL OR octet_length(NoiDung) <= 2097152),
    CHECK ((CASE WHEN MaBenhAn IS NULL THEN 0 ELSE 1 END) +
           (CASE WHEN MaYeuCau IS NULL THEN 0 ELSE 1 END) +
           (CASE WHEN MaTinNhan IS NULL THEN 0 ELSE 1 END) +
           (CASE WHEN MaHoanPhi IS NULL THEN 0 ELSE 1 END) = 1),
    CHECK (ChoPhepBenhNhanXem = 0 OR (MaNguoiCongBo IS NOT NULL AND ThoiDiemCongBo IS NOT NULL))
);
CREATE TABLE dbo.ThongBao (
    MaThongBao VARCHAR(50) NOT NULL PRIMARY KEY,
    MaNguoiDung VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    LoaiThongBao VARCHAR(30) NOT NULL CHECK (LoaiThongBao IN ('APPOINTMENT','MEDICATION','CARE_TASK','FOLLOW_UP','PAYMENT','SYSTEM')),
    TieuDe VARCHAR(200) NOT NULL,
    NoiDung VARCHAR(1000) NOT NULL,
    MaLichKham VARCHAR(50) NULL REFERENCES dbo.LichKham(MaLichKham),
    MaCongViec VARCHAR(50) NULL REFERENCES dbo.CongViecTheoDoi(MaCongViec),
    MaYeuCau VARCHAR(50) NULL REFERENCES dbo.YeuCauSauKham(MaYeuCau),
    ThoiDiemDuKienGui TIMESTAMP(0) NOT NULL,
    ThoiDiemDaGui TIMESTAMP(0) NULL,
    ThoiDiemDaDoc TIMESTAMP(0) NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','SENT','FAILED','CANCELLED')),
    KhoaChongTrung VARCHAR(150) NOT NULL UNIQUE,
    SoLanThuLai INT NOT NULL DEFAULT 0 CHECK (SoLanThuLai >= 0)
);
CREATE INDEX IX_ThongBao_Gui ON dbo.ThongBao(TrangThai, ThoiDiemDuKienGui);
CREATE INDEX IX_ThongBao_NguoiDung ON dbo.ThongBao(MaNguoiDung, ThoiDiemDuKienGui);
CREATE TABLE dbo.NhatKyHeThong (
    MaNhatKy VARCHAR(50) NOT NULL PRIMARY KEY,
    MaNguoiThucHien VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    TenDoiTuong VARCHAR(100) NOT NULL,
    MaDoiTuong VARCHAR(100) NOT NULL,
    HanhDong VARCHAR(50) NOT NULL,
    LyDo VARCHAR(1000) NULL,
    DuLieuCu TEXT NULL,
    DuLieuMoi TEXT NULL,
    ThoiDiemTao TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp())),
    CHECK (DuLieuCu IS NULL OR dbo.is_json(DuLieuCu)),
    CHECK (DuLieuMoi IS NULL OR dbo.is_json(DuLieuMoi))
);
CREATE INDEX IX_NhatKy_DoiTuong ON dbo.NhatKyHeThong(TenDoiTuong, MaDoiTuong, ThoiDiemTao);
CREATE TABLE dbo.LichSuHoSoThaiKy (
    MaLichSu VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    DuLieuCu TEXT NOT NULL CHECK (dbo.is_json(DuLieuCu)),
    DuLieuMoi TEXT NOT NULL CHECK (dbo.is_json(DuLieuMoi)),
    LyDo VARCHAR(1000) NOT NULL,
    MaNguoiThayDoi VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemThayDoi TIMESTAMP(0) NOT NULL DEFAULT date_trunc('second', timezone('utc', clock_timestamp()))
);

-- =============================================================
-- 8. VIEW BÁO CÁO
-- =============================================================
CREATE VIEW dbo.vw_SoDuHoaDon AS
WITH TienDaThu AS (
    SELECT MaHoaDon, SUM(SoTien) AS TongTienDaThu
    FROM dbo.ThanhToan WHERE TrangThai = 'SUCCEEDED' GROUP BY MaHoaDon
), TienDaHoan AS (
    SELECT p.MaHoaDon, SUM(r.SoTien) AS TongTienDaHoan
    FROM dbo.YeuCauHoanPhi r JOIN dbo.ThanhToan p ON p.MaThanhToan = r.MaThanhToan
    WHERE r.TrangThai = 'SUCCEEDED' GROUP BY p.MaHoaDon
)
SELECT i.MaHoaDon, i.MaLichKham, i.SoTienPhaiThu, i.TrangThai,
       COALESCE(c.TongTienDaThu,0) AS TongTienDaThu,
       COALESCE(r.TongTienDaHoan,0) AS TongTienDaHoan,
       COALESCE(c.TongTienDaThu,0)-COALESCE(r.TongTienDaHoan,0) AS ThuThuan,
       i.SoTienPhaiThu-(COALESCE(c.TongTienDaThu,0)-COALESCE(r.TongTienDaHoan,0)) AS SoTienConThieu
FROM dbo.HoaDon i
LEFT JOIN TienDaThu c ON c.MaHoaDon=i.MaHoaDon
LEFT JOIN TienDaHoan r ON r.MaHoaDon=i.MaHoaDon;

CREATE VIEW dbo.vw_BienDongThuChi AS
SELECT MaThanhToan AS MaBienDong, 'PAYMENT'::varchar AS LoaiBienDong,
       MaHoaDon, ThoiDiemThanhToan AS ThoiDiemPhatSinh, SoTien AS SoTienCoDau
FROM dbo.ThanhToan WHERE TrangThai = 'SUCCEEDED'
UNION ALL
SELECT r.MaHoanPhi, 'REFUND'::varchar, p.MaHoaDon, r.ThoiDiemHoanTat, -r.SoTien
FROM dbo.YeuCauHoanPhi r JOIN dbo.ThanhToan p ON p.MaThanhToan = r.MaThanhToan
WHERE r.TrangThai = 'SUCCEEDED';

-- =============================================================
-- 9. ROLE CHO ỨNG DỤNG (không dùng tài khoản postgres)
-- Mật khẩu KHÔNG nằm trong tệp này: sau khi chạy xong, tự đặt bằng lệnh
--     ALTER ROLE antam_app WITH PASSWORD '<mật-khẩu-mạnh-của-nhóm>';
-- Dữ liệu nghiệp vụ không xóa cứng: app chỉ được SELECT/INSERT/UPDATE,
-- TRỪ hai bảng chi tiết của đơn thuốc nháp (bác sĩ bỏ dòng thuốc khỏi đơn nháp).
-- =============================================================
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'antam_app') THEN
        CREATE ROLE antam_app LOGIN;
    END IF;
END $$;
GRANT USAGE ON SCHEMA dbo TO antam_app;
GRANT SELECT, INSERT, UPDATE ON ALL TABLES IN SCHEMA dbo TO antam_app;
GRANT DELETE ON dbo.ChiTietDonThuoc, dbo.NhacUongThuoc TO antam_app;
GRANT EXECUTE ON FUNCTION dbo.is_json(text) TO antam_app;
ALTER ROLE antam_app SET search_path TO dbo, public;
-- Bảng nằm ngoài schema "public" nên không bị lộ qua API REST (PostgREST) của Supabase.
