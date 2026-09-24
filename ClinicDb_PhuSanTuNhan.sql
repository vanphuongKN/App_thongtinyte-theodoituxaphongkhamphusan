USE master;
GO
IF DB_ID(N'ClinicDb_PhuSanTuNhan') IS NULL
    EXEC(N'CREATE DATABASE ClinicDb_PhuSanTuNhan');
GO
USE ClinicDb_PhuSanTuNhan;
GO
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;
SET XACT_ABORT ON;
SET NOCOUNT ON;

BEGIN TRY
    IF EXISTS (SELECT 1 FROM sys.tables WHERE is_ms_shipped = 0)
        THROW 50001, N'Database đã có bảng. Hãy dùng database trống; script không ghi đè dữ liệu.', 1;
    BEGIN TRANSACTION;

-- =============================================================
-- 1. TÀI KHOẢN, DANH MỤC NHÂN SỰ, KHÔI PHỤC TÀI KHOẢN
-- Mỗi tài khoản có một vai trò theo phạm vi đề tài.
-- =============================================================
CREATE TABLE dbo.NguoiDung (
    MaNguoiDung VARCHAR(50) NOT NULL PRIMARY KEY,
    MaTraCuu VARCHAR(50) NOT NULL UNIQUE,
    HoTen NVARCHAR(100) NOT NULL,
    NgaySinh DATE NULL,
    SoDienThoai VARCHAR(20) NOT NULL UNIQUE,
    ThuDienTu NVARCHAR(254) NULL,
    DiaChi NVARCHAR(300) NULL,
    MatKhauBam VARCHAR(512) NOT NULL,
    VaiTro VARCHAR(20) NOT NULL CHECK (VaiTro IN ('PATIENT','DOCTOR','RECEPTION','ADMIN')),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (TrangThai IN ('ACTIVE','LOCKED','INACTIVE')),
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    ThoiDiemCapNhat DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    PhienBanDuLieu ROWVERSION,
    CONSTRAINT UQ_NguoiDung_Ma_VaiTro UNIQUE (MaNguoiDung, VaiTro)
);
-- Khóa ngoại ghép với VaiTro ngăn gắn tài khoản lễ tân vào hồ sơ bệnh nhân/bác sĩ.
CREATE TABLE dbo.BenhNhan (
    MaBenhNhan VARCHAR(50) NOT NULL PRIMARY KEY,
    VaiTroNguoiDung VARCHAR(20) NOT NULL DEFAULT 'PATIENT' CHECK (VaiTroNguoiDung = 'PATIENT'),
    TenNguoiLienHeKhanCap NVARCHAR(100) NULL,
    SoDienThoaiKhanCap VARCHAR(20) NULL,
    FOREIGN KEY (MaBenhNhan, VaiTroNguoiDung) REFERENCES dbo.NguoiDung(MaNguoiDung, VaiTro)
);
CREATE TABLE dbo.ChuyenKhoa (
    MaChuyenKhoa VARCHAR(50) NOT NULL PRIMARY KEY,
    Ten NVARCHAR(100) NOT NULL UNIQUE,
    DangHoatDong BIT NOT NULL DEFAULT 1
);
CREATE TABLE dbo.BacSi (
    MaBacSi VARCHAR(50) NOT NULL PRIMARY KEY,
    VaiTroNguoiDung VARCHAR(20) NOT NULL DEFAULT 'DOCTOR' CHECK (VaiTroNguoiDung = 'DOCTOR'),
    MaChuyenKhoa VARCHAR(50) NULL REFERENCES dbo.ChuyenKhoa(MaChuyenKhoa),
    ChucDanh NVARCHAR(100) NULL,
    MoTa NVARCHAR(MAX) NULL,
    DangHoatDong BIT NOT NULL DEFAULT 1,
    FOREIGN KEY (MaBacSi, VaiTroNguoiDung) REFERENCES dbo.NguoiDung(MaNguoiDung, VaiTro)
);
CREATE TABLE dbo.MaKhoiPhucMatKhau (
    MaKhoiPhuc VARCHAR(50) NOT NULL PRIMARY KEY,
    MaNguoiDung VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    MaBamKhoiPhuc VARBINARY(32) NOT NULL UNIQUE, -- Chỉ lưu hash token ngẫu nhiên.
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    ThoiDiemHetHan DATETIME2(0) NOT NULL,
    ThoiDiemDaDung DATETIME2(0) NULL,
    CHECK (ThoiDiemHetHan > ThoiDiemTao),
    CHECK (ThoiDiemDaDung IS NULL OR ThoiDiemDaDung >= ThoiDiemTao)
);

-- =============================================================
-- 2. DỊCH VỤ, THUỐC, CẤU HÌNH VÀ KHUNG GIỜ
-- =============================================================
CREATE TABLE dbo.DichVu (
    MaDichVu VARCHAR(50) NOT NULL PRIMARY KEY,
    Ten NVARCHAR(200) NOT NULL,
    MoTa NVARCHAR(1000) NULL,
    DonGia DECIMAL(18,2) NOT NULL CHECK (DonGia >= 0),
    ThoiLuongPhut INT NOT NULL DEFAULT 30 CHECK (ThoiLuongPhut > 0),
    DangHoatDong BIT NOT NULL DEFAULT 1,
    ThoiDiemCapNhat DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME()
);
CREATE TABLE dbo.Thuoc (
    MaThuoc VARCHAR(50) NOT NULL PRIMARY KEY,
    Ten NVARCHAR(200) NOT NULL,
    HoatChat NVARCHAR(200) NULL,
    HamLuong NVARCHAR(100) NOT NULL, -- Hàm lượng; snapshot khi lập đơn.
    DangBaoChe NVARCHAR(100) NOT NULL,
    DonViTinh NVARCHAR(50) NOT NULL,
    DangHoatDong BIT NOT NULL DEFAULT 1
);
CREATE TABLE dbo.CauHinhPhongKham (
    KhoaCauHinh VARCHAR(100) NOT NULL PRIMARY KEY,
    GiaTriCauHinh NVARCHAR(1000) NOT NULL,
    MoTa NVARCHAR(500) NOT NULL,
    MaNguoiCapNhat VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemCapNhat DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME()
);
-- Giá trị cấu hình phải được thống nhất khi khảo sát; không tự đặt chính sách phòng khám.
INSERT dbo.CauHinhPhongKham (KhoaCauHinh, GiaTriCauHinh, MoTa) VALUES
('TIME_ZONE', N'SE Asia Standard Time', N'Múi giờ hiển thị và cấp số thứ tự: Việt Nam'),
('PAYMENT_ENVIRONMENT', N'SANDBOX', N'Chỉ dùng thanh toán thử nghiệm trong đồ án');
CREATE TABLE dbo.DichVuBacSi (
    MaBacSi VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    MaDichVu VARCHAR(50) NOT NULL REFERENCES dbo.DichVu(MaDichVu),
    DangHoatDong BIT NOT NULL DEFAULT 1,
    PRIMARY KEY (MaBacSi, MaDichVu)
);
-- Mỗi dòng là một khung giờ cụ thể. Không bắt buộc thêm lịch lặp hàng tuần.
CREATE TABLE dbo.KhungGioKham (
    MaKhungGio VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBacSi VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemBatDau DATETIME2(0) NOT NULL,
    ThoiDiemKetThuc DATETIME2(0) NOT NULL,
    BiKhoa BIT NOT NULL DEFAULT 0,
    LyDoKhoa NVARCHAR(300) NULL,
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    PhienBanDuLieu ROWVERSION,
    CHECK (ThoiDiemKetThuc > ThoiDiemBatDau),
    CONSTRAINT UQ_KhungGio_BacSi_BatDau UNIQUE (MaBacSi, ThoiDiemBatDau),
    CONSTRAINT UQ_KhungGio_Ma_BacSi UNIQUE (MaKhungGio, MaBacSi)
);

-- =============================================================
-- 3. HỒ SƠ THAI KỲ, PHÂN CÔNG VÀ LỊCH HẸN
-- =============================================================
CREATE TABLE dbo.HoSoThaiKy (
    MaHoSoThaiKy VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBenhNhan VARCHAR(50) NOT NULL REFERENCES dbo.BenhNhan(MaBenhNhan),
    NgayDauKyKinhCuoi DATE NULL,
    NgayDuSinh DATE NULL,
    CanCuTinhTuoiThai NVARCHAR(200) NULL,
    MaBacSiXacNhan VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemXacNhan DATETIME2(0) NULL,
    GhiChuTienSu NVARCHAR(MAX) NULL,
    GhiChuDiUng NVARCHAR(MAX) NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' CHECK (TrangThai IN ('ACTIVE','COMPLETED','CLOSED')),
    ThoiDiemDong DATETIME2(0) NULL,
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    PhienBanDuLieu ROWVERSION,
    CHECK ((MaBacSiXacNhan IS NULL AND ThoiDiemXacNhan IS NULL) OR
           (MaBacSiXacNhan IS NOT NULL AND ThoiDiemXacNhan IS NOT NULL)),
    CHECK (NgayDauKyKinhCuoi IS NULL OR NgayDuSinh IS NULL OR NgayDuSinh > NgayDauKyKinhCuoi)
);
CREATE TABLE dbo.PhanCongBacSi (
    MaPhanCong VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    MaBacSi VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemBatDau DATETIME2(0) NOT NULL,
    ThoiDiemKetThuc DATETIME2(0) NULL,
    MaNguoiPhanCong VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    LyDo NVARCHAR(500) NOT NULL,
    CHECK (ThoiDiemKetThuc IS NULL OR ThoiDiemKetThuc > ThoiDiemBatDau)
);
CREATE TABLE dbo.LichKham (
    MaLichKham VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    MaKhungGio VARCHAR(50) NOT NULL,
    MaBacSi VARCHAR(50) NOT NULL,
    MaDichVu VARCHAR(50) NOT NULL,
    LyDo NVARCHAR(500) NULL,
    DonGiaLucDat DECIMAL(18,2) NOT NULL CHECK (DonGiaLucDat >= 0),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'BOOKED'
        CHECK (TrangThai IN ('BOOKED','CHECKED_IN','IN_PROGRESS','COMPLETED','CANCELLED','NO_SHOW')),
    ChiemCho BIT NOT NULL DEFAULT 1,
    MaBamQR VARBINARY(32) NULL, -- Token QR ngẫu nhiên; không nhúng thông tin bệnh án.
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    MaNguoiHuy VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemHuy DATETIME2(0) NULL,
    LyDoHuy NVARCHAR(500) NULL,
    ThoiDiemBatDauKham DATETIME2(0) NULL,
    ThoiDiemHoanTat DATETIME2(0) NULL,
    PhienBanDuLieu ROWVERSION,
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
CREATE UNIQUE INDEX UX_LichKham_KhungGioChiemCho ON dbo.LichKham(MaKhungGio) WHERE ChiemCho = 1;
CREATE UNIQUE INDEX UX_LichKham_MaBamQR ON dbo.LichKham(MaBamQR) WHERE MaBamQR IS NOT NULL;
CREATE INDEX IX_LichKham_HoSo ON dbo.LichKham(MaHoSoThaiKy, TrangThai);
CREATE INDEX IX_HoSo_BenhNhan ON dbo.HoSoThaiKy(MaBenhNhan);
CREATE INDEX IX_PhanCong_QuyenTruyCap ON dbo.PhanCongBacSi(MaHoSoThaiKy, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc);
CREATE TABLE dbo.LichSuLichKham (
    MaLichSu VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLichKham VARCHAR(50) NOT NULL REFERENCES dbo.LichKham(MaLichKham),
    HanhDong VARCHAR(30) NOT NULL CHECK (HanhDong IN ('CREATE','RESCHEDULE','STATUS_CHANGE','CANCEL')),
    MaKhungGioCu VARCHAR(50) NULL REFERENCES dbo.KhungGioKham(MaKhungGio),
    MaKhungGioMoi VARCHAR(50) NULL REFERENCES dbo.KhungGioKham(MaKhungGio),
    TrangThaiCu VARCHAR(20) NULL,
    TrangThaiMoi VARCHAR(20) NOT NULL,
    LyDo NVARCHAR(500) NULL,
    MaNguoiThayDoi VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemThayDoi DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME()
);
-- Số thứ tự theo bác sĩ + ngày địa phương. Check-in chỉ có một dòng/lịch hẹn.
CREATE TABLE dbo.HangDoiKham (
    MaLuotCho VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLichKham VARCHAR(50) NOT NULL UNIQUE,
    MaBacSi VARCHAR(50) NOT NULL,
    NgayXepHang DATE NOT NULL,
    SoThuTu INT NOT NULL CHECK (SoThuTu > 0),
    MucUuTien INT NOT NULL DEFAULT 0 CHECK (MucUuTien >= 0),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'WAITING'
        CHECK (TrangThai IN ('WAITING','CALLED','IN_PROGRESS','DONE','SKIPPED','CANCELLED')),
    ThoiDiemTiepNhan DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    MaNguoiTiepNhan VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemGoiLuot DATETIME2(0) NULL,
    PhienBanDuLieu ROWVERSION,
    FOREIGN KEY (MaLichKham, MaBacSi) REFERENCES dbo.LichKham(MaLichKham, MaBacSi),
    UNIQUE (MaBacSi, NgayXepHang, SoThuTu)
);
CREATE TABLE dbo.LichSuHangDoi (
    MaLichSu VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLuotCho VARCHAR(50) NOT NULL REFERENCES dbo.HangDoiKham(MaLuotCho),
    MucUuTienCu INT NOT NULL,
    MucUuTienMoi INT NOT NULL,
    TrangThaiCu VARCHAR(20) NOT NULL,
    TrangThaiMoi VARCHAR(20) NOT NULL,
    LyDo NVARCHAR(500) NOT NULL,
    MaNguoiThayDoi VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemThayDoi DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME()
);

-- =============================================================
-- 4. PHÍ KHÁM, THANH TOÁN, HOÀN PHÍ
-- Một ca khám có một khoản phí, nhưng có thể nhiều lần thử thanh toán.
-- Không UNIQUE MaLichKham ở ThanhToan: phải giữ các lần thất bại/thu trùng để đối soát.
-- =============================================================
CREATE TABLE dbo.HoaDon (
    MaHoaDon VARCHAR(50) NOT NULL PRIMARY KEY,
    SoHoaDon VARCHAR(50) NOT NULL UNIQUE,
    MaLichKham VARCHAR(50) NOT NULL UNIQUE REFERENCES dbo.LichKham(MaLichKham),
    SoTienPhaiThu DECIMAL(18,2) NOT NULL CHECK (SoTienPhaiThu >= 0),
    DonViTienTe CHAR(3) NOT NULL DEFAULT 'VND' CHECK (DonViTienTe = 'VND'),
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'ISSUED' CHECK (TrangThai IN ('ISSUED','VOID')),
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    LyDoVoHieu NVARCHAR(500) NULL,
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
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    ThoiDiemThanhToan DATETIME2(0) NULL,
    LyDoThatBai NVARCHAR(500) NULL,
    PhienBanDuLieu ROWVERSION,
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
    LyDo NVARCHAR(1000) NOT NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'REQUESTED'
        CHECK (TrangThai IN ('REQUESTED','APPROVED','PROCESSING','SUCCEEDED','REJECTED','FAILED','CANCELLED')),
    MaNguoiYeuCau VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemYeuCau DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    MaNguoiXetDuyet VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemXetDuyet DATETIME2(0) NULL,
    GhiChuXetDuyet NVARCHAR(1000) NULL,
    MaNguoiXuLy VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemHoanTat DATETIME2(0) NULL,
    MaThamChieuHoanPhi VARCHAR(100) NULL,
    GhiChuKetQua NVARCHAR(1000) NULL,
    PhienBanDuLieu ROWVERSION,
    CHECK (TrangThai NOT IN ('APPROVED','PROCESSING','SUCCEEDED','REJECTED','FAILED') OR
           (MaNguoiXetDuyet IS NOT NULL AND ThoiDiemXetDuyet IS NOT NULL)),
    CHECK (TrangThai <> 'SUCCEEDED' OR
           (MaNguoiXuLy IS NOT NULL AND ThoiDiemHoanTat IS NOT NULL AND GhiChuKetQua IS NOT NULL))
);
CREATE UNIQUE INDEX UX_HoanPhi_ThamChieu ON dbo.YeuCauHoanPhi(MaThamChieuHoanPhi)
    WHERE MaThamChieuHoanPhi IS NOT NULL;
CREATE INDEX IX_HoanPhi_ThanhToan ON dbo.YeuCauHoanPhi(MaThanhToan, TrangThai);

-- =============================================================
-- 5. BỆNH ÁN, CHỈ SỐ VÀ ĐƠN THUỐC CÓ PHIÊN BẢN
-- MaHoSoThaiKy/MaBacSi ở bệnh án được ràng buộc cùng lịch hẹn bằng FK ghép.
-- Bản đã ký/phát hành phải giữ nguyên, sửa bằng bản mới + lý do.
-- =============================================================
CREATE TABLE dbo.BenhAn (
    MaBenhAn VARCHAR(50) NOT NULL PRIMARY KEY,
    MaLichKham VARCHAR(50) NOT NULL,
    MaHoSoThaiKy VARCHAR(50) NOT NULL,
    MaBacSi VARCHAR(50) NOT NULL,
    SoPhienBan INT NOT NULL CHECK (SoPhienBan > 0),
    MaBenhAnTruoc VARCHAR(50) NULL,
    LyDoDieuChinh NVARCHAR(1000) NULL,
    TrieuChung NVARCHAR(MAX) NULL,
    KetQuaKham NVARCHAR(MAX) NULL,
    KetLuan NVARCHAR(MAX) NULL,
    LoiKhuyen NVARCHAR(MAX) NULL,
    NgayHenTaiKham DATE NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (TrangThai IN ('DRAFT','SIGNED','VOID')),
    ThoiDiemKy DATETIME2(0) NULL,
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    PhienBanDuLieu ROWVERSION,
    FOREIGN KEY (MaLichKham, MaHoSoThaiKy, MaBacSi)
        REFERENCES dbo.LichKham(MaLichKham, MaHoSoThaiKy, MaBacSi),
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
    ThoiDiemDo DATETIME2(0) NOT NULL,
    NguonKetQua NVARCHAR(500) NOT NULL,
    MaBacSiKiemChung VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemKiemChung DATETIME2(0) NULL,
    DaVoHieu BIT NOT NULL DEFAULT 0,
    LyDoVoHieu NVARCHAR(500) NULL,
    FOREIGN KEY (MaBenhAn, MaHoSoThaiKy) REFERENCES dbo.BenhAn(MaBenhAn, MaHoSoThaiKy),
    UNIQUE (MaChiSo, MaHoSoThaiKy),
    CHECK ((MaBacSiKiemChung IS NULL AND ThoiDiemKiemChung IS NULL) OR
           (MaBacSiKiemChung IS NOT NULL AND ThoiDiemKiemChung IS NOT NULL)),
    CHECK (DaVoHieu = 0 OR LyDoVoHieu IS NOT NULL),
    CHECK (CanNangThaiUocTinhGram IS NOT NULL OR NhipTimThai IS NOT NULL)
);
CREATE INDEX IX_ChiSo_HoSo ON dbo.ChiSoThaiKy(MaHoSoThaiKy, ThoiDiemDo);
CREATE TABLE dbo.DonThuoc (
    MaDonThuoc VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBenhAn VARCHAR(50) NOT NULL,
    MaBacSi VARCHAR(50) NOT NULL,
    SoPhienBan INT NOT NULL CHECK (SoPhienBan > 0),
    MaDonThuocTruoc VARCHAR(50) NULL REFERENCES dbo.DonThuoc(MaDonThuoc),
    LyDoDieuChinh NVARCHAR(1000) NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'DRAFT' CHECK (TrangThai IN ('DRAFT','ISSUED','VOID')),
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    ThoiDiemPhatHanh DATETIME2(0) NULL,
    PhienBanDuLieu ROWVERSION,
    FOREIGN KEY (MaBenhAn, MaBacSi) REFERENCES dbo.BenhAn(MaBenhAn, MaBacSi),
    UNIQUE (MaBenhAn, SoPhienBan),
    CHECK (TrangThai <> 'ISSUED' OR ThoiDiemPhatHanh IS NOT NULL),
    CHECK (MaDonThuocTruoc IS NULL OR (MaDonThuocTruoc <> MaDonThuoc AND LyDoDieuChinh IS NOT NULL))
);
CREATE TABLE dbo.ChiTietDonThuoc (
    MaChiTietDonThuoc VARCHAR(50) NOT NULL PRIMARY KEY,
    MaDonThuoc VARCHAR(50) NOT NULL REFERENCES dbo.DonThuoc(MaDonThuoc),
    MaThuoc VARCHAR(50) NOT NULL REFERENCES dbo.Thuoc(MaThuoc),
    TenThuocLucKe NVARCHAR(200) NOT NULL,
    HamLuongLucKe NVARCHAR(100) NOT NULL,
    DangBaoCheLucKe NVARCHAR(100) NOT NULL,
    DonViTinhLucKe NVARCHAR(50) NOT NULL,
    LieuDung NVARCHAR(200) NOT NULL,
    DuongDung NVARCHAR(100) NULL,
    HuongDanSuDung NVARCHAR(1000) NOT NULL,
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
    GioNhac TIME(0) NOT NULL, -- Giờ địa phương; một thuốc có nhiều dòng giờ nhắc.
    MuiGio VARCHAR(100) NOT NULL DEFAULT 'SE Asia Standard Time',
    DaBat BIT NOT NULL DEFAULT 1,
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    UNIQUE (MaChiTietDonThuoc, GioNhac)
);

-- =============================================================
-- 6. VIỆC THEO DÕI, YÊU CẦU VÀ PHẢN HỒI SAU KHÁM
-- CongViecTheoDoi là các việc của kế hoạch theo dõi; không cần thêm bảng kế hoạch rỗng.
-- =============================================================
CREATE TABLE dbo.CongViecTheoDoi (
    MaCongViec VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    MaBenhAn VARCHAR(50) NULL,
    MaBacSiPhuTrach VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    TieuDe NVARCHAR(200) NOT NULL,
    HuongDanThucHien NVARCHAR(MAX) NOT NULL,
    HanXuLy DATETIME2(0) NOT NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (TrangThai IN ('PENDING','PATIENT_REPORTED','COMPLETED','CANCELLED')),
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    ThoiDiemBenhNhanBaoHoanTat DATETIME2(0) NULL,
    MaNguoiXacNhanHoanTat VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
    ThoiDiemHoanTat DATETIME2(0) NULL,
    GhiChuHoanTat NVARCHAR(1000) NULL,
    PhienBanDuLieu ROWVERSION,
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
    NhomYeuCau NVARCHAR(100) NOT NULL,
    TieuDeYeuCau NVARCHAR(200) NOT NULL,
    MoTa NVARCHAR(MAX) NOT NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'NEW'
        CHECK (TrangThai IN ('NEW','IN_PROGRESS','NEEDS_INFO','RESOLVED','CANCELLED')),
    HanXuLy DATETIME2(0) NULL,
    MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    ThoiDiemGiaiQuyet DATETIME2(0) NULL,
    PhienBanDuLieu ROWVERSION,
    FOREIGN KEY (MaCongViecLienQuan, MaHoSoThaiKy) REFERENCES dbo.CongViecTheoDoi(MaCongViec, MaHoSoThaiKy),
    FOREIGN KEY (MaChiSoLienQuan, MaHoSoThaiKy) REFERENCES dbo.ChiSoThaiKy(MaChiSo, MaHoSoThaiKy),
    CHECK (TrangThai <> 'RESOLVED' OR (MaBacSiPhuTrach IS NOT NULL AND ThoiDiemGiaiQuyet IS NOT NULL))
);
CREATE INDEX IX_YeuCauSauKham_XuLy ON dbo.YeuCauSauKham(MaBacSiPhuTrach, TrangThai, HanXuLy);
CREATE TABLE dbo.TinNhanSauKham (
    MaTinNhan VARCHAR(50) NOT NULL PRIMARY KEY,
    MaYeuCau VARCHAR(50) NOT NULL REFERENCES dbo.YeuCauSauKham(MaYeuCau),
    MaNguoiGui VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    NoiDung NVARCHAR(MAX) NOT NULL,
    LoaiTinNhan VARCHAR(20) NOT NULL
        CHECK (LoaiTinNhan IN ('QUESTION','REPLY','REQUEST_INFO','SUPPLEMENT')),
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME()
);
CREATE INDEX IX_TinNhan_YeuCau ON dbo.TinNhanSauKham(MaYeuCau, ThoiDiemTao);

-- =============================================================
-- 7. TỆP ĐÍNH KÈM, THÔNG BÁO VÀ NHẬT KÝ
-- Tệp vật lý ở kho riêng tư. API cấp quyền tải, không dùng URL công khai.
-- Mỗi tệp thuộc đúng một đối tượng; FK thực sự thay vì MaDoiTuong không ràng buộc.
-- =============================================================
CREATE TABLE dbo.TepDinhKem (
    MaTep VARCHAR(50) NOT NULL PRIMARY KEY,
    MaBenhAn VARCHAR(50) NULL REFERENCES dbo.BenhAn(MaBenhAn),
    MaYeuCau VARCHAR(50) NULL REFERENCES dbo.YeuCauSauKham(MaYeuCau),
    MaTinNhan VARCHAR(50) NULL REFERENCES dbo.TinNhanSauKham(MaTinNhan),
    MaHoanPhi VARCHAR(50) NULL REFERENCES dbo.YeuCauHoanPhi(MaHoanPhi),
    TenTep NVARCHAR(255) NOT NULL,
    KhoaLuuTru NVARCHAR(450) NOT NULL UNIQUE,
    KieuNoiDungTep VARCHAR(100) NOT NULL,
    DungLuongByte BIGINT NOT NULL CHECK (DungLuongByte > 0),
    ChoPhepBenhNhanXem BIT NOT NULL DEFAULT 0,
    MaNguoiCongBo VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemCongBo DATETIME2(0) NULL,
    MaNguoiTaiLen VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemTaiLen DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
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
    TieuDe NVARCHAR(200) NOT NULL,
    NoiDung NVARCHAR(1000) NOT NULL, -- Không đưa thông tin bệnh án nhạy cảm vào push/lock screen.
    MaLichKham VARCHAR(50) NULL REFERENCES dbo.LichKham(MaLichKham),
    MaCongViec VARCHAR(50) NULL REFERENCES dbo.CongViecTheoDoi(MaCongViec),
    MaYeuCau VARCHAR(50) NULL REFERENCES dbo.YeuCauSauKham(MaYeuCau),
    ThoiDiemDuKienGui DATETIME2(0) NOT NULL,
    ThoiDiemDaGui DATETIME2(0) NULL,
    ThoiDiemDaDoc DATETIME2(0) NULL,
    TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','SENT','FAILED','CANCELLED')),
    KhoaChongTrung VARCHAR(150) NOT NULL UNIQUE,
    SoLanThuLai INT NOT NULL DEFAULT 0 CHECK (SoLanThuLai >= 0)
);
CREATE INDEX IX_ThongBao_Gui ON dbo.ThongBao(TrangThai, ThoiDiemDuKienGui);
CREATE TABLE dbo.NhatKyHeThong (
    MaNhatKy VARCHAR(50) NOT NULL PRIMARY KEY,
    MaNguoiThucHien VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung), -- NULL = tác vụ hệ thống.
    TenDoiTuong VARCHAR(100) NOT NULL,
    MaDoiTuong VARCHAR(100) NOT NULL,
    HanhDong VARCHAR(50) NOT NULL,
    LyDo NVARCHAR(1000) NULL,
    DuLieuCu NVARCHAR(MAX) NULL,
    DuLieuMoi NVARCHAR(MAX) NULL,
    ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
    CHECK (DuLieuCu IS NULL OR ISJSON(DuLieuCu) = 1),
    CHECK (DuLieuMoi IS NULL OR ISJSON(DuLieuMoi) = 1)
);
CREATE INDEX IX_NhatKy_DoiTuong ON dbo.NhatKyHeThong(TenDoiTuong, MaDoiTuong, ThoiDiemTao);
-- MaDoiTuong ở NhatKyHeThong là tham chiếu đa loại có chủ ý, không phải FK nghiệp vụ.
-- Không lưu password, token, hoặc nội dung chuyên môn vào log mà ADMIN có thể đọc.
-- Lịch sử chuyên môn nhạy cảm lưu ở bảng dưới; kiểm tra quyền như hồ sơ thai kỳ.
CREATE TABLE dbo.LichSuHoSoThaiKy (
    MaLichSu VARCHAR(50) NOT NULL PRIMARY KEY,
    MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
    DuLieuCu NVARCHAR(MAX) NOT NULL CHECK (ISJSON(DuLieuCu) = 1),
    DuLieuMoi NVARCHAR(MAX) NOT NULL CHECK (ISJSON(DuLieuMoi) = 1),
    LyDo NVARCHAR(1000) NOT NULL,
    MaNguoiThayDoi VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
    ThoiDiemThayDoi DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME()
);

-- =============================================================
-- 8. VIEW BÁO CÁO: GOM RIÊNG THU/HOÀN ĐỂ KHÔNG NHÂN ĐÔI SỐ TIỀN
-- =============================================================
EXEC(N'CREATE VIEW dbo.vw_SoDuHoaDon AS
WITH TienDaThu AS (
    SELECT MaHoaDon, SUM(SoTien) AS TongTienDaThu
    FROM dbo.ThanhToan WHERE TrangThai = ''SUCCEEDED'' GROUP BY MaHoaDon
), TienDaHoan AS (
    SELECT p.MaHoaDon, SUM(r.SoTien) AS TongTienDaHoan
    FROM dbo.YeuCauHoanPhi r JOIN dbo.ThanhToan p ON p.MaThanhToan = r.MaThanhToan
    WHERE r.TrangThai = ''SUCCEEDED'' GROUP BY p.MaHoaDon
)
SELECT i.MaHoaDon, i.MaLichKham, i.SoTienPhaiThu, i.TrangThai,
       COALESCE(c.TongTienDaThu,0) AS TongTienDaThu,
       COALESCE(r.TongTienDaHoan,0) AS TongTienDaHoan,
       COALESCE(c.TongTienDaThu,0)-COALESCE(r.TongTienDaHoan,0) AS ThuThuan,
       i.SoTienPhaiThu-(COALESCE(c.TongTienDaThu,0)-COALESCE(r.TongTienDaHoan,0)) AS SoTienConThieu
FROM dbo.HoaDon i
LEFT JOIN TienDaThu c ON c.MaHoaDon=i.MaHoaDon
LEFT JOIN TienDaHoan r ON r.MaHoaDon=i.MaHoaDon;');
-- SoTienConThieu âm = thu thừa, dương = còn thiếu; đây là số dư đối soát.
-- Nếu hủy nghĩa vụ thu, phải cập nhật hóa đơn theo quy trình, không xóa giao dịch.
EXEC(N'CREATE VIEW dbo.vw_BienDongThuChi AS
SELECT MaThanhToan AS MaBienDong, ''PAYMENT'' AS LoaiBienDong,
       MaHoaDon, ThoiDiemThanhToan AS ThoiDiemPhatSinh, SoTien AS SoTienCoDau
FROM dbo.ThanhToan WHERE TrangThai = ''SUCCEEDED''
UNION ALL
SELECT r.MaHoanPhi, ''REFUND'', p.MaHoaDon, r.ThoiDiemHoanTat, -r.SoTien
FROM dbo.YeuCauHoanPhi r JOIN dbo.ThanhToan p ON p.MaThanhToan = r.MaThanhToan
WHERE r.TrangThai = ''SUCCEEDED'';');
-- Báo cáo thu/hoàn theo kỳ: lọc ThoiDiemPhatSinh >= @FromUtc AND ThoiDiemPhatSinh < @ToUtc.
-- Tổng SoTienCoDau là thu thuần trong kỳ, không tự động là doanh thu kế toán.

    COMMIT TRANSACTION;
    PRINT N'Đã tạo cấu trúc CSDL thành công.';
END TRY
BEGIN CATCH
    IF @@TRANCOUNT > 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;
GO