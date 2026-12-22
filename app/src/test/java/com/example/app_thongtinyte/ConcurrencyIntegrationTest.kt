package com.example.app_thongtinyte

import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.repository.BookingResult
import com.example.app_thongtinyte.data.repository.CheckInResult
import com.example.app_thongtinyte.data.repository.KhungGioRepository
import com.example.app_thongtinyte.data.repository.LichKhamRepository
import com.example.app_thongtinyte.data.repository.TiepNhanRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.Timestamp

/**
 * Kiểm thử NHIỀU MÁY DÙNG CÙNG LÚC trên CSDL dùng chung (PostgreSQL / Supabase):
 *  1. Nhiều bệnh nhân (nhiều máy) cùng đặt MỘT khung giờ: đúng một người thành công, những người còn lại nhận "khung giờ vừa có người đặt".
 *  2. Nhiều quầy lễ tân cùng check-in cùng lúc: mỗi lịch được cấp đúng một số thứ tự, các số không trùng, liên tục.
 *
 * Chạy trên CSDL thử (cục bộ), không chạy trên CSDL demo vì bài thử tạo lịch/lượt chờ thử. Cấu hình kết nối: db.properties.
 */
class ConcurrencyIntegrationTest {
    private val lichKham = LichKhamRepository()
    private val tiepNhan = TiepNhanRepository()
    private val khungGio = KhungGioRepository()

    private val patients = listOf("BN025" to "HS025", "BN026" to "HS027", "BN027" to "HS028", "BN029" to "HS030")

    @Test
    fun many_devices_book_the_same_slot_only_one_wins() = runBlocking {
        val now = System.currentTimeMillis()
        val free = khungGio.slots("BS001", now + 3 * 86_400_000L, now + 12 * 86_400_000L).filter { it.available }
        assertTrue("Cần ít nhất 3 khung giờ trống để thử", free.size >= 3)

        for (slot in free.take(3)) {
            val results: List<BookingResult> = coroutineScope {
                patients.map { (pid, hs) ->
                    async(Dispatchers.Default) { lichKham.book(pid, hs, slot.id, "DV001", "UT-concurrent") }
                }.awaitAll()
            }
            val wins = results.filterIsInstance<BookingResult.Success>()
            val taken = results.count { it is BookingResult.SlotTaken }
            assertEquals("Đúng MỘT máy đặt được khung ${slot.id}: $results", 1, wins.size)
            assertEquals("Các máy còn lại phải nhận SlotTaken: $results", patients.size - 1, taken)

            val holding = DbHelper.queryOne(
                "SELECT COUNT(*) FROM dbo.LichKham WHERE MaKhungGio = ? AND ChiemCho = 1", slot.id
            ) { it.getInt(1) }
            assertEquals("DB chỉ được có đúng một lịch đang chiếm khung ${slot.id}", 1, holding)

            // trả chỗ để chạy lại được nhiều lần
            val winnerId = wins.single().appointmentId
            val owner = DbHelper.queryOne(
                "SELECT h.MaBenhNhan FROM dbo.LichKham l JOIN dbo.HoSoThaiKy h ON h.MaHoSoThaiKy = l.MaHoSoThaiKy WHERE l.MaLichKham = ?", winnerId
            ) { it.getString(1) }!!
            lichKham.cancel(owner, winnerId, "UT-concurrent dọn dẹp")
        }
    }

    @Test
    fun many_counters_check_in_at_once_get_distinct_consecutive_numbers() = runBlocking {
        val dayStart = TimeUtil.startOfTodayVn()
        val salt = (System.nanoTime() / 1000) % 100_000
        val ids = (1..4).map { i ->
            val slotId = "KG-UTC-$salt-$i"
            val appId = "LK-UTC-$salt-$i"
            val start = dayStart + (60L + i * 7) * 60_000L + (salt % 50) * 1000L
            DbHelper.execute(
                "INSERT dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao) VALUES (?,?,?,?,?)",
                slotId, "BS002", Timestamp(start), Timestamp(start + 1_800_000L), "AD001"
            )
            DbHelper.execute(
                """INSERT dbo.LichKham (MaLichKham, MaHoSoThaiKy, MaKhungGio, MaBacSi, MaDichVu, LyDo, DonGiaLucDat, TrangThai, ChiemCho, MaNguoiTao)
                   VALUES (?,?,?,?,?,?,?,'BOOKED',1,?)""",
                appId, "HS025", slotId, "BS002", "DV001", "UT-concurrent check-in", 300000, "LT001"
            )
            appId
        }

        // mỗi lịch bị HAI quầy quét cùng lúc + bốn lịch check-in song song
        val results: List<Pair<String, CheckInResult>> = coroutineScope {
            (ids + ids).map { id -> async(Dispatchers.Default) { id to tiepNhan.checkIn("LT001", id) } }.awaitAll()
        }
        results.forEach { (id, r) -> assertTrue("$id: $r", r is CheckInResult.Success || r is CheckInResult.AlreadyCheckedIn) }

        val numbers = ids.map { id ->
            val ok = results.filter { it.first == id }.map { it.second }
            assertEquals("Mỗi lịch chỉ được check-in thành công đúng một lần: $ok", 1, ok.count { it is CheckInResult.Success })
            val nos = ok.map { (it as? CheckInResult.Success)?.queueNo ?: (it as CheckInResult.AlreadyCheckedIn).queueNo }.distinct()
            assertEquals("Hai quầy phải thấy cùng một số thứ tự: $ok", 1, nos.size)
            nos.single()
        }
        assertEquals("Số thứ tự không được trùng: $numbers", 4, numbers.toSet().size)
        assertEquals("Số thứ tự phải liên tục: $numbers", 3, numbers.max() - numbers.min())

        // dọn: đóng các lượt chờ và khóa khung giờ thử để không lẫn vào hàng chờ thật
        ids.forEachIndexed { i, id ->
            DbHelper.execute("UPDATE dbo.HangDoiKham SET TrangThai = 'CANCELLED' WHERE MaLichKham = ?", id)
            DbHelper.execute(
                "UPDATE dbo.LichKham SET TrangThai = 'CANCELLED', ChiemCho = 0, MaNguoiHuy = 'LT001', ThoiDiemHuy = SYSUTCDATETIME(), LyDoHuy = 'UT-concurrent' WHERE MaLichKham = ?", id
            )
            DbHelper.execute("UPDATE dbo.KhungGioKham SET BiKhoa = 1, LyDoKhoa = 'UT-concurrent' WHERE MaKhungGio = ?", "KG-UTC-$salt-${i + 1}")
        }
    }
}
