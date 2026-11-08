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

-- =============================================================
-- PHẦN 2 – BỔ SUNG (đã gộp từ 02_bo_sung.sql)
-- Bổ sung bảng/cột còn thiếu so với kế hoạch, tạo login app, nạp dữ liệu mẫu.
-- Có thể chạy lại nhiều lần (có kiểm tra tồn tại).
-- Chạy cả file: sqlcmd -S localhost -U sa -C -I -f 65001 -i ClinicDb_PhuSanTuNhan.sql
-- Thời gian trong DB lưu UTC; dữ liệu mẫu đã đổi từ giờ Việt Nam (UTC+7).
-- =============================================================
USE ClinicDb_PhuSanTuNhan;
GO
SET QUOTED_IDENTIFIER ON;
SET ANSI_NULLS ON;
SET NOCOUNT ON;
GO

-- ---------- 1. NguoiDung: cho phép chưa có mật khẩu (hồ sơ lễ tân tạo hộ), email duy nhất ----------
IF EXISTS (SELECT 1 FROM sys.columns WHERE object_id = OBJECT_ID('dbo.NguoiDung') AND name = 'MatKhauBam' AND is_nullable = 0)
    ALTER TABLE dbo.NguoiDung ALTER COLUMN MatKhauBam VARCHAR(512) NULL;
GO
IF NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE name = 'CK_NguoiDung_MatKhau')
    ALTER TABLE dbo.NguoiDung ADD CONSTRAINT CK_NguoiDung_MatKhau
        CHECK (MatKhauBam IS NOT NULL OR TrangThai = 'INACTIVE');
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'UX_NguoiDung_ThuDienTu')
    CREATE UNIQUE INDEX UX_NguoiDung_ThuDienTu ON dbo.NguoiDung(ThuDienTu) WHERE ThuDienTu IS NOT NULL;
GO

-- ---------- 2. MaXacThuc thay MaKhoiPhucMatKhau (BN02, LT05); OTP mô phỏng hiện trên màn ----------
IF OBJECT_ID('dbo.MaXacThuc') IS NULL
BEGIN
    CREATE TABLE dbo.MaXacThuc (
        MaXacThuc VARCHAR(50) NOT NULL PRIMARY KEY,
        MaNguoiDung VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
        LoaiMa VARCHAR(20) NOT NULL CHECK (LoaiMa IN ('REGISTER','RECOVER','LINK')),
        MaBamXacThuc VARBINARY(32) NOT NULL,      -- SHA-256 của mã 6 số; mã gốc chỉ hiện một lần trên màn hình
        SoLanSai INT NOT NULL DEFAULT 0 CHECK (SoLanSai >= 0),
        MaNguoiTao VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
        ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        ThoiDiemHetHan DATETIME2(0) NOT NULL,
        ThoiDiemDaDung DATETIME2(0) NULL,
        CHECK (ThoiDiemHetHan > ThoiDiemTao)
    );
    CREATE INDEX IX_MaXacThuc_NguoiDung ON dbo.MaXacThuc(MaNguoiDung, LoaiMa, ThoiDiemDaDung);
END
IF OBJECT_ID('dbo.MaKhoiPhucMatKhau') IS NOT NULL
    EXEC(N'IF NOT EXISTS (SELECT 1 FROM dbo.MaKhoiPhucMatKhau) DROP TABLE dbo.MaKhoiPhucMatKhau');
GO

-- ---------- 3. Bảng mới theo Figma ----------
IF OBJECT_ID('dbo.KetQuaSangLoc') IS NULL
    CREATE TABLE dbo.KetQuaSangLoc (            -- BN11, BS14: sàng lọc EPDS
        MaKetQua VARCHAR(50) NOT NULL PRIMARY KEY,
        MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
        DiemEPDS INT NOT NULL CHECK (DiemEPDS BETWEEN 0 AND 30),
        CoDauHieuKhan BIT NOT NULL DEFAULT 0,   -- câu 10 có điểm
        CauTraLoi NVARCHAR(MAX) NOT NULL CHECK (ISJSON(CauTraLoi) = 1),
        TrangThai VARCHAR(20) NOT NULL DEFAULT 'NEW' CHECK (TrangThai IN ('NEW','ALERT','CONTACTED')),
        ThoiDiemLam DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        MaBacSiLienHe VARCHAR(50) NULL REFERENCES dbo.BacSi(MaBacSi),
        ThoiDiemLienHe DATETIME2(0) NULL,
        GhiNhanLienHe NVARCHAR(1000) NULL,
        CHECK (TrangThai <> 'CONTACTED' OR (MaBacSiLienHe IS NOT NULL AND ThoiDiemLienHe IS NOT NULL))
    );
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'IX_SangLoc_HoSo')
    CREATE INDEX IX_SangLoc_HoSo ON dbo.KetQuaSangLoc(MaHoSoThaiKy, ThoiDiemLam);
IF OBJECT_ID('dbo.MauPhanHoi') IS NULL
    CREATE TABLE dbo.MauPhanHoi (               -- QTV10, LT11, LT12
        MaMau VARCHAR(50) NOT NULL PRIMARY KEY,
        Ten NVARCHAR(200) NOT NULL,
        Nhom NVARCHAR(100) NOT NULL,
        NoiDung NVARCHAR(2000) NOT NULL,
        DangHoatDong BIT NOT NULL DEFAULT 1,
        MaNguoiCapNhat VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
        ThoiDiemCapNhat DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME()
    );
IF OBJECT_ID('dbo.DeNghiPhanCong') IS NULL
    CREATE TABLE dbo.DeNghiPhanCong (           -- LT12 -> QTV08, QTV02
        MaDeNghi VARCHAR(50) NOT NULL PRIMARY KEY,
        MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
        MaYeuCau VARCHAR(50) NULL REFERENCES dbo.YeuCauSauKham(MaYeuCau),
        GhiChuLeTan NVARCHAR(1000) NULL,
        TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','ASSIGNED','REJECTED')),
        MaNguoiGui VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
        ThoiDiemGui DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        MaNguoiXuLy VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
        ThoiDiemXuLy DATETIME2(0) NULL,
        LyDoTuChoi NVARCHAR(500) NULL,
        MaPhanCong VARCHAR(50) NULL REFERENCES dbo.PhanCongBacSi(MaPhanCong),
        CHECK (TrangThai <> 'REJECTED' OR LyDoTuChoi IS NOT NULL),
        CHECK (TrangThai = 'PENDING' OR (MaNguoiXuLy IS NOT NULL AND ThoiDiemXuLy IS NOT NULL))
    );
IF OBJECT_ID('dbo.LienHeLichKham') IS NULL
    CREATE TABLE dbo.LienHeLichKham (           -- QTV07 -> LT13
        MaLienHe VARCHAR(50) NOT NULL PRIMARY KEY,
        MaLichKham VARCHAR(50) NOT NULL REFERENCES dbo.LichKham(MaLichKham),
        LyDo NVARCHAR(300) NOT NULL,
        TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','DONE')),
        KenhLienHe VARCHAR(20) NULL CHECK (KenhLienHe IN ('PHONE','SMS','IN_PERSON','OTHER')),
        KetQuaLienHe NVARCHAR(500) NULL,
        MaNguoiLienHe VARCHAR(50) NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
        ThoiDiemLienHe DATETIME2(0) NULL,
        ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        CHECK (TrangThai <> 'DONE' OR (KenhLienHe IS NOT NULL AND ThoiDiemLienHe IS NOT NULL AND MaNguoiLienHe IS NOT NULL))
    );
GO

-- ---------- 4. Cột bổ sung ----------
IF COL_LENGTH('dbo.YeuCauSauKham', 'HanBoSung') IS NULL
    ALTER TABLE dbo.YeuCauSauKham ADD HanBoSung DATETIME2(0) NULL;                       -- LT12
IF COL_LENGTH('dbo.LichKham', 'KenhDat') IS NULL
    ALTER TABLE dbo.LichKham ADD KenhDat VARCHAR(20) NOT NULL
        CONSTRAINT DF_LichKham_KenhDat DEFAULT 'APP'
        CONSTRAINT CK_LichKham_KenhDat CHECK (KenhDat IN ('APP','PHONE','COUNTER'));      -- LT06
IF COL_LENGTH('dbo.LichKham', 'DenTre') IS NULL
    ALTER TABLE dbo.LichKham ADD DenTre BIT NOT NULL CONSTRAINT DF_LichKham_DenTre DEFAULT 0;  -- LT04
IF COL_LENGTH('dbo.HoSoThaiKy', 'TenHoSo') IS NULL
    ALTER TABLE dbo.HoSoThaiKy ADD TenHoSo NVARCHAR(100) NULL;                           -- BN05
IF COL_LENGTH('dbo.HoSoThaiKy', 'TienSuSanKhoa') IS NULL
    ALTER TABLE dbo.HoSoThaiKy ADD TienSuSanKhoa NVARCHAR(MAX) NULL;                     -- BN05
IF COL_LENGTH('dbo.TepDinhKem', 'NoiDung') IS NULL
BEGIN
    ALTER TABLE dbo.TepDinhKem ADD NoiDung VARBINARY(MAX) NULL;                          -- tệp lưu trong DB, tối đa 2 MB
    EXEC(N'ALTER TABLE dbo.TepDinhKem ADD CONSTRAINT CK_TepDinhKem_DungLuong
        CHECK (NoiDung IS NULL OR DATALENGTH(NoiDung) <= 2097152)');
END
GO

-- ---------- 5. Cấu hình phòng khám (QTV12, lấy theo Figma) ----------
INSERT dbo.CauHinhPhongKham (KhoaCauHinh, GiaTriCauHinh, MoTa)
SELECT v.k, v.g, v.m FROM (VALUES
 ('BOOKING_MIN_HOURS',     N'2',                          N'Đặt lịch trước giờ khám tối thiểu (giờ)'),
 ('CANCEL_BEFORE_HOURS',   N'4',                          N'Hủy lịch trước giờ khám (giờ), chưa check-in'),
 ('RESCHEDULE_BEFORE_HOURS', N'4',                        N'Dời lịch trước giờ khám (giờ)'),
 ('FORM_DEADLINE_HOURS',   N'4',                          N'Hạn tiếp nhận biểu mẫu (giờ làm việc)'),
 ('DOCTOR_REPLY_DAYS',     N'1',                          N'Hạn bác sĩ phản hồi (ngày làm việc)'),
 ('CLINIC_NAME',           N'AN TÂM',                     N'Tên phòng khám'),
 ('CLINIC_LOCATION',       N'Đà Nẵng',                    N'Địa điểm phòng khám'),
 ('OPENING_HOURS',         N'07:30-11:30;13:30-17:00',    N'Giờ mở cửa'),
 ('CLINIC_PHONE',          N'0236 123 4567',              N'Số điện thoại phòng khám (nút gọi khi cảnh báo EPDS)')
) v(k,g,m)
WHERE NOT EXISTS (SELECT 1 FROM dbo.CauHinhPhongKham c WHERE c.KhoaCauHinh = v.k);
GO

-- ---------- 6. Login cho app (không dùng sa) ----------
USE master;
IF NOT EXISTS (SELECT 1 FROM sys.server_principals WHERE name = 'antam_app')
    CREATE LOGIN antam_app WITH PASSWORD = N'AnTam@2026', CHECK_POLICY = OFF, DEFAULT_DATABASE = ClinicDb_PhuSanTuNhan;
GO
USE ClinicDb_PhuSanTuNhan;
IF NOT EXISTS (SELECT 1 FROM sys.database_principals WHERE name = 'antam_app')
    CREATE USER antam_app FOR LOGIN antam_app;
ALTER ROLE db_datareader ADD MEMBER antam_app;
ALTER ROLE db_datawriter ADD MEMBER antam_app;
-- Dữ liệu nghiệp vụ không xóa cứng: cấm DELETE trên mọi bảng, TRỪ các bảng chi tiết của đơn thuốc NHÁP
-- (bác sĩ được bỏ dòng thuốc khỏi đơn nháp trước khi phát hành).
REVOKE DELETE ON SCHEMA::dbo FROM antam_app;
DECLARE @denySql NVARCHAR(MAX) = N'';
SELECT @denySql += N'DENY DELETE ON dbo.' + QUOTENAME(name) + N' TO antam_app;'
FROM sys.tables WHERE name NOT IN ('ChiTietDonThuoc', 'NhacUongThuoc');
EXEC(@denySql);
GO

-- ---------- 7. Dữ liệu mẫu khớp Figma (mật khẩu mọi tài khoản mẫu: 123456) ----------
IF NOT EXISTS (SELECT 1 FROM dbo.NguoiDung WHERE MaNguoiDung = 'AD001')
BEGIN
    DECLARE @h VARCHAR(64) = LOWER(CONVERT(VARCHAR(64), HASHBYTES('SHA2_256', '123456'), 2));
    DECLARE @now DATETIME2(0) = SYSUTCDATETIME();
    DECLARE @today DATE = CAST(DATEADD(HOUR, 7, @now) AS DATE);

    INSERT dbo.NguoiDung (MaNguoiDung, MaTraCuu, HoTen, NgaySinh, SoDienThoai, ThuDienTu, DiaChi, MatKhauBam, VaiTro) VALUES
    ('AD001',  'AD001',  N'Võ Văn Phương',  '1990-05-12', '0901234567', N'phuong.admin@antam.vn',  N'Đà Nẵng', @h, 'ADMIN'),
    ('LT001',  'LT001',  N'Trần Thu Hà',    '1995-03-08', '0903000001', N'ha.letan@antam.vn',      N'Đà Nẵng', @h, 'RECEPTION'),
    ('BS001',  'BS001',  N'Lê Hoàng Lan',   '1985-09-20', '0902000001', N'lan.bacsi@antam.vn',     N'Đà Nẵng', @h, 'DOCTOR'),
    ('BS002',  'BS002',  N'Nguyễn Minh Anh','1988-01-15', '0902000002', N'anh.bacsi@antam.vn',     N'Đà Nẵng', @h, 'DOCTOR'),
    ('BN025',  'BN025',  N'Trần Ngọc Linh', '1996-11-02', '0905000025', N'linh.tran@example.com',  N'Hải Châu, Đà Nẵng', @h, 'PATIENT');

    INSERT dbo.ChuyenKhoa (MaChuyenKhoa, Ten) VALUES ('CK01', N'Sản phụ khoa');
    INSERT dbo.BacSi (MaBacSi, MaChuyenKhoa, ChucDanh, MoTa) VALUES
    ('BS001', 'CK01', N'BS. Sản phụ khoa', N'Khám thai và theo dõi thai kỳ'),
    ('BS002', 'CK01', N'BS. Sản phụ khoa', N'Khám phụ khoa');
    INSERT dbo.BenhNhan (MaBenhNhan, TenNguoiLienHeKhanCap, SoDienThoaiKhanCap) VALUES
    ('BN025', N'Nguyễn Văn Nam', '0905999999');

    INSERT dbo.DichVu (MaDichVu, Ten, MoTa, DonGia, ThoiLuongPhut) VALUES
    ('DV001', N'Khám thai định kỳ', N'Theo dõi sức khỏe mẹ và bé theo từng giai đoạn thai kỳ', 300000, 30),
    ('DV002', N'Siêu âm thai',      N'Siêu âm theo dõi thai kỳ',                         400000, 30),
    ('DV003', N'Khám phụ khoa',     N'Khám và tư vấn phụ khoa',                          250000, 30);
    INSERT dbo.DichVuBacSi (MaBacSi, MaDichVu) VALUES
    ('BS001','DV001'),('BS001','DV002'),('BS001','DV003'),('BS002','DV001'),('BS002','DV003');

    INSERT dbo.Thuoc (MaThuoc, Ten, HoatChat, HamLuong, DangBaoChe, DonViTinh) VALUES
    ('T001', N'Thuốc minh họa A', N'Hoạt chất demo A', N'Hàm lượng demo', N'Viên nén', N'viên'),
    ('T002', N'Thuốc minh họa B', N'Hoạt chất demo B', N'Hàm lượng demo', N'Viên nang', N'viên');

    -- Hồ sơ HS025 (đã xác nhận, có bác sĩ phụ trách). Mỗi mẹ chỉ có MỘT thai kỳ đang theo dõi nên không còn hồ sơ lần 2 cho BN025
    INSERT dbo.HoSoThaiKy (MaHoSoThaiKy, MaBenhNhan, TenHoSo, NgayDauKyKinhCuoi, NgayDuSinh, CanCuTinhTuoiThai,
                           MaBacSiXacNhan, ThoiDiemXacNhan, TienSuSanKhoa, GhiChuTienSu, GhiChuDiUng)
    VALUES ('HS025','BN025', N'Thai kỳ lần 1', DATEADD(DAY,-140,@today), DATEADD(DAY,140,@today), N'Theo ngày kinh cuối',
            'BS001', @now, N'Chưa sinh lần nào', N'Không ghi nhận', N'Không dị ứng');
    INSERT dbo.PhanCongBacSi (MaPhanCong, MaHoSoThaiKy, MaBacSi, ThoiDiemBatDau, MaNguoiPhanCong, LyDo)
    VALUES ('PC001','HS025','BS001', DATEADD(DAY,-100,@now), 'AD001', N'Phân công ban đầu');

    INSERT dbo.MauPhanHoi (MaMau, Ten, Nhom, NoiDung, MaNguoiCapNhat) VALUES
    ('MPH01', N'Hướng dẫn đổi lịch',    N'Lịch hẹn',   N'Anh/chị vui lòng chọn khung giờ trống trong mục Lịch khám để dời lịch.', 'AD001'),
    ('MPH02', N'Thủ tục hoàn phí',      N'Thanh toán', N'Phòng khám sẽ kiểm tra giao dịch và phản hồi trong 1 ngày làm việc.', 'AD001'),
    ('MPH03', N'Hướng dẫn gửi tệp',     N'Hồ sơ',      N'Anh/chị có thể đính kèm tệp ảnh hoặc PDF dung lượng tối đa 2 MB.', 'AD001');

    -- Khung giờ 14 ngày tới (giờ VN): BS001 sáng 07:30-11:30 + chiều 13:30-17:00, BS002 chỉ chiều; bỏ Chủ nhật
    DECLARE @i INT = 0, @m INT, @day DATE, @doc VARCHAR(50), @tag VARCHAR(30);
    DECLARE @bs TABLE (ma VARCHAR(50), sang BIT);
    INSERT @bs VALUES ('BS001',1),('BS002',0);
    WHILE @i < 14
    BEGIN
        SET @day = DATEADD(DAY, @i, @today);
        IF DATEDIFF(DAY, '19000101', @day) % 7 <> 6   -- 6 = Chủ nhật
        BEGIN
            DECLARE c CURSOR LOCAL FAST_FORWARD FOR SELECT ma FROM @bs;
            OPEN c; FETCH NEXT FROM c INTO @doc;
            WHILE @@FETCH_STATUS = 0
            BEGIN
                SET @m = CASE WHEN (SELECT sang FROM @bs WHERE ma = @doc) = 1 THEN 450 ELSE 810 END;  -- 07:30 hoặc 13:30
                WHILE @m < 1020                                                                         -- đến 17:00
                BEGIN
                    IF @m < 690 OR @m >= 810                                                            -- bỏ 11:30-13:30
                    BEGIN
                        SET @tag = CONVERT(VARCHAR(8), @day, 112) + '-' + RIGHT('0' + CAST(@m/60 AS VARCHAR(2)), 2) + RIGHT('0' + CAST(@m%60 AS VARCHAR(2)), 2);
                        INSERT dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao)
                        VALUES ('KG-' + @doc + '-' + @tag, @doc,
                                DATEADD(MINUTE, @m - 420, CAST(@day AS DATETIME2(0))),
                                DATEADD(MINUTE, @m - 420 + 30, CAST(@day AS DATETIME2(0))), 'AD001');
                    END
                    SET @m += 30;
                END
                FETCH NEXT FROM c INTO @doc;
            END
            CLOSE c; DEALLOCATE c;
        END
        SET @i += 1;
    END
END
GO
-- ---------- 8. Phòng khám của bác sĩ (Figma: "BS. Lê Hoàng Lan · Phòng 02") ----------
IF COL_LENGTH('dbo.BacSi', 'PhongKham') IS NULL
    ALTER TABLE dbo.BacSi ADD PhongKham NVARCHAR(50) NULL;
GO
UPDATE dbo.BacSi SET PhongKham = N'Phòng 02' WHERE MaBacSi = 'BS001' AND PhongKham IS NULL;
UPDATE dbo.BacSi SET PhongKham = N'Phòng 01' WHERE MaBacSi = 'BS002' AND PhongKham IS NULL;
GO
PRINT N'Đã bổ sung CSDL và dữ liệu mẫu.';
GO

-- =============================================================
-- PHẦN 3 – DỮ LIỆU MẪU CHO TỪNG CHỨC NĂNG (để vào xem và thử mọi màn hình)
-- Chạy được nhiều lần (có kiểm tra tồn tại). Mọi mã mẫu có tiền tố DM / BN026+ / BS003 / LT002+ để dễ nhận ra.
-- Ngày giờ tính theo NGÀY CHẠY SCRIPT (hôm nay, hôm qua, tuần sau...), nên chạy lại sau vài ngày sẽ có dữ liệu "mới".
-- Mật khẩu mọi tài khoản mẫu: 123456
--   Bệnh nhân : 0905000025 (Linh) · 0905000026 (Mai) · 0905000027 (Nhung) · 0905000029 (Ngân) · 0905000028 (Trúc: hồ sơ quầy, chưa có tài khoản)
--   Bác sĩ    : 0902000001 (Lan) · 0902000002 (Anh) · 0902000003 (Hân)
--   Lễ tân    : 0903000001 (Hà) · 0903000002 (Lan Anh) · 0903000003 (Nam – đang bị khóa, để thử "Mở khóa")
--   Quản trị  : 0901234567
-- Mã liên kết tài khoản cho hồ sơ quầy của Trúc: SĐT 0905000028 + mã 123456 (Đăng nhập → Tạo tài khoản → Liên kết hồ sơ tại quầy).
-- =============================================================
SET ANSI_NULLS ON; SET QUOTED_IDENTIFIER ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON; SET CONCAT_NULL_YIELDS_NULL ON; SET ARITHABORT ON; SET XACT_ABORT ON; SET NOCOUNT ON;
GO
IF NOT EXISTS (SELECT 1 FROM dbo.NguoiDung WHERE MaNguoiDung = 'BN026') AND EXISTS (SELECT 1 FROM dbo.NguoiDung WHERE MaNguoiDung = 'AD001')
BEGIN
    DECLARE @h VARCHAR(64) = LOWER(CONVERT(VARCHAR(64), HASHBYTES('SHA2_256', '123456'), 2));
    DECLARE @now DATETIME2(0) = SYSUTCDATETIME();
    DECLARE @today DATE = CAST(DATEADD(HOUR, 7, @now) AS DATE);

    -- ---------- 1. Nhân sự, bệnh nhân, danh mục ----------
    INSERT dbo.NguoiDung (MaNguoiDung, MaTraCuu, HoTen, NgaySinh, SoDienThoai, ThuDienTu, DiaChi, MatKhauBam, VaiTro, TrangThai) VALUES
    ('BS003', 'BS003', N'Phạm Gia Hân',       '1990-07-04', '0902000003', N'han.bacsi@antam.vn',   N'Đà Nẵng', @h, 'DOCTOR',    'ACTIVE'),
    ('LT002', 'LT002', N'Nguyễn Lan Anh',     '1997-12-21', '0903000002', N'lananh.letan@antam.vn', N'Đà Nẵng', @h, 'RECEPTION', 'ACTIVE'),
    ('LT003', 'LT003', N'Hoàng Văn Nam',      '1993-02-17', '0903000003', N'nam.letan@antam.vn',    N'Đà Nẵng', @h, 'RECEPTION', 'LOCKED'),
    ('BN026', 'BN026', N'Nguyễn Thị Mai',     '1994-04-09', '0905000026', N'mai.nguyen@example.com', N'Thanh Khê, Đà Nẵng', @h, 'PATIENT', 'ACTIVE'),
    ('BN027', 'BN027', N'Phạm Hồng Nhung',    '1992-08-30', '0905000027', N'nhung.pham@example.com', N'Sơn Trà, Đà Nẵng',   @h, 'PATIENT', 'ACTIVE'),
    ('BN029', 'BN029', N'Đặng Kim Ngân',      '1998-01-25', '0905000029', N'ngan.dang@example.com',  N'Liên Chiểu, Đà Nẵng', @h, 'PATIENT', 'ACTIVE');
    -- hồ sơ tạo tại quầy: chưa có mật khẩu, trạng thái INACTIVE (liên kết tài khoản bằng mã của lễ tân)
    INSERT dbo.NguoiDung (MaNguoiDung, MaTraCuu, HoTen, NgaySinh, SoDienThoai, DiaChi, MatKhauBam, VaiTro, TrangThai)
    VALUES ('BN028', 'BN028', N'Võ Thanh Trúc', '1995-06-14', '0905000028', N'Cẩm Lệ, Đà Nẵng', NULL, 'PATIENT', 'INACTIVE');

    INSERT dbo.ChuyenKhoa (MaChuyenKhoa, Ten) VALUES ('CK02', N'Siêu âm sản khoa');
    INSERT dbo.BacSi (MaBacSi, MaChuyenKhoa, ChucDanh, MoTa, PhongKham) VALUES
    ('BS003', 'CK02', N'BS. Siêu âm sản khoa', N'Siêu âm thai, đo thai và sàng lọc hình thái', N'Phòng 03');
    INSERT dbo.BenhNhan (MaBenhNhan, TenNguoiLienHeKhanCap, SoDienThoaiKhanCap) VALUES
    ('BN026', N'Trần Văn Hùng', '0905888001'), ('BN027', N'Lê Thị Hoa', '0905888002'),
    ('BN028', N'Võ Văn Tâm',    '0905888003'), ('BN029', N'Đặng Văn Khoa', '0905888004');

    INSERT dbo.DichVu (MaDichVu, Ten, MoTa, DonGia, ThoiLuongPhut) VALUES
    ('DV004', N'Khám sau sinh',               N'Kiểm tra sức khỏe mẹ sau sinh',               280000, 30),
    ('DV005', N'Tư vấn dinh dưỡng thai kỳ',   N'Hướng dẫn chế độ ăn và bổ sung vi chất',      200000, 20);
    INSERT dbo.DichVuBacSi (MaBacSi, MaDichVu) VALUES
    ('BS001','DV004'), ('BS002','DV004'), ('BS002','DV005'),
    ('BS003','DV001'), ('BS003','DV002'), ('BS003','DV003'), ('BS003','DV005');

    INSERT dbo.Thuoc (MaThuoc, Ten, HoatChat, HamLuong, DangBaoChe, DonViTinh) VALUES
    ('T003', N'Viên sắt (minh họa)',      N'Sắt fumarat',    N'60 mg',  N'Viên nén bao phim', N'viên'),
    ('T004', N'Acid folic (minh họa)',    N'Acid folic',     N'5 mg',   N'Viên nén',          N'viên'),
    ('T005', N'Canxi (minh họa)',         N'Canxi carbonat', N'500 mg', N'Viên nhai',         N'viên');
    INSERT dbo.MauPhanHoi (MaMau, Ten, Nhom, NoiDung, MaNguoiCapNhat) VALUES
    ('MPH04', N'Giờ làm việc',          N'Lịch hẹn',   N'Phòng khám làm việc từ 07:30 đến 17:00, thứ Hai đến thứ Bảy. Chủ nhật nghỉ.', 'AD001'),
    ('MPH05', N'Hướng dẫn thanh toán',  N'Thanh toán', N'Anh/chị có thể thanh toán trong ứng dụng hoặc tại quầy lễ tân sau khi bác sĩ hoàn tất ca khám.', 'AD001');

    -- ---------- 2. Hồ sơ thai kỳ + phân công ----------
    INSERT dbo.HoSoThaiKy (MaHoSoThaiKy, MaBenhNhan, TenHoSo, NgayDauKyKinhCuoi, NgayDuSinh, CanCuTinhTuoiThai, MaBacSiXacNhan, ThoiDiemXacNhan, TienSuSanKhoa, GhiChuTienSu, GhiChuDiUng) VALUES
    ('HS027','BN026', N'Thai kỳ lần 1', DATEADD(DAY,-84,@today),  DATEADD(DAY,196,@today), N'Theo ngày kinh cuối',   'BS001', DATEADD(DAY,-70,@now), N'Chưa sinh lần nào', N'Không ghi nhận', N'Dị ứng penicillin'),
    ('HS028','BN027', N'Thai kỳ lần 2', DATEADD(DAY,-196,@today), DATEADD(DAY,84,@today),  N'Theo siêu âm tuần 12',  'BS002', DATEADD(DAY,-150,@now), N'Đã sinh 1 lần (sinh thường)', N'Thiếu máu nhẹ', N'Không dị ứng'),
    ('HS030','BN029', N'Thai kỳ lần 1', DATEADD(DAY,-119,@today), DATEADD(DAY,161,@today), N'Theo ngày kinh cuối',   'BS003', DATEADD(DAY,-100,@now), N'Chưa sinh lần nào', N'Không ghi nhận', N'Không dị ứng');
    INSERT dbo.HoSoThaiKy (MaHoSoThaiKy, MaBenhNhan, TenHoSo, NgayDauKyKinhCuoi, TienSuSanKhoa)         -- hồ sơ mới, chưa xác nhận, chưa phân công
    VALUES ('HS029','BN028', N'Thai kỳ lần 1', DATEADD(DAY,-42,@today), N'Chưa sinh lần nào');
    INSERT dbo.PhanCongBacSi (MaPhanCong, MaHoSoThaiKy, MaBacSi, ThoiDiemBatDau, MaNguoiPhanCong, LyDo) VALUES
    ('PC002','HS027','BS001', DATEADD(DAY,-70,@now),  'AD001', N'Phân công ban đầu'),
    ('PC003','HS028','BS002', DATEADD(DAY,-150,@now), 'AD001', N'Bệnh nhân từng khám với bác sĩ này'),
    ('PC004','HS030','BS003', DATEADD(DAY,-100,@now), 'AD001', N'Hồ sơ cần theo dõi siêu âm');
    INSERT dbo.DeNghiPhanCong (MaDeNghi, MaHoSoThaiKy, GhiChuLeTan, TrangThai, MaNguoiGui) VALUES
    ('DN-DM-2', 'HS029', N'Hồ sơ mới tạo tại quầy, cần phân công bác sĩ',      'PENDING', 'LT001');

    -- ---------- 3. Khung giờ: bác sĩ mới (14 ngày tới, chiều) + khung "mẫu" hôm nay / quá khứ để có lịch sử ----------
    DECLARE @i INT = 0, @m INT, @day DATE, @tag VARCHAR(30);
    WHILE @i < 14
    BEGIN
        SET @day = DATEADD(DAY, @i, @today);
        IF DATEDIFF(DAY, '19000101', @day) % 7 <> 6
        BEGIN
            SET @m = 810;
            WHILE @m < 1020
            BEGIN
                SET @tag = CONVERT(VARCHAR(8), @day, 112) + '-' + RIGHT('0' + CAST(@m/60 AS VARCHAR(2)), 2) + RIGHT('0' + CAST(@m%60 AS VARCHAR(2)), 2);
                INSERT dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao)
                VALUES ('KG-BS003-' + @tag, 'BS003', DATEADD(MINUTE, @m - 420, CAST(@day AS DATETIME2(0))), DATEADD(MINUTE, @m - 420 + 30, CAST(@day AS DATETIME2(0))), 'AD001');
                SET @m += 30;
            END
        END
        SET @i += 1;
    END

    CREATE TABLE #sl (ma VARCHAR(50), doc VARCHAR(50), d INT, m INT);
    INSERT #sl VALUES
    ('KG-DM-T1','BS001',   0,  420), ('KG-DM-T2','BS001',   0, 1050), ('KG-DM-T3','BS002',   0, 1050), ('KG-DM-T4','BS003',   0, 1050),
    ('KG-DM-P1','BS001', -21,  540), ('KG-DM-P2','BS001',  -7,  540), ('KG-DM-P3','BS001', -10,  600), ('KG-DM-P4','BS002',  -5,  840),
    ('KG-DM-P5','BS003',  -3,  900), ('KG-DM-P6','BS001', -30,  540), ('KG-DM-P7','BS001',  -2,  900), ('KG-DM-P8','BS002',  -4,  900);
    INSERT dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao)
    SELECT ma, doc, DATEADD(MINUTE, m - 420, CAST(DATEADD(DAY, d, @today) AS DATETIME2(0))),
           DATEADD(MINUTE, m - 420 + 30, CAST(DATEADD(DAY, d, @today) AS DATETIME2(0))), 'AD001' FROM #sl;

    -- khung giờ sắp tới còn trống (dùng cho lịch đã đặt trước)
    DECLARE @f1 VARCHAR(50), @f2 VARCHAR(50), @f3 VARCHAR(50), @f4 VARCHAR(50), @f5 VARCHAR(50), @f6 VARCHAR(50);
    SET @f1 = (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS001' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= DATEADD(MINUTE, -420, CAST(DATEADD(DAY, 2, @today) AS DATETIME2(0))) AND NOT EXISTS (SELECT 1 FROM dbo.LichKham l WHERE l.MaKhungGio = k.MaKhungGio AND l.ChiemCho = 1) ORDER BY k.ThoiDiemBatDau OFFSET 2 ROWS FETCH NEXT 1 ROWS ONLY);
    SET @f2 = (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS002' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= DATEADD(MINUTE, -420, CAST(DATEADD(DAY, 9, @today) AS DATETIME2(0))) AND NOT EXISTS (SELECT 1 FROM dbo.LichKham l WHERE l.MaKhungGio = k.MaKhungGio AND l.ChiemCho = 1) ORDER BY k.ThoiDiemBatDau OFFSET 1 ROWS FETCH NEXT 1 ROWS ONLY);
    SET @f3 = (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS001' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= DATEADD(MINUTE, -420, CAST(DATEADD(DAY, 1, @today) AS DATETIME2(0))) AND NOT EXISTS (SELECT 1 FROM dbo.LichKham l WHERE l.MaKhungGio = k.MaKhungGio AND l.ChiemCho = 1) ORDER BY k.ThoiDiemBatDau OFFSET 4 ROWS FETCH NEXT 1 ROWS ONLY);
    SET @f4 = (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS002' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= DATEADD(MINUTE, -420, CAST(DATEADD(DAY, 3, @today) AS DATETIME2(0))) AND NOT EXISTS (SELECT 1 FROM dbo.LichKham l WHERE l.MaKhungGio = k.MaKhungGio AND l.ChiemCho = 1) ORDER BY k.ThoiDiemBatDau OFFSET 2 ROWS FETCH NEXT 1 ROWS ONLY);
    SET @f5 = (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS003' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= DATEADD(MINUTE, -420, CAST(DATEADD(DAY, 5, @today) AS DATETIME2(0))) AND NOT EXISTS (SELECT 1 FROM dbo.LichKham l WHERE l.MaKhungGio = k.MaKhungGio AND l.ChiemCho = 1) ORDER BY k.ThoiDiemBatDau OFFSET 1 ROWS FETCH NEXT 1 ROWS ONLY);
    SET @f6 = (SELECT k.MaKhungGio FROM dbo.KhungGioKham k WHERE k.MaBacSi = 'BS002' AND k.MaKhungGio NOT LIKE 'KG-DM-%' AND k.ThoiDiemBatDau >= DATEADD(MINUTE, -420, CAST(DATEADD(DAY, 1, @today) AS DATETIME2(0))) AND NOT EXISTS (SELECT 1 FROM dbo.LichKham l WHERE l.MaKhungGio = k.MaKhungGio AND l.ChiemCho = 1) ORDER BY k.ThoiDiemBatDau OFFSET 3 ROWS FETCH NEXT 1 ROWS ONLY);

    -- ---------- 4. Lịch hẹn đủ mọi trạng thái ----------
    CREATE TABLE #lk (ma VARCHAR(50), hs VARCHAR(50), slot VARCHAR(50), doc VARCHAR(50), dv VARCHAR(50), ly NVARCHAR(300), gia DECIMAL(18,2),
                      tt VARCHAR(20), kenh VARCHAR(20), nguoi VARCHAR(50), huy NVARCHAR(300) NULL);
    INSERT #lk VALUES
    -- đã khám xong (có kết quả, đơn thuốc, hóa đơn)
    ('LK-DM-C1','HS025','KG-DM-P1','BS001','DV001', N'Khám thai định kỳ tuần 17',   300000,'COMPLETED','APP',    'BN025', NULL),
    ('LK-DM-C2','HS025','KG-DM-P2','BS001','DV001', N'Khám thai định kỳ tuần 19',   300000,'COMPLETED','APP',    'BN025', NULL),
    ('LK-DM-C3','HS025','KG-DM-T1','BS001','DV001', N'Khám thai định kỳ tuần 20',   300000,'COMPLETED','COUNTER','LT001', NULL),
    ('LK-DM-C4','HS027','KG-DM-P3','BS001','DV001', N'Khám thai lần đầu',            300000,'COMPLETED','APP',    'BN026', NULL),
    ('LK-DM-C5','HS028','KG-DM-P4','BS002','DV001', N'Khám thai tuần 27',            300000,'COMPLETED','PHONE',  'LT001', NULL),
    ('LK-DM-C6','HS030','KG-DM-P5','BS003','DV002', N'Siêu âm thai tuần 16',         400000,'COMPLETED','APP',    'BN029', NULL),
    ('LK-DM-C7','HS025','KG-DM-P6','BS001','DV001', N'Khám thai định kỳ tuần 15',   300000,'COMPLETED','APP',    'BN025', NULL),
    -- hôm nay: chờ check-in / đang chờ khám / đang khám
    ('LK-DM-T1','HS027','KG-DM-T2','BS001','DV001', N'Khám thai định kỳ',            300000,'BOOKED',     'APP',    'BN026', NULL),
    ('LK-DM-T2','HS028','KG-DM-T3','BS002','DV001', N'Khám thai định kỳ',            300000,'CHECKED_IN', 'APP',    'BN027', NULL),
    ('LK-DM-T3','HS030','KG-DM-T4','BS003','DV002', N'Siêu âm thai',                 400000,'IN_PROGRESS','APP',    'BN029', NULL),
    -- không đến / đã hủy
    ('LK-DM-N1','HS027','KG-DM-P7','BS001','DV001', N'Khám thai định kỳ',            300000,'NO_SHOW',    'APP',    'BN026', NULL),
    ('LK-DM-X1','HS028','KG-DM-P8','BS002','DV001', N'Khám thai định kỳ',            300000,'CANCELLED',  'APP',    'BN027', N'Bận việc đột xuất, xin đổi lịch');
    IF @f1 IS NOT NULL INSERT #lk VALUES ('LK-DM-F1','HS025',@f1,'BS001','DV001', N'Khám thai định kỳ tuần 22',  300000,'BOOKED','APP',    'BN025', NULL);
    IF @f2 IS NOT NULL INSERT #lk VALUES ('LK-DM-F2','HS025',@f2,'BS002','DV005', N'Tư vấn dinh dưỡng',          200000,'BOOKED','APP',    'BN025', NULL);
    IF @f3 IS NOT NULL INSERT #lk VALUES ('LK-DM-F3','HS027',@f3,'BS001','DV001', N'Khám thai tuần 13',          300000,'BOOKED','APP',    'BN026', NULL);
    IF @f4 IS NOT NULL INSERT #lk VALUES ('LK-DM-F4','HS028',@f4,'BS002','DV001', N'Khám thai tuần 31',          300000,'BOOKED','APP',    'BN027', NULL);
    IF @f5 IS NOT NULL INSERT #lk VALUES ('LK-DM-F5','HS030',@f5,'BS003','DV001', N'Khám thai tuần 20',          300000,'BOOKED','APP',    'BN029', NULL);
    IF @f6 IS NOT NULL INSERT #lk VALUES ('LK-DM-F6','HS029',@f6,'BS002','DV003', N'Khám phụ khoa (đặt tại quầy)',250000,'BOOKED','COUNTER','LT001', NULL);

    INSERT dbo.LichKham (MaLichKham, MaHoSoThaiKy, MaKhungGio, MaBacSi, MaDichVu, LyDo, DonGiaLucDat, TrangThai, ChiemCho, MaBamQR, MaNguoiTao, ThoiDiemTao,
                         MaNguoiHuy, ThoiDiemHuy, LyDoHuy, ThoiDiemBatDauKham, ThoiDiemHoanTat, KenhDat)
    SELECT l.ma, l.hs, l.slot, l.doc, l.dv, l.ly, l.gia, l.tt, CASE WHEN l.tt IN ('CANCELLED','NO_SHOW') THEN 0 ELSE 1 END, CRYPT_GEN_RANDOM(32), l.nguoi,
           DATEADD(DAY, -2, CASE WHEN k.ThoiDiemBatDau < @now THEN k.ThoiDiemBatDau ELSE @now END),
           CASE WHEN l.tt = 'CANCELLED' THEN l.nguoi END, CASE WHEN l.tt = 'CANCELLED' THEN DATEADD(HOUR, -6, k.ThoiDiemBatDau) END, l.huy,
           CASE WHEN l.tt IN ('COMPLETED','IN_PROGRESS') THEN DATEADD(MINUTE, 5, k.ThoiDiemBatDau) END,
           CASE WHEN l.tt = 'COMPLETED' THEN DATEADD(MINUTE, 30, k.ThoiDiemBatDau) END, l.kenh
    FROM #lk l JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.slot;
    INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioMoi, TrangThaiMoi, MaNguoiThayDoi)
    SELECT 'LS-' + l.ma, l.ma, 'CREATE', l.slot, 'BOOKED', l.nguoi FROM #lk l;
    INSERT dbo.LichSuLichKham (MaLichSu, MaLichKham, HanhDong, MaKhungGioCu, TrangThaiCu, TrangThaiMoi, LyDo, MaNguoiThayDoi)
    SELECT 'LS-' + l.ma + '-S', l.ma, CASE WHEN l.tt = 'CANCELLED' THEN 'CANCEL' ELSE 'STATUS_CHANGE' END, l.slot, 'BOOKED', l.tt, l.huy, 'LT001'
    FROM #lk l WHERE l.tt IN ('CANCELLED','NO_SHOW');

    -- hàng đợi hôm nay (LT08, BS04)
    INSERT dbo.HangDoiKham (MaLuotCho, MaLichKham, MaBacSi, NgayXepHang, SoThuTu, TrangThai, MaNguoiTiepNhan, ThoiDiemGoiLuot) VALUES
    ('Q-DM-C3', 'LK-DM-C3', 'BS001', @today, 1, 'DONE',        'LT001', DATEADD(HOUR, -1, @now)),
    ('Q-DM-T2', 'LK-DM-T2', 'BS002', @today, 1, 'WAITING',     'LT001', NULL),
    ('Q-DM-T3', 'LK-DM-T3', 'BS003', @today, 1, 'IN_PROGRESS', 'LT002', DATEADD(MINUTE, -10, @now));

    -- khung bị khóa có lịch hẹn → lễ tân cần liên hệ (LT13, BS03, QTV07)
    IF @f4 IS NOT NULL
    BEGIN
        UPDATE dbo.KhungGioKham SET BiKhoa = 1, LyDoKhoa = N'Bác sĩ có việc đột xuất' WHERE MaKhungGio = @f4;
        INSERT dbo.LienHeLichKham (MaLienHe, MaLichKham, LyDo) VALUES ('LH-DM-1', 'LK-DM-F4', N'Khung giờ bị khóa: Bác sĩ có việc đột xuất');
    END
    IF @f5 IS NOT NULL
        INSERT dbo.LienHeLichKham (MaLienHe, MaLichKham, LyDo, TrangThai, KenhLienHe, KetQuaLienHe, MaNguoiLienHe, ThoiDiemLienHe)
        VALUES ('LH-DM-2', 'LK-DM-F5', N'Bác sĩ đổi ca làm', 'DONE', 'PHONE', N'Đã gọi, bệnh nhân giữ nguyên lịch', 'LT001', DATEADD(HOUR, -5, @now));

    -- ---------- 5. Kết quả khám, đơn thuốc, chỉ số, tệp (BN09, BN10, BN11, BS06–BS08, BS13) ----------
    INSERT dbo.BenhAn (MaBenhAn, MaLichKham, MaHoSoThaiKy, MaBacSi, SoPhienBan, TrieuChung, KetQuaKham, KetLuan, LoiKhuyen, NgayHenTaiKham, TrangThai, ThoiDiemKy, ThoiDiemTao)
    SELECT 'BA-' + RIGHT(l.ma, 2), l.ma, l.hs, l.doc, 1,
           N'Khám thai theo lịch hẹn, mẹ khỏe, không đau bụng, không ra huyết',
           N'Tim thai đều, ối đủ, huyết áp bình thường',
           CASE l.ma WHEN 'LK-DM-C5' THEN N'Thai 27 tuần phát triển bình thường, mẹ thiếu máu nhẹ' WHEN 'LK-DM-C6' THEN N'Hình thái thai bình thường' ELSE N'Thai phát triển bình thường theo tuổi thai' END,
           N'Uống đủ nước, ăn đa dạng, nghỉ ngơi hợp lý; đến ngay phòng khám nếu đau bụng hoặc ra huyết.',
           CAST(DATEADD(DAY, 14, DATEADD(MINUTE, 420, k.ThoiDiemBatDau)) AS DATE), 'SIGNED', DATEADD(MINUTE, 25, k.ThoiDiemBatDau), DATEADD(MINUTE, 10, k.ThoiDiemBatDau)
    FROM #lk l JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.slot WHERE l.tt = 'COMPLETED';
    -- ca đang khám: bệnh án nháp
    INSERT dbo.BenhAn (MaBenhAn, MaLichKham, MaHoSoThaiKy, MaBacSi, SoPhienBan, TrieuChung, KetQuaKham, TrangThai)
    VALUES ('BA-DM-D3', 'LK-DM-T3', 'HS030', 'BS003', 1, N'Siêu âm thai tuần 20, không triệu chứng bất thường', N'Đang đo các chỉ số thai', 'DRAFT');
    -- bệnh án đã điều chỉnh (có phiên bản): v1 bị thay bằng v2 (BS13)
    UPDATE dbo.BenhAn SET TrangThai = 'VOID' WHERE MaBenhAn = 'BA-C4';
    INSERT dbo.BenhAn (MaBenhAn, MaLichKham, MaHoSoThaiKy, MaBacSi, SoPhienBan, MaBenhAnTruoc, LyDoDieuChinh, TrieuChung, KetQuaKham, KetLuan, LoiKhuyen, TrangThai, ThoiDiemKy, ThoiDiemTao)
    SELECT 'BA-C4-V2', 'LK-DM-C4', 'HS027', 'BS001', 2, 'BA-C4', N'Bổ sung kết quả xét nghiệm máu', N'Khám thai lần đầu, mẹ khỏe', N'Tim thai đều; xét nghiệm máu bình thường',
           N'Thai phát triển bình thường, đã bổ sung kết quả xét nghiệm', N'Bổ sung acid folic theo đơn; tái khám sau 4 tuần.', 'SIGNED', DATEADD(HOUR, 4, k.ThoiDiemBatDau), DATEADD(HOUR, 3, k.ThoiDiemBatDau)
    FROM dbo.KhungGioKham k WHERE k.MaKhungGio = 'KG-DM-P3';

    -- chỉ số thai (đã được bác sĩ kiểm chứng) – biểu đồ BN11
    INSERT dbo.ChiSoThaiKy (MaChiSo, MaBenhAn, MaHoSoThaiKy, TuoiThaiTheoNgay, CanNangThaiUocTinhGram, NhipTimThai, ThoiDiemDo, NguonKetQua, MaBacSiKiemChung, ThoiDiemKiemChung)
    SELECT 'CS-DM-' + v.ma, 'BA-' + v.ma, v.hs, v.tuoi, v.can, v.tim, DATEADD(MINUTE, 15, k.ThoiDiemBatDau), N'Siêu âm tại phòng khám', v.bs, DATEADD(MINUTE, 20, k.ThoiDiemBatDau)
    FROM (VALUES ('C7','HS025','BS001',110,  120.0, 156, 'KG-DM-P6'), ('C1','HS025','BS001',119, 150.0, 154, 'KG-DM-P1'), ('C2','HS025','BS001',133, 250.0, 152, 'KG-DM-P2'),
                 ('C3','HS025','BS001',140, 300.0, 150, 'KG-DM-T1'), ('C5','HS028','BS002',191,1000.0, 142, 'KG-DM-P4'), ('C6','HS030','BS003',116, 110.0, 158, 'KG-DM-P5')) v(ma,hs,bs,tuoi,can,tim,slot)
    JOIN dbo.KhungGioKham k ON k.MaKhungGio = v.slot;
    INSERT dbo.ChiSoThaiKy (MaChiSo, MaBenhAn, MaHoSoThaiKy, TuoiThaiTheoNgay, NhipTimThai, ThoiDiemDo, NguonKetQua, MaBacSiKiemChung, ThoiDiemKiemChung)
    SELECT 'CS-DM-C4', 'BA-C4-V2', 'HS027', 74, 165, DATEADD(MINUTE, 15, k.ThoiDiemBatDau), N'Siêu âm tại phòng khám', 'BS001', DATEADD(MINUTE, 20, k.ThoiDiemBatDau) FROM dbo.KhungGioKham k WHERE k.MaKhungGio = 'KG-DM-P3';

    -- đơn thuốc đã phát hành (+ giờ nhắc uống cho các đơn còn hạn)
    INSERT dbo.DonThuoc (MaDonThuoc, MaBenhAn, MaBacSi, SoPhienBan, TrangThai, ThoiDiemTao, ThoiDiemPhatHanh)
    SELECT 'DT-' + v.ma, v.ba, v.bs, 1, 'ISSUED', DATEADD(MINUTE, 12, k.ThoiDiemBatDau), DATEADD(MINUTE, 24, k.ThoiDiemBatDau)
    FROM (VALUES ('C7','BA-C7','BS001','KG-DM-P6'), ('C2','BA-C2','BS001','KG-DM-P2'), ('C3','BA-C3','BS001','KG-DM-T1'),
                 ('C4','BA-C4-V2','BS001','KG-DM-P3'), ('C6','BA-C6','BS003','KG-DM-P5')) v(ma,ba,bs,slot) JOIN dbo.KhungGioKham k ON k.MaKhungGio = v.slot;
    INSERT dbo.ChiTietDonThuoc (MaChiTietDonThuoc, MaDonThuoc, MaThuoc, TenThuocLucKe, HamLuongLucKe, DangBaoCheLucKe, DonViTinhLucKe, LieuDung, DuongDung, HuongDanSuDung, SoLuong, NgayBatDau, NgayKetThuc, SoLanMoiNgay)
    SELECT v.ct, 'DT-' + v.ma, v.t, v.ten, v.hl, v.dang, N'viên', v.lieu, N'Uống', v.hd, v.sl,
           CAST(DATEADD(DAY, v.d0, @today) AS DATE), CAST(DATEADD(DAY, v.d1, @today) AS DATE), v.lan
    FROM (VALUES
      ('CT-DM-C7','C7','T003',N'Viên sắt (minh họa)',   N'60 mg',  N'Viên nén bao phim', N'1 viên', N'Uống sau bữa ăn sáng',          30.0, -30, -1, 1),
      ('CT-DM-C2','C2','T004',N'Acid folic (minh họa)', N'5 mg',   N'Viên nén',          N'1 viên', N'Uống buổi sáng sau ăn',          14.0,  -7, 6, 1),
      ('CT-DM-C3','C3','T003',N'Viên sắt (minh họa)',   N'60 mg',  N'Viên nén bao phim', N'1 viên', N'Uống sau bữa ăn, tránh uống cùng trà', 28.0, 0, 13, 2),
      ('CT-DM-C3B','C3','T005',N'Canxi (minh họa)',     N'500 mg', N'Viên nhai',         N'1 viên', N'Nhai sau bữa tối',                14.0,  0, 13, 1),
      ('CT-DM-C4','C4','T004',N'Acid folic (minh họa)', N'5 mg',   N'Viên nén',          N'1 viên', N'Uống buổi sáng',                  28.0, -10, 17, 1),
      ('CT-DM-C6','C6','T005',N'Canxi (minh họa)',      N'500 mg', N'Viên nhai',         N'1 viên', N'Nhai sau bữa tối',                30.0,  -3, 26, 1)
    ) v(ct,ma,t,ten,hl,dang,lieu,hd,sl,d0,d1,lan);
    INSERT dbo.NhacUongThuoc (MaNhacThuoc, MaChiTietDonThuoc, GioNhac) VALUES
    ('NT-DM-1','CT-DM-C2','08:00'), ('NT-DM-2','CT-DM-C3','08:00'), ('NT-DM-3','CT-DM-C3','20:00'), ('NT-DM-4','CT-DM-C3B','20:00'), ('NT-DM-5','CT-DM-C6','20:00');

    -- tệp kết quả (bệnh nhân xem được / chỉ bác sĩ xem)
    INSERT dbo.TepDinhKem (MaTep, MaBenhAn, TenTep, KhoaLuuTru, KieuNoiDungTep, DungLuongByte, NoiDung, ChoPhepBenhNhanXem, MaNguoiCongBo, ThoiDiemCongBo, MaNguoiTaiLen)
    SELECT 'TP-DM-1', 'BA-C3', N'ket-qua-sieu-am.txt', 'db/TP-DM-1', 'text/plain', DATALENGTH(b.x), b.x, 1, 'BS001', DATEADD(MINUTE, 28, k.ThoiDiemBatDau), 'BS001'
    FROM dbo.KhungGioKham k CROSS APPLY (SELECT CAST('KET QUA SIEU AM (mau)  Tuoi thai 20 tuan 0 ngay. Tim thai 150 lan/phut. Nuoc oi du. Nhau bam thanh sau.' AS VARBINARY(MAX)) x) b WHERE k.MaKhungGio = 'KG-DM-T1';
    INSERT dbo.TepDinhKem (MaTep, MaBenhAn, TenTep, KhoaLuuTru, KieuNoiDungTep, DungLuongByte, NoiDung, ChoPhepBenhNhanXem, MaNguoiTaiLen)
    SELECT 'TP-DM-2', 'BA-C2', N'ghi-chu-noi-bo.txt', 'db/TP-DM-2', 'text/plain', DATALENGTH(b.x), b.x, 0, 'BS001'
    FROM (SELECT CAST('Ghi chu noi bo cua bac si (benh nhan khong xem)' AS VARBINARY(MAX)) x) b;

    -- ---------- 6. Hóa đơn, thanh toán, hoàn phí (BN12, BN13, LT09, LT10, QTV02, QTV09) ----------
    INSERT dbo.HoaDon (MaHoaDon, SoHoaDon, MaLichKham, SoTienPhaiThu, MaNguoiTao, ThoiDiemTao)
    SELECT 'HD-DM-' + RIGHT(l.ma, 2), 'HDDM' + RIGHT(l.ma, 2), l.ma, l.gia, l.doc, DATEADD(MINUTE, 32, k.ThoiDiemBatDau) FROM #lk l JOIN dbo.KhungGioKham k ON k.MaKhungGio = l.slot WHERE l.tt = 'COMPLETED';
    INSERT dbo.ThanhToan (MaThanhToan, MaHoaDon, KenhThanhToan, MaThamChieuCongThanhToan, MaGiaoDichCongThanhToan, KhoaXuLyMotLan, SoTien, TrangThai, MaNguoiThuTien, ThoiDiemTao, ThoiDiemThanhToan)
    SELECT 'TT-DM-' + RIGHT(v.ma, 2), 'HD-DM-' + RIGHT(v.ma, 2), v.kenh, CASE WHEN v.kenh = 'VNPAY_SANDBOX' THEN 'TT-DM-' + RIGHT(v.ma, 2) END,
           CASE WHEN v.kenh = 'VNPAY_SANDBOX' THEN 'SIM1400' + RIGHT(v.ma, 2) END, 'DM-PAY-' + v.ma, h.SoTienPhaiThu, 'SUCCEEDED',
           CASE WHEN v.kenh = 'CASH_SIMULATED' THEN 'LT001' END, DATEADD(MINUTE, 35, k.ThoiDiemBatDau), DATEADD(MINUTE, 36, k.ThoiDiemBatDau)
    FROM (VALUES ('LK-DM-C1','CASH_SIMULATED','KG-DM-P1'), ('LK-DM-C2','VNPAY_SANDBOX','KG-DM-P2'), ('LK-DM-C4','VNPAY_SANDBOX','KG-DM-P3'),
                 ('LK-DM-C5','CASH_SIMULATED','KG-DM-P4'), ('LK-DM-C6','VNPAY_SANDBOX','KG-DM-P5'), ('LK-DM-C7','CASH_SIMULATED','KG-DM-P6')) v(ma,kenh,slot)
    JOIN dbo.HoaDon h ON h.MaHoaDon = 'HD-DM-' + RIGHT(v.ma, 2) JOIN dbo.KhungGioKham k ON k.MaKhungGio = v.slot;
    -- ca hôm nay (C3) chưa thanh toán → thử "Ghi nhận thu tại quầy" (LT09) hoặc thanh toán mô phỏng (BN12)

    INSERT dbo.YeuCauHoanPhi (MaHoanPhi, MaThanhToan, KhoaXuLyMotLan, SoTien, LyDo, TrangThai, MaNguoiYeuCau, ThoiDiemYeuCau, GhiChuKetQua) VALUES
    ('HP-DM-4', 'TT-DM-C4', 'DM-RF-4', 150000, N'Thu phí hai lần cho một buổi khám',        'REQUESTED', 'BN026', DATEADD(HOUR, -20, @now), N'Đã đối chiếu: khớp giao dịch VNPAY, số tiền 300.000 đ'),
    ('HP-DM-5', 'TT-DM-C5', 'DM-RF-5', 100000, N'Bác sĩ miễn một phần phí tư vấn',          'REQUESTED', 'BN027', DATEADD(HOUR, -3, @now),  NULL);
    INSERT dbo.YeuCauHoanPhi (MaHoanPhi, MaThanhToan, KhoaXuLyMotLan, SoTien, LyDo, TrangThai, MaNguoiYeuCau, ThoiDiemYeuCau, MaNguoiXetDuyet, ThoiDiemXetDuyet, GhiChuXetDuyet, GhiChuKetQua)
    VALUES ('HP-DM-6', 'TT-DM-C6', 'DM-RF-6', 100000, N'Dịch vụ siêu âm chỉ thực hiện một phần', 'APPROVED', 'BN029', DATEADD(DAY, -1, @now), 'AD001', DATEADD(HOUR, -8, @now), N'Đồng ý hoàn một phần', N'Đã đối chiếu: khớp giao dịch');
    INSERT dbo.YeuCauHoanPhi (MaHoanPhi, MaThanhToan, KhoaXuLyMotLan, SoTien, LyDo, TrangThai, MaNguoiYeuCau, ThoiDiemYeuCau, MaNguoiXetDuyet, ThoiDiemXetDuyet, GhiChuXetDuyet, MaNguoiXuLy, ThoiDiemHoanTat, MaThamChieuHoanPhi, GhiChuKetQua)
    VALUES ('HP-DM-7', 'TT-DM-C7', 'DM-RF-7', 100000, N'Thu nhầm dịch vụ', 'SUCCEEDED', 'BN025', DATEADD(DAY, -20, @now), 'AD001', DATEADD(DAY, -19, @now), N'Đồng ý', 'LT001', DATEADD(DAY, -19, @now), 'HP-DM-7',
            N'Đã đối chiếu: khớp giao dịch · Đã hoàn (mô phỏng) mã HP-DM-7');

    -- ---------- 7. Sau khám: yêu cầu, trao đổi, việc theo dõi, sàng lọc EPDS (BN11, BN14, BN15, LT11, LT12, BS10–BS12, BS14) ----------
    INSERT dbo.YeuCauSauKham (MaYeuCau, MaHoSoThaiKy, MaBacSiPhuTrach, NhomYeuCau, TieuDeYeuCau, MoTa, TrangThai, HanXuLy, MaNguoiTao, ThoiDiemTao, ThoiDiemGiaiQuyet) VALUES
    ('YC-DM-1', 'HS025', NULL,     N'Thủ tục & lịch hẹn', N'Hỏi giờ làm việc dịp lễ',          N'Phòng khám có làm việc dịp lễ sắp tới không ạ? Em muốn đặt lịch khám.',             'NEW',         DATEADD(HOUR, 2, @now),  'BN025', DATEADD(HOUR, -2, @now), NULL),
    ('YC-DM-2', 'HS025', 'BS001',   N'Kết quả khám',       N'Xin giải thích chỉ số cân nặng thai', N'Cân nặng thai trong lần khám gần nhất có phù hợp với tuổi thai không ạ?',     'IN_PROGRESS', DATEADD(DAY, 1, @now),   'BN025', DATEADD(HOUR, -5, @now), NULL),
    ('YC-DM-3', 'HS027', 'BS001',   N'Thuốc & đơn thuốc',  N'Uống acid folic cùng thuốc khác',     N'Em có được uống acid folic cùng canxi không ạ?',                                     'RESOLVED',    DATEADD(DAY, -1, @now),  'BN026', DATEADD(DAY, -3, @now), DATEADD(DAY, -2, @now)),
    ('YC-DM-4', 'HS028', 'BS002',   N'Triệu chứng',        N'Hay chóng mặt buổi sáng',             N'Mấy ngày nay em hay chóng mặt khi đứng dậy buổi sáng.',                              'NEEDS_INFO',  DATEADD(DAY, 1, @now),   'BN027', DATEADD(DAY, -1, @now), NULL),
    ('YC-DM-5', 'HS027', NULL,      N'Thanh toán',         N'Hướng dẫn thanh toán trong ứng dụng', N'Em thanh toán phí khám bằng cách nào ạ?',                                            'IN_PROGRESS', DATEADD(HOUR, 6, @now),  'BN026', DATEADD(HOUR, -7, @now), NULL);
    INSERT dbo.TinNhanSauKham (MaTinNhan, MaYeuCau, MaNguoiGui, NoiDung, LoaiTinNhan, ThoiDiemTao) VALUES
    ('TN-DM-1',  'YC-DM-1', 'BN025', N'Phòng khám có làm việc dịp lễ sắp tới không ạ? Em muốn đặt lịch khám.',          'QUESTION',     DATEADD(HOUR, -2, @now)),
    ('TN-DM-2',  'YC-DM-2', 'BN025', N'Cân nặng thai trong lần khám gần nhất có phù hợp với tuổi thai không ạ?',        'QUESTION',     DATEADD(HOUR, -5, @now)),
    ('TN-DM-3',  'YC-DM-3', 'BN026', N'Em có được uống acid folic cùng canxi không ạ?',                                   'QUESTION',     DATEADD(DAY, -3, @now)),
    ('TN-DM-4',  'YC-DM-3', 'BS001', N'Có thể uống cùng nhưng nên cách nhau khoảng 2 giờ. Mẹ làm theo đơn thuốc đã kê nhé.', 'REPLY',    DATEADD(DAY, -2, @now)),
    ('TN-DM-5',  'YC-DM-4', 'BN027', N'Mấy ngày nay em hay chóng mặt khi đứng dậy buổi sáng.',                            'QUESTION',     DATEADD(DAY, -1, @now)),
    ('TN-DM-6',  'YC-DM-4', 'BS002', N'Mẹ cho bác sĩ biết huyết áp đo gần nhất và mẹ có ăn sáng đầy đủ không?',          'REQUEST_INFO', DATEADD(HOUR, -20, @now)),
    ('TN-DM-7',  'YC-DM-5', 'BN026', N'Em thanh toán phí khám bằng cách nào ạ?',                                          'QUESTION',     DATEADD(HOUR, -7, @now)),
    ('TN-DM-8',  'YC-DM-5', 'LT001', N'Anh/chị có thể thanh toán trong ứng dụng (mục Thanh toán) hoặc tại quầy lễ tân sau khi bác sĩ hoàn tất ca khám.', 'REPLY', DATEADD(HOUR, -6, @now));

    INSERT dbo.CongViecTheoDoi (MaCongViec, MaHoSoThaiKy, MaBacSiPhuTrach, TieuDe, HuongDanThucHien, HanXuLy, TrangThai, MaNguoiTao, ThoiDiemTao, ThoiDiemBenhNhanBaoHoanTat, MaNguoiXacNhanHoanTat, ThoiDiemHoanTat, GhiChuHoanTat) VALUES
    ('CV-DM-1', 'HS025', 'BS001', N'Gửi kết quả xét nghiệm đường huyết', N'Chụp rõ kết quả xét nghiệm và báo lại khi đã thực hiện xong.', DATEADD(DAY, 3, @now), 'PENDING',          'BS001', DATEADD(DAY, -1, @now), NULL, NULL, NULL, NULL),
    ('CV-DM-2', 'HS027', 'BS001', N'Đo huyết áp tại nhà 3 ngày',         N'Mỗi sáng đo huyết áp và ghi lại số liệu.',                        DATEADD(DAY, 2, @now), 'PATIENT_REPORTED','BS001', DATEADD(DAY, -4, @now), DATEADD(HOUR, -3, @now), NULL, NULL, NULL),
    ('CV-DM-3', 'HS025', 'BS001', N'Đăng ký lớp tiền sản',               N'Đăng ký lớp tiền sản tại phòng khám và báo lại.',                 DATEADD(DAY, -5, @now), 'COMPLETED',       'BS001', DATEADD(DAY, -12, @now), DATEADD(DAY, -8, @now), 'BS001', DATEADD(DAY, -7, @now), N'Đã xác nhận bệnh nhân tham gia lớp');

    INSERT dbo.KetQuaSangLoc (MaKetQua, MaHoSoThaiKy, DiemEPDS, CoDauHieuKhan, CauTraLoi, TrangThai, ThoiDiemLam) VALUES
    ('SL-DM-01', 'HS027', 14, 1, '[1,2,1,2,1,2,2,1,1,1]', 'ALERT', DATEADD(HOUR, -4, @now)),
    ('SL-DM-02', 'HS025',  6, 0, '[1,1,1,0,1,1,0,1,0,0]', 'NEW',   DATEADD(DAY, -2, @now));
    INSERT dbo.KetQuaSangLoc (MaKetQua, MaHoSoThaiKy, DiemEPDS, CoDauHieuKhan, CauTraLoi, TrangThai, ThoiDiemLam, MaBacSiLienHe, ThoiDiemLienHe, GhiNhanLienHe)
    VALUES ('SL-DM-03', 'HS028', 12, 1, '[1,1,2,1,2,1,1,2,1,1]', 'CONTACTED', DATEADD(DAY, -6, @now), 'BS002', DATEADD(DAY, -6, @now), N'Đã gọi điện, hẹn khám sớm và tư vấn tâm lý');

    -- ---------- 8. Thông báo, mã liên kết, nhật ký hoạt động (QTV13) ----------
    INSERT dbo.ThongBao (MaThongBao, MaNguoiDung, LoaiThongBao, TieuDe, NoiDung, MaLichKham, ThoiDiemDuKienGui, ThoiDiemDaGui, ThoiDiemDaDoc, TrangThai, KhoaChongTrung) VALUES
    ('TB-DM-1', 'BN025', 'APPOINTMENT', N'Đặt lịch thành công',       N'Lịch khám sắp tới của bạn đã được xác nhận.',            (SELECT MaLichKham FROM dbo.LichKham WHERE MaLichKham = 'LK-DM-F1'), DATEADD(DAY, -1, @now), DATEADD(DAY, -1, @now), NULL, 'SENT', 'DM-TB-1'),
    ('TB-DM-2', 'BN025', 'MEDICATION',  N'Đến giờ uống thuốc',        N'Uống thuốc theo đơn của bác sĩ.',                        NULL,       DATEADD(HOUR, -1, @now), DATEADD(HOUR, -1, @now), NULL, 'SENT', 'DM-TB-2'),
    ('TB-DM-3', 'BN025', 'PAYMENT',     N'Thanh toán thành công',     N'Đã ghi nhận 300.000 đ cho hóa đơn của bạn.',             NULL,       DATEADD(DAY, -7, @now), DATEADD(DAY, -7, @now), DATEADD(DAY, -7, @now), 'SENT', 'DM-TB-3'),
    ('TB-DM-4', 'BN025', 'FOLLOW_UP',   N'Bác sĩ đã phản hồi',        N'Yêu cầu của bạn đã có phản hồi từ bác sĩ.',               NULL,       DATEADD(HOUR, -3, @now), DATEADD(HOUR, -3, @now), NULL, 'SENT', 'DM-TB-4'),
    ('TB-DM-5', 'BS001', 'FOLLOW_UP',   N'Cảnh báo sàng lọc tinh thần', N'Hồ sơ Nguyễn Thị Mai: câu 10 có điểm. Hãy liên hệ bệnh nhân sớm.', NULL, DATEADD(HOUR, -4, @now), DATEADD(HOUR, -4, @now), NULL, 'SENT', 'DM-TB-5'),
    ('TB-DM-6', 'BN027', 'APPOINTMENT', N'Lịch khám có thay đổi',     N'Phòng khám sẽ liên hệ để thống nhất lịch mới.',          (SELECT MaLichKham FROM dbo.LichKham WHERE MaLichKham = 'LK-DM-F4'), DATEADD(HOUR, -2, @now), DATEADD(HOUR, -2, @now), NULL, 'SENT', 'DM-TB-6');
    INSERT dbo.MaXacThuc (MaXacThuc, MaNguoiDung, LoaiMa, MaBamXacThuc, MaNguoiTao, ThoiDiemTao, ThoiDiemHetHan)
    VALUES ('MX-DM-1', 'BN028', 'LINK', HASHBYTES('SHA2_256', '123456'), 'LT001', @now, DATEADD(DAY, 30, @now));

    INSERT dbo.NhatKyHeThong (MaNhatKy, MaNguoiThucHien, TenDoiTuong, MaDoiTuong, HanhDong, LyDo, DuLieuCu, DuLieuMoi, ThoiDiemTao) VALUES
    ('DM-NK-01', 'AD001', 'NguoiDung',   'BS003',    'CREATE_STAFF',  NULL, NULL, N'{"vai_tro":"DOCTOR"}',                          DATEADD(DAY, -20, @now)),
    ('DM-NK-02', 'AD001', 'NguoiDung',   'LT003',    'LOCK',          N'Tạm khóa trong thời gian nghỉ phép', NULL, N'{"trang_thai":"LOCKED"}', DATEADD(DAY, -2, @now)),
    ('DM-NK-03', 'AD001', 'DichVu',      'DV002',    'UPDATE',        NULL, N'{"don_gia":380000}', N'{"don_gia":400000}',           DATEADD(DAY, -15, @now)),
    ('DM-NK-04', 'AD001', 'PhanCongBacSi','PC004',   'ASSIGN',        N'Hồ sơ cần theo dõi siêu âm', NULL, N'{"bac_si":"BS003","ho_so":"HS030"}', DATEADD(DAY, -100, @now)),
    ('DM-NK-05', 'AD001', 'CauHinhPhongKham','BOOKING_MIN_HOURS','UPDATE', NULL, N'{"gia_tri":"1"}', N'{"gia_tri":"2"}',            DATEADD(DAY, -30, @now)),
    ('DM-NK-06', 'AD001', 'KhungGioKham','KG-DM-LOCK','LOCK',         N'Bác sĩ có việc đột xuất', NULL, N'{"lich_bi_anh_huong":1}', DATEADD(HOUR, -2, @now)),
    ('DM-NK-07', 'BN026', 'YeuCauHoanPhi','HP-DM-4', 'REQUEST',       N'Thu phí hai lần cho một buổi khám', NULL, N'{"so_tien":150000}', DATEADD(HOUR, -20, @now)),
    ('DM-NK-08', 'LT001', 'YeuCauHoanPhi','HP-DM-4', 'RECONCILE',     N'Đã đối chiếu: khớp giao dịch VNPAY', NULL, NULL,          DATEADD(HOUR, -18, @now)),
    ('DM-NK-09', 'AD001', 'YeuCauHoanPhi','HP-DM-6', 'APPROVE',       N'Đồng ý hoàn một phần', NULL, NULL,                          DATEADD(HOUR, -8, @now)),
    ('DM-NK-10', 'LT001', 'YeuCauHoanPhi','HP-DM-7', 'REFUND_DONE',   NULL, NULL, N'{"so_tien":100000,"ma_tham_chieu":"HP-DM-7"}',  DATEADD(DAY, -19, @now)),
    ('DM-NK-11', 'BS001', 'BenhAn',      'BA-C4-V2', 'SIGN_ADJUSTED', N'Bổ sung kết quả xét nghiệm máu', NULL, NULL,                DATEADD(DAY, -10, @now)),
    ('DM-NK-12', 'LT001', 'LichKham',    'LK-DM-N1', 'NO_SHOW',       N'Không liên lạc được', NULL, NULL,                           DATEADD(DAY, -2, @now)),
    ('DM-NK-13', 'BN027', 'LichKham',    'LK-DM-X1', 'CANCEL',        N'Bận việc đột xuất, xin đổi lịch', NULL, NULL,               DATEADD(DAY, -4, @now)),
    ('DM-NK-14', 'BS002', 'KetQuaSangLoc','SL-DM-03','EPDS_CONTACTED',N'Đã gọi điện, hẹn khám sớm', NULL, NULL,                      DATEADD(DAY, -6, @now));

    DROP TABLE #lk; DROP TABLE #sl;
    PRINT N'Đã nạp dữ liệu mẫu cho từng chức năng.';
END
GO

-- =============================================================
-- PHẦN 4 – LỊCH HẸN SIÊU ÂM / XÉT NGHIỆM / TIÊM CHỦNG (BN16, BS05)
-- Chạy lại nhiều lần không lỗi. Ngày hẹn là DATE (giờ VN), nhắc lúc 08:00 trước 1 ngày và đúng ngày hẹn.
-- =============================================================
IF OBJECT_ID('dbo.MocHen') IS NULL
    CREATE TABLE dbo.MocHen (
        MaMoc VARCHAR(50) NOT NULL PRIMARY KEY,
        MaHoSoThaiKy VARCHAR(50) NOT NULL REFERENCES dbo.HoSoThaiKy(MaHoSoThaiKy),
        Loai VARCHAR(20) NOT NULL CHECK (Loai IN ('ULTRASOUND','LAB','VACCINE')),
        TieuDe NVARCHAR(150) NOT NULL,
        NgayHen DATE NOT NULL,
        GhiChu NVARCHAR(500) NULL,
        TrangThai VARCHAR(20) NOT NULL DEFAULT 'PENDING' CHECK (TrangThai IN ('PENDING','DONE','CANCELLED')),
        VaiTroTao VARCHAR(20) NOT NULL CHECK (VaiTroTao IN ('PATIENT','DOCTOR')),
        MaNguoiTao VARCHAR(50) NOT NULL REFERENCES dbo.NguoiDung(MaNguoiDung),
        DaBatNhac BIT NOT NULL DEFAULT 1,
        ThoiDiemTao DATETIME2(0) NOT NULL DEFAULT SYSUTCDATETIME(),
        ThoiDiemHoanTat DATETIME2(0) NULL,
        CHECK (TrangThai <> 'DONE' OR ThoiDiemHoanTat IS NOT NULL)
    );
IF NOT EXISTS (SELECT 1 FROM sys.indexes WHERE name = 'IX_MocHen_HoSo')
    CREATE INDEX IX_MocHen_HoSo ON dbo.MocHen(MaHoSoThaiKy, TrangThai, NgayHen);
IF EXISTS (SELECT 1 FROM sys.database_principals WHERE name = 'antam_app')
    DENY DELETE ON dbo.MocHen TO antam_app;   -- giữ nguyên chính sách: không xóa cứng, chỉ đổi trạng thái
GO

-- Dữ liệu mẫu (ngày tính từ hôm nay)
DECLARE @t DATE = CAST(DATEADD(HOUR, 7, SYSUTCDATETIME()) AS DATE);
DECLARE @bs VARCHAR(50) = (SELECT TOP 1 MaBacSi FROM dbo.PhanCongBacSi WHERE MaHoSoThaiKy = 'HS025' AND ThoiDiemKetThuc IS NULL);
DECLARE @bn25 VARCHAR(50) = 'BN025', @bn26 VARCHAR(50) = 'BN026', @bn27 VARCHAR(50) = 'BN027';
IF @bs IS NULL SET @bs = (SELECT TOP 1 MaBacSi FROM dbo.BacSi ORDER BY MaBacSi);

INSERT dbo.MocHen (MaMoc, MaHoSoThaiKy, Loai, TieuDe, NgayHen, GhiChu, TrangThai, VaiTroTao, MaNguoiTao, ThoiDiemHoanTat)
SELECT v.MaMoc, v.Ho, v.Loai, v.TieuDe, DATEADD(DAY, v.Cong, @t), v.GhiChu, v.TT, v.Vai, v.Ng, CASE WHEN v.TT = 'DONE' THEN SYSUTCDATETIME() END
FROM (VALUES
  ('MH-DM-01', 'HS025', 'ULTRASOUND', N'Siêu âm hình thái học',          9, N'Nhịn ăn nhẹ, mang theo sổ khám thai.', 'PENDING', 'DOCTOR',  @bs),
  ('MH-DM-02', 'HS025', 'LAB',        N'Nghiệm pháp dung nạp đường huyết', 16, N'Nhịn ăn 8 giờ trước khi lấy máu.',   'PENDING', 'DOCTOR',  @bs),
  ('MH-DM-03', 'HS025', 'VACCINE',    N'Tiêm phòng uốn ván (mũi 1)',      23, NULL,                                   'PENDING', 'PATIENT', @bn25),
  ('MH-DM-04', 'HS025', 'ULTRASOUND', N'Siêu âm đo độ mờ da gáy',        -20, N'Kết quả bình thường.',                'DONE',    'DOCTOR',  @bs),
  ('MH-DM-05', 'HS027', 'ULTRASOUND', N'Siêu âm sàng lọc quý I',           3, N'Đến sớm 15 phút để đăng ký.',          'PENDING', 'DOCTOR',  @bs),
  ('MH-DM-06', 'HS027', 'LAB',        N'Xét nghiệm máu tổng quát',         5, NULL,                                   'PENDING', 'PATIENT', @bn26),
  ('MH-DM-07', 'HS028', 'VACCINE',    N'Tiêm phòng cúm mùa',               7, N'Mang theo sổ tiêm chủng.',             'PENDING', 'DOCTOR',  @bs)
) AS v(MaMoc, Ho, Loai, TieuDe, Cong, GhiChu, TT, Vai, Ng)
WHERE NOT EXISTS (SELECT 1 FROM dbo.MocHen m WHERE m.MaMoc = v.MaMoc)
  AND EXISTS (SELECT 1 FROM dbo.HoSoThaiKy h WHERE h.MaHoSoThaiKy = v.Ho);
GO

-- =============================================================
-- PHẦN 5 – CHỈ SỐ THAI KỲ MỞ RỘNG (BS07, BN11)
-- Ngoài cân nặng thai và nhịp tim thai, bác sĩ ghi thêm: cân nặng mẹ, huyết áp, cao tử cung, vòng bụng, đường huyết.
-- Chạy lại nhiều lần không lỗi.
-- =============================================================
IF COL_LENGTH('dbo.ChiSoThaiKy', 'CanNangMeKg') IS NULL
    ALTER TABLE dbo.ChiSoThaiKy ADD
        CanNangMeKg DECIMAL(5,1) NULL,
        HuyetApTamThu INT NULL,
        HuyetApTamTruong INT NULL,
        CaoTuCungCm DECIMAL(4,1) NULL,
        VongBungCm DECIMAL(5,1) NULL,
        DuongHuyetMmol DECIMAL(4,1) NULL;
GO

-- ràng buộc giá trị hợp lý (chỉ tạo một lần)
IF NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE name = 'CK_ChiSo_GiaTriMoRong')
    ALTER TABLE dbo.ChiSoThaiKy ADD CONSTRAINT CK_ChiSo_GiaTriMoRong CHECK (
        (CanNangMeKg IS NULL OR CanNangMeKg BETWEEN 25 AND 250) AND
        (HuyetApTamThu IS NULL OR HuyetApTamThu BETWEEN 60 AND 260) AND
        (HuyetApTamTruong IS NULL OR HuyetApTamTruong BETWEEN 30 AND 160) AND
        ((HuyetApTamThu IS NULL AND HuyetApTamTruong IS NULL) OR (HuyetApTamThu IS NOT NULL AND HuyetApTamTruong IS NOT NULL)) AND
        (CaoTuCungCm IS NULL OR CaoTuCungCm BETWEEN 5 AND 60) AND
        (VongBungCm IS NULL OR VongBungCm BETWEEN 40 AND 200) AND
        (DuongHuyetMmol IS NULL OR DuongHuyetMmol BETWEEN 1 AND 40));
GO

-- trước đây phải có cân nặng thai hoặc nhịp tim; nay chỉ cần có ít nhất MỘT chỉ số bất kỳ
DECLARE @ck SYSNAME = (SELECT TOP 1 cc.name FROM sys.check_constraints cc
                       WHERE cc.parent_object_id = OBJECT_ID('dbo.ChiSoThaiKy') AND cc.definition LIKE '%CanNangThaiUocTinhGram%IS NOT NULL%NhipTimThai%IS NOT NULL%');
IF @ck IS NOT NULL EXEC('ALTER TABLE dbo.ChiSoThaiKy DROP CONSTRAINT ' + @ck);
IF NOT EXISTS (SELECT 1 FROM sys.check_constraints WHERE name = 'CK_ChiSo_CoItNhatMotGiaTri')
    ALTER TABLE dbo.ChiSoThaiKy ADD CONSTRAINT CK_ChiSo_CoItNhatMotGiaTri CHECK (
        CanNangThaiUocTinhGram IS NOT NULL OR NhipTimThai IS NOT NULL OR CanNangMeKg IS NOT NULL OR HuyetApTamThu IS NOT NULL
        OR CaoTuCungCm IS NOT NULL OR VongBungCm IS NOT NULL OR DuongHuyetMmol IS NOT NULL);
GO

-- dữ liệu mẫu: bổ sung các chỉ số mới cho các lần đo đã có của HS025 (chỉ điền khi còn trống)
UPDATE c SET
    CanNangMeKg = COALESCE(c.CanNangMeKg, v.mekg), HuyetApTamThu = COALESCE(c.HuyetApTamThu, v.ts), HuyetApTamTruong = COALESCE(c.HuyetApTamTruong, v.tt),
    CaoTuCungCm = COALESCE(c.CaoTuCungCm, v.ctc), VongBungCm = COALESCE(c.VongBungCm, v.vb), DuongHuyetMmol = COALESCE(c.DuongHuyetMmol, v.dh)
FROM dbo.ChiSoThaiKy c
JOIN (SELECT MaChiSo, ROW_NUMBER() OVER (ORDER BY ThoiDiemDo) AS rn FROM dbo.ChiSoThaiKy WHERE MaHoSoThaiKy = 'HS025' AND DaVoHieu = 0) r ON r.MaChiSo = c.MaChiSo
JOIN (VALUES (1, 54.5, 108, 68, 14.0, 78.0, 4.6), (2, 55.8, 110, 70, 16.0, 81.0, 4.7), (3, 57.0, 112, 72, 18.0, 84.0, 4.8), (4, 58.2, 110, 70, 20.0, 87.0, 4.9))
     v(rn, mekg, ts, tt, ctc, vb, dh) ON v.rn = r.rn
WHERE c.CanNangMeKg IS NULL AND c.HuyetApTamThu IS NULL;
GO


-- =============================================================
-- PHẦN 6 – DỌN DỮ LIỆU THỬ (TÙY CHỌN, ĐANG TẮT)
-- Xóa dữ liệu do bài kiểm thử tự động tạo ra, KHÔNG đụng dữ liệu mẫu.
-- Cách dùng: chép khối bên dưới (bỏ dấu "-- " ở đầu mỗi dòng) vào một tệp riêng rồi chạy bằng tài khoản sa,
-- hoặc dùng "Find & Replace" bỏ "-- " trong khối này. Không chạy cùng lúc với các phần trên.
-- =============================================================
-- -- Dọn dữ liệu do bài kiểm thử tự động tạo ra. KHÔNG đụng dữ liệu mẫu (5 tài khoản, dịch vụ, thuốc, khung giờ 14 ngày, HS025/HS026...).
-- -- Dữ liệu MẪU (cuối ClinicDb_PhuSanTuNhan.sql, mã DM / SL-DM / BN026…) KHÔNG bị xóa.
-- -- Nhận diện dữ liệu thử:
-- --   * lịch có LyDo bắt đầu "UT-"        * hồ sơ có TenHoSo bắt đầu "UT-"
-- --   * bệnh nhân có SĐT bắt đầu "0999"   * khung giờ từ năm 2029 trở đi (bài thử QTV07)
-- -- Chạy bằng tài khoản sa (antam_app bị cấm DELETE trên hầu hết bảng):
-- --   sqlcmd -S localhost -U sa -C -I -f 65001 -d ClinicDb_PhuSanTuNhan -i dev_cleanup_test_data.sql
-- SET NOCOUNT ON;
-- SET QUOTED_IDENTIFIER ON;
--
-- -- ---------- gom mã cần xóa ----------
-- DECLARE @bn TABLE (id VARCHAR(50));                         -- bệnh nhân thử (tạo tại quầy)
-- INSERT @bn SELECT MaNguoiDung FROM dbo.NguoiDung WHERE SoDienThoai LIKE '0999%' AND VaiTro = 'PATIENT';
--
-- DECLARE @hs TABLE (id VARCHAR(50));                         -- hồ sơ thử
-- INSERT @hs SELECT MaHoSoThaiKy FROM dbo.HoSoThaiKy WHERE TenHoSo LIKE 'UT-%' OR MaBenhNhan IN (SELECT id FROM @bn);
--
-- DECLARE @kg TABLE (id VARCHAR(50));                         -- khung giờ thử
-- INSERT @kg SELECT MaKhungGio FROM dbo.KhungGioKham WHERE ThoiDiemBatDau >= '2029-01-01';
--
-- DECLARE @lk TABLE (id VARCHAR(50));                         -- lịch thử
-- INSERT @lk SELECT MaLichKham FROM dbo.LichKham
--  WHERE LyDo LIKE 'UT-%' OR MaHoSoThaiKy IN (SELECT id FROM @hs) OR MaKhungGio IN (SELECT id FROM @kg);
--
-- DECLARE @ba TABLE (id VARCHAR(50));                         -- bệnh án của lịch thử
-- INSERT @ba SELECT MaBenhAn FROM dbo.BenhAn WHERE MaLichKham IN (SELECT id FROM @lk);
--
-- DECLARE @dt TABLE (id VARCHAR(50));                         -- đơn thuốc của bệnh án thử
-- INSERT @dt SELECT MaDonThuoc FROM dbo.DonThuoc WHERE MaBenhAn IN (SELECT id FROM @ba);
--
-- DECLARE @cs TABLE (id VARCHAR(50));                         -- số đo thai kỳ và tệp của bệnh án thử
-- INSERT @cs SELECT MaChiSo FROM dbo.ChiSoThaiKy WHERE MaBenhAn IN (SELECT id FROM @ba)
--  UNION SELECT MaTep FROM dbo.TepDinhKem WHERE MaBenhAn IN (SELECT id FROM @ba);
--
-- DECLARE @hd TABLE (id VARCHAR(50));                         -- lượt chờ của lịch thử
-- INSERT @hd SELECT MaLuotCho FROM dbo.HangDoiKham WHERE MaLichKham IN (SELECT id FROM @lk);
--
-- DECLARE @yc TABLE (id VARCHAR(50));                         -- yêu cầu sau khám thử (GĐ 2)
-- INSERT @yc SELECT MaYeuCau FROM dbo.YeuCauSauKham WHERE TieuDeYeuCau LIKE 'UT-%' OR MaHoSoThaiKy IN (SELECT id FROM @hs) OR MaNguoiTao IN (SELECT id FROM @bn);
--
-- DECLARE @cv TABLE (id VARCHAR(50));                         -- việc theo dõi thử
-- INSERT @cv SELECT MaCongViec FROM dbo.CongViecTheoDoi WHERE TieuDe LIKE 'UT-%' OR MaHoSoThaiKy IN (SELECT id FROM @hs);
--
-- -- ---------- xóa theo thứ tự phụ thuộc (con trước, cha sau) ----------
-- -- GĐ 2: yêu cầu, việc theo dõi, sàng lọc, thanh toán, nhắc thuốc, mẫu phản hồi thử
-- DELETE FROM dbo.TepDinhKem WHERE MaYeuCau IN (SELECT id FROM @yc);
-- DELETE FROM dbo.ThongBao WHERE MaYeuCau IN (SELECT id FROM @yc) OR MaCongViec IN (SELECT id FROM @cv);
-- DELETE FROM dbo.TinNhanSauKham WHERE MaYeuCau IN (SELECT id FROM @yc);
-- DELETE FROM dbo.YeuCauSauKham WHERE MaYeuCau IN (SELECT id FROM @yc);
-- DELETE FROM dbo.CongViecTheoDoi WHERE MaCongViec IN (SELECT id FROM @cv);
-- DELETE FROM dbo.KetQuaSangLoc WHERE MaKetQua NOT LIKE 'SL-DM-%';   -- giữ kết quả sàng lọc của dữ liệu mẫu (SL-DM-…)
-- DELETE FROM dbo.NhacUongThuoc WHERE MaChiTietDonThuoc IN (SELECT MaChiTietDonThuoc FROM dbo.ChiTietDonThuoc WHERE MaDonThuoc IN (SELECT id FROM @dt));
-- DELETE FROM dbo.YeuCauHoanPhi WHERE MaThanhToan IN (SELECT MaThanhToan FROM dbo.ThanhToan WHERE MaHoaDon IN (SELECT MaHoaDon FROM dbo.HoaDon WHERE MaLichKham IN (SELECT id FROM @lk)));
-- DELETE FROM dbo.ThanhToan WHERE MaHoaDon IN (SELECT MaHoaDon FROM dbo.HoaDon WHERE MaLichKham IN (SELECT id FROM @lk));
-- DELETE FROM dbo.MauPhanHoi WHERE Ten LIKE 'UT-%';
-- -- GĐ 3: dịch vụ / thuốc / chuyên khoa / nhân sự thử và các khoản hoàn
-- DELETE FROM dbo.DichVuBacSi WHERE MaDichVu IN (SELECT MaDichVu FROM dbo.DichVu WHERE Ten LIKE 'UT-%');
-- DELETE FROM dbo.DichVu WHERE Ten LIKE 'UT-%';
-- DELETE FROM dbo.Thuoc WHERE Ten LIKE 'UT-%';
-- DELETE FROM dbo.ChuyenKhoa WHERE Ten LIKE 'UT-%';
-- DELETE FROM dbo.ThongBao WHERE MaNguoiDung IN (SELECT MaNguoiDung FROM dbo.NguoiDung WHERE SoDienThoai LIKE '0999%' AND VaiTro <> 'PATIENT');
-- DELETE FROM dbo.NhatKyHeThong WHERE MaNguoiThucHien IN (SELECT MaNguoiDung FROM dbo.NguoiDung WHERE SoDienThoai LIKE '0999%' AND VaiTro <> 'PATIENT');
-- DELETE FROM dbo.BacSi WHERE MaBacSi IN (SELECT MaNguoiDung FROM dbo.NguoiDung WHERE SoDienThoai LIKE '0999%' AND VaiTro = 'DOCTOR');
-- DELETE FROM dbo.NguoiDung WHERE SoDienThoai LIKE '0999%' AND VaiTro <> 'PATIENT';
-- DELETE FROM dbo.ThongBao WHERE KhoaChongTrung LIKE 'EPDS-ALERT-%' OR KhoaChongTrung LIKE 'PAY-%' OR KhoaChongTrung LIKE 'YC-%' OR KhoaChongTrung LIKE 'CV-%' OR KhoaChongTrung LIKE 'RF-%';
--
-- DELETE FROM dbo.ChiTietDonThuoc WHERE MaDonThuoc IN (SELECT id FROM @dt);
-- UPDATE dbo.DonThuoc SET MaDonThuocTruoc = NULL WHERE MaDonThuoc IN (SELECT id FROM @dt);
-- DELETE FROM dbo.DonThuoc WHERE MaDonThuoc IN (SELECT id FROM @dt);
-- DELETE FROM dbo.ChiSoThaiKy WHERE MaBenhAn IN (SELECT id FROM @ba);
-- DELETE FROM dbo.TepDinhKem WHERE MaBenhAn IN (SELECT id FROM @ba);
-- UPDATE dbo.BenhAn SET MaBenhAnTruoc = NULL WHERE MaBenhAn IN (SELECT id FROM @ba);
-- DELETE FROM dbo.BenhAn WHERE MaBenhAn IN (SELECT id FROM @ba);
-- DELETE FROM dbo.HoaDon WHERE MaLichKham IN (SELECT id FROM @lk);
-- DELETE FROM dbo.LienHeLichKham WHERE MaLichKham IN (SELECT id FROM @lk);
-- DELETE FROM dbo.LichSuHangDoi WHERE MaLuotCho IN (SELECT id FROM @hd);
-- DELETE FROM dbo.HangDoiKham WHERE MaLuotCho IN (SELECT id FROM @hd);
-- DELETE FROM dbo.ThongBao WHERE MaLichKham IN (SELECT id FROM @lk) OR KhoaChongTrung LIKE 'UT-%' OR MaNguoiDung IN (SELECT id FROM @bn);
-- DELETE FROM dbo.LichSuLichKham WHERE MaLichKham IN (SELECT id FROM @lk);
-- DELETE FROM dbo.LichKham WHERE MaLichKham IN (SELECT id FROM @lk);
--
-- DELETE FROM dbo.LichSuHoSoThaiKy WHERE MaHoSoThaiKy IN (SELECT id FROM @hs);
-- DELETE FROM dbo.PhanCongBacSi WHERE MaHoSoThaiKy IN (SELECT id FROM @hs);
-- -- phân công do bài thử / thao tác thử tạo thêm (mã PC-…) bị bỏ; phân công mẫu PC001–PC004 được mở lại
-- UPDATE dbo.DeNghiPhanCong SET MaPhanCong = NULL, TrangThai = 'PENDING' WHERE MaPhanCong LIKE 'PC-%' AND MaDeNghi LIKE 'DN-DM-%';
-- DELETE FROM dbo.PhanCongBacSi WHERE MaPhanCong LIKE 'PC-%';
-- UPDATE dbo.PhanCongBacSi SET ThoiDiemKetThuc = NULL WHERE MaPhanCong IN ('PC001','PC002','PC003','PC004');
-- DELETE FROM dbo.HoSoThaiKy WHERE MaHoSoThaiKy IN (SELECT id FROM @hs);
--
-- DELETE FROM dbo.MaXacThuc WHERE MaNguoiDung IN (SELECT id FROM @bn);
-- DELETE FROM dbo.BenhNhan WHERE MaBenhNhan IN (SELECT id FROM @bn);
--
-- -- nhật ký của các đối tượng thử
-- DELETE FROM dbo.NhatKyHeThong
--  WHERE MaNhatKy NOT LIKE 'DM-%' AND (TenDoiTuong IN ('UT_TEST', 'KhungGioKham', 'KetQuaSangLoc', 'YeuCauSauKham', 'CongViecTheoDoi', 'NhacUongThuoc', 'ThanhToan', 'MauPhanHoi', 'TepDinhKem', 'ChiSoThaiKy', 'DichVu', 'Thuoc', 'ChuyenKhoa', 'PhanCongBacSi', 'CauHinhPhongKham', 'NguoiDung', 'DichVuBacSi', 'LienHeLichKham', 'YeuCauHoanPhi')
--     OR MaDoiTuong IN (SELECT id FROM @lk) OR MaDoiTuong IN (SELECT id FROM @ba) OR MaDoiTuong IN (SELECT id FROM @dt)
--     OR MaDoiTuong IN (SELECT id FROM @yc) OR MaDoiTuong IN (SELECT id FROM @cv) OR MaDoiTuong IN (SELECT id FROM @cs) OR MaDoiTuong IN (SELECT id FROM @hd) OR MaDoiTuong IN (SELECT id FROM @hs) OR MaDoiTuong IN (SELECT id FROM @bn)
--     OR MaNguoiThucHien IN (SELECT id FROM @bn));
--
-- DELETE FROM dbo.NguoiDung WHERE MaNguoiDung IN (SELECT id FROM @bn);
-- DELETE FROM dbo.KhungGioKham WHERE MaKhungGio IN (SELECT id FROM @kg);
--
-- IF OBJECT_ID('dbo.MocHen') IS NOT NULL DELETE FROM dbo.MocHen WHERE TieuDe LIKE N'UT-%';   -- lịch hẹn do bài thử tạo
--
-- SELECT 'LichKham=' + CAST((SELECT COUNT(*) FROM dbo.LichKham) AS VARCHAR)
--      + ' HoSo=' + CAST((SELECT COUNT(*) FROM dbo.HoSoThaiKy) AS VARCHAR)
--      + ' NguoiDung=' + CAST((SELECT COUNT(*) FROM dbo.NguoiDung) AS VARCHAR)
--      + ' KhungGio=' + CAST((SELECT COUNT(*) FROM dbo.KhungGioKham) AS VARCHAR)
--      + ' ThongBao=' + CAST((SELECT COUNT(*) FROM dbo.ThongBao) AS VARCHAR)
--      + ' NhatKy=' + CAST((SELECT COUNT(*) FROM dbo.NhatKyHeThong) AS VARCHAR) AS sau_khi_don;
--
