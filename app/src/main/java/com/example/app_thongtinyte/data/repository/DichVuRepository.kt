package com.example.app_thongtinyte.data.repository

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.data.model.Doctor
import com.example.app_thongtinyte.data.model.Service

/** Chủ sở hữu DichVu / DichVuBacSi. Hiện chỉ đọc (bệnh nhân chọn dịch vụ); QTV05 sẽ thêm ghi ở GĐ 3. */
class DichVuRepository {

    /** Dịch vụ đang hoạt động, theo mã (khám thai → siêu âm → phụ khoa, như Figma). */
    suspend fun listActive(): List<Service> = DbHelper.query(
        """SELECT MaDichVu, Ten, MoTa, DonGia, ThoiLuongPhut FROM dbo.DichVu
           WHERE DangHoatDong = 1 ORDER BY MaDichVu"""
    ) { rs ->
        Service(rs.getString("MaDichVu"), rs.getString("Ten"), rs.getString("MoTa"),
            rs.getBigDecimal("DonGia").toLong(), rs.getInt("ThoiLuongPhut"))
    }

    suspend fun get(id: String): Service? = DbHelper.queryOne(
        "SELECT MaDichVu, Ten, MoTa, DonGia, ThoiLuongPhut FROM dbo.DichVu WHERE MaDichVu = ?", id
    ) { rs ->
        Service(rs.getString("MaDichVu"), rs.getString("Ten"), rs.getString("MoTa"),
            rs.getBigDecimal("DonGia").toLong(), rs.getInt("ThoiLuongPhut"))
    }

    /** Bác sĩ thực hiện dịch vụ (đang hoạt động, tài khoản không bị khóa). */
    suspend fun doctorsFor(serviceId: String): List<Doctor> = DbHelper.query(
        """SELECT b.MaBacSi, n.HoTen, b.ChucDanh, ck.Ten AS ChuyenKhoa, b.PhongKham, b.MoTa
           FROM dbo.DichVuBacSi x
           JOIN dbo.BacSi b ON b.MaBacSi = x.MaBacSi AND b.DangHoatDong = 1
           JOIN dbo.NguoiDung n ON n.MaNguoiDung = b.MaBacSi AND n.TrangThai = 'ACTIVE'
           LEFT JOIN dbo.ChuyenKhoa ck ON ck.MaChuyenKhoa = b.MaChuyenKhoa
           WHERE x.MaDichVu = ? AND x.DangHoatDong = 1
           ORDER BY n.HoTen""",
        serviceId
    ) { rs ->
        Doctor(rs.getString("MaBacSi"), rs.getString("HoTen"), rs.getString("ChucDanh"),
            rs.getString("ChuyenKhoa"), rs.getString("PhongKham"), rs.getString("MoTa"))
    }

    suspend fun getDoctor(id: String): Doctor? = DbHelper.queryOne(
        """SELECT b.MaBacSi, n.HoTen, b.ChucDanh, ck.Ten AS ChuyenKhoa, b.PhongKham, b.MoTa
           FROM dbo.BacSi b JOIN dbo.NguoiDung n ON n.MaNguoiDung = b.MaBacSi
           LEFT JOIN dbo.ChuyenKhoa ck ON ck.MaChuyenKhoa = b.MaChuyenKhoa
           WHERE b.MaBacSi = ?""",
        id
    ) { rs ->
        Doctor(rs.getString("MaBacSi"), rs.getString("HoTen"), rs.getString("ChucDanh"),
            rs.getString("ChuyenKhoa"), rs.getString("PhongKham"), rs.getString("MoTa"))
    }

    /** Mọi bác sĩ đang hoạt động (dùng cho QTV07 chọn bác sĩ lập ca). */
    suspend fun allDoctors(): List<Doctor> = DbHelper.query(
        """SELECT b.MaBacSi, n.HoTen, b.ChucDanh, ck.Ten AS ChuyenKhoa, b.PhongKham, b.MoTa
           FROM dbo.BacSi b JOIN dbo.NguoiDung n ON n.MaNguoiDung = b.MaBacSi AND n.TrangThai = 'ACTIVE'
           LEFT JOIN dbo.ChuyenKhoa ck ON ck.MaChuyenKhoa = b.MaChuyenKhoa
           WHERE b.DangHoatDong = 1 ORDER BY n.HoTen"""
    ) { rs ->
        Doctor(rs.getString("MaBacSi"), rs.getString("HoTen"), rs.getString("ChucDanh"),
            rs.getString("ChuyenKhoa"), rs.getString("PhongKham"), rs.getString("MoTa"))
    }
}
