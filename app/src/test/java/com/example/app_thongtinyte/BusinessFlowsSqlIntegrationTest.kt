package com.example.app_thongtinyte

import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.db.DbHelper
import com.example.app_thongtinyte.core.payment.VnPay
import com.example.app_thongtinyte.core.session.Role
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.RxItem
import com.example.app_thongtinyte.data.repository.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.sql.Timestamp

/**
 * Kiểm thử tích hợp toàn bộ 13 nhóm luồng nghiệp vụ & biên lỗi trực tiếp với SQL Server (ClinicDb_PhuSanTuNhan).
 * Thiết kế tự cô lập (idempotent): có thể chạy lặp lại nhiều lần mà không xung đột dữ liệu.
 * Chạy bằng: ./gradlew.bat :app:testDebugUnitTest --tests "*.BusinessFlowsSqlIntegrationTest"
 */
class BusinessFlowsSqlIntegrationTest {

    private val auth = AuthRepository()
    private val xacThuc = XacThucRepository()
    private val taiKhoan = TaiKhoanRepository()
    private val cauHinh = CauHinhRepository()
    private val dichVu = DichVuRepository()
    private val khungGio = KhungGioRepository()
    private val hoSoBn = HoSoThaiKyRepository()
    private val lichKham = LichKhamRepository()
    private val tiepNhan = TiepNhanRepository()
    private val quay = TiepNhanQuayRepository()
    private val khamBenh = KhamBenhRepository()
    private val benhAn = BenhAnRepository()
    private val chiSo = ChiSoRepository()
    private val donThuoc = DonThuocRepository()
    private val hoSoBs = HoSoBacSiRepository()
    private val ketQuaBn = KetQuaBenhNhanRepository()
    private val theoDoi = TheoDoiRepository()
    private val congViec = CongViecRepository()
    private val mocHen = MocHenRepository()
    private val thanhToan = ThanhToanRepository()
    private val hoanPhi = HoanPhiRepository()
    private val yeuCau = YeuCauRepository()
    private val mauPhanHoi = MauPhanHoiRepository()
    private val lichLamViec = LichLamViecRepository()
    private val lienHe = LienHeRepository()
    private val quanTri = QuanTriRepository()
    private val thongBao = ThongBaoRepository()
    private val nhatKy = NhatKyRepository()

    private val seq = java.util.concurrent.atomic.AtomicInteger(0)

    private fun uniqueSuffix(): String = "${seq.incrementAndGet()}_${System.nanoTime() % 100000}"

    private fun uniquePhone(): String {
        val n = ((System.nanoTime() / 1000 + seq.incrementAndGet() * 7919L) % 899999 + 899999) % 899999 + 100000
        return "0999$n"
    }

    private suspend fun findFreeFutureDay(doctors: List<String>, startMonth: Int): Long {
        var day = DateUtil.epochDay(2029, startMonth, 1)
        repeat(180) {
            if (doctors.all { lichLamViec.slotsOfDay(it, day).isEmpty() }) return day
            day += 1
        }
        error("No free test day found in 2029 for $doctors")
    }

    private suspend fun findFreeSlotStartUtc(doctorId: String, minUtc: Long, maxUtc: Long, stepMs: Long = 10_000L): Long {
        var t = (minUtc / 1000L) * 1000L
        while (t <= maxUtc) {
            val exists = DbHelper.queryOne(
                "SELECT COUNT(*) FROM dbo.KhungGioKham WHERE MaBacSi = ? AND ThoiDiemBatDau = ?",
                doctorId, Timestamp(t)
            ) { it.getInt(1) } ?: 0
            if (exists == 0) return t
            t += stepMs
        }
        error("No free slot start time found for $doctorId between $minUtc and $maxUtc")
    }

    // =========================================================================
    // FLOW 1: SQL Connection, Views & Permission Boundaries (antam_app)
    // =========================================================================
    @Test
    fun flow01_connection_and_permissions() = runBlocking {
        assertTrue("DbHelper.ping() must succeed", DbHelper.ping())

        // Verify views are queryable
        val bal = DbHelper.query("SELECT TOP 5 MaHoaDon, ThuThuan, SoTienConThieu FROM dbo.vw_SoDuHoaDon") { it.getString(1) }
        assertTrue("vw_SoDuHoaDon must return sample invoices", bal.isNotEmpty())
        val moves = hoanPhi.movements(20)
        assertTrue("vw_BienDongThuChi must return sample movements", moves.isNotEmpty())

        // Verify DENY DELETE on business tables (e.g. LichKham, MocHen)
        var deniedLichKham = false
        try {
            DbHelper.execute("DELETE FROM dbo.LichKham WHERE MaLichKham = '__NO_SUCH__'")
        } catch (e: DbException) {
            deniedLichKham = true
        }
        assertTrue("antam_app must be DENIED DELETE on dbo.LichKham", deniedLichKham)

        var deniedMocHen = false
        try {
            DbHelper.execute("DELETE FROM dbo.MocHen WHERE MaMoc = '__NO_SUCH__'")
        } catch (e: DbException) {
            deniedMocHen = true
        }
        assertTrue("antam_app must be DENIED DELETE on dbo.MocHen", deniedMocHen)
    }

    // =========================================================================
    // FLOW 2: Auth, Self-Registration, Password Recovery, Walk-In & Link
    // =========================================================================
    @Test
    fun flow02_auth_register_recover_walkin_link() = runBlocking {
        // Login all 4 sample roles
        assertTrue(auth.login("0905000025", "123456", setOf(Role.PATIENT)) is LoginResult.Success)
        assertTrue(auth.login("0903000001", "123456", setOf(Role.RECEPTION)) is LoginResult.Success)
        assertTrue(auth.login("0902000001", "123456", setOf(Role.DOCTOR)) is LoginResult.Success)
        assertTrue(auth.login("0901234567", "123456", setOf(Role.ADMIN)) is LoginResult.Success)
        // Wrong password / role / inactive walk-in (self-contained locked-account test is also verified below)
        assertTrue(auth.login("0905000025", "wrong", Role.values().toSet()) is LoginResult.WrongCredentials)
        assertTrue(auth.login("0905000025", "123456", setOf(Role.ADMIN)) is LoginResult.WrongRole)
        // Create & lock a dedicated test staff account so test doesn't break if user unlocked sample LT003
        val lockedPhone = uniquePhone()
        val lockedStaff = (quanTri.createStaff("AD001", "RECEPTION", "UT Khoa Test", lockedPhone, null, null) as AdminResult.Done).extra!!.split("|")
        assertTrue(quanTri.setAccountStatus("AD001", lockedStaff[0], true, "UT Khoa kiem thu") is AdminResult.Done)
        assertTrue(auth.login(lockedPhone, lockedStaff[1], Role.values().toSet()) is LoginResult.Locked)
        assertTrue(auth.login("0905000028", "123456", Role.values().toSet()) is LoginResult.WrongCredentials)

        // Self-register flow (BN02)
        val phone1 = uniquePhone()
        val email1 = "ut_$phone1@example.com"
        val step1 = xacThuc.startRegister(email1, "UT Benh Nhan Moi", phone1, "123456")
        assertTrue("startRegister should issue OTP: $step1", step1 is AuthStep.CodeIssued)
        val otp = (step1 as AuthStep.CodeIssued).code
        val badOtp = if (otp == "000000") "111111" else "000000"
        assertTrue("Wrong OTP must fail", xacThuc.verifyRegister(phone1, badOtp) is AuthStep.NotAllowed)
        assertEquals(AuthStep.Done, xacThuc.verifyRegister(phone1, otp))
        assertTrue("Newly registered user must login", auth.login(phone1, "123456", setOf(Role.PATIENT)) is LoginResult.Success)

        // Password recovery flow
        val rec1 = xacThuc.startRecover(email1)
        assertTrue("startRecover should issue OTP: $rec1", rec1 is AuthStep.CodeIssued)
        val recOtp = (rec1 as AuthStep.CodeIssued).code
        assertEquals(AuthStep.Done, xacThuc.finishRecover(email1, recOtp, "654321"))
        assertTrue("Login with new password must succeed", auth.login(phone1, "654321", setOf(Role.PATIENT)) is LoginResult.Success)

        // Walk-in creation + duplicate detection + link code + claimLink
        val phone2 = uniquePhone()
        val w1 = quay.createWalkIn("LT001", "UT Benh Nhan Quay", DateUtil.epochDay(1996, 5, 10), phone2, "Da Nang")
        assertTrue("createWalkIn must succeed: $w1", w1 is WalkInResult.Created)
        val walkIn = (w1 as WalkInResult.Created).patient
        val wDup = quay.createWalkIn("LT001", "UT Benh Nhan Quay 2", null, phone2, null)
        assertTrue("Duplicate phone must return Duplicate: $wDup", wDup is WalkInResult.Duplicate)
        val dups = quay.possibleDuplicates("UT Benh Nhan Quay", DateUtil.epochDay(1996, 5, 10), "0999000000")
        assertTrue("possibleDuplicates by name+DOB must find match", dups.any { it.id == walkIn.id })

        val linkCode = quay.createLinkCode("LT001", walkIn.id)
        assertNotNull("createLinkCode must return 6-digit code", linkCode)
        val linked = xacThuc.claimLink(phone2, linkCode!!, "ut_$phone2@example.com", "123456")
        assertEquals("claimLink must succeed", AuthStep.Done, linked)
        assertTrue("Linked walk-in must login", auth.login(phone2, "123456", setOf(Role.PATIENT)) is LoginResult.Success)
    }

    // =========================================================================
    // FLOW 3 + 4 + 5 + 6 + 7 + 8 + 9 + 10: Full End-to-End Clinical & Billing Lifecycle
    // =========================================================================
    @Test
    fun flow03_to_10_full_clinical_and_billing_lifecycle() = runBlocking {
        val (patientId, profileId) = stepCreatePatientProfileAndAssign()
        stepFutureSlotsBookingRescheduleAndLock(patientId, profileId)
        val todayApptId = stepTodayCheckInExamBenhAnRxAndComplete(patientId, profileId)
        stepPatientResultsTrackingEpdsTaskAndMoc(patientId, profileId)
        stepPaymentRefundAndCloseProfile(patientId, profileId, todayApptId)
    }

    private suspend fun stepCreatePatientProfileAndAssign(): Pair<String, String> {
        val phone = uniquePhone()
        val created = quay.createWalkIn("LT001", "UT Me Bau Full", DateUtil.epochDay(1995, 3, 20), phone, "Da Nang") as WalkInResult.Created
        val patientId = created.patient.id
        val linkCode = quay.createLinkCode("LT001", patientId)!!
        assertEquals(AuthStep.Done, xacThuc.claimLink(phone, linkCode, "ut_$phone@example.com", "123456"))

        val lmp = DateUtil.todayVn() - 140
        val profileId = hoSoBn.create(patientId, "UT-Thai ky 1", lmp, "Chua sinh", "Khong", "Ghi chu UT")
        assertEquals(1, hoSoBn.listForPatient(patientId).size)

        // One-active-pregnancy rule must block 2nd active profile
        var blockedSecondProfile = false
        try {
            hoSoBn.create(patientId, "UT-Thai ky 2", lmp, null, null, null)
        } catch (e: DbException) {
            blockedSecondProfile = e.userMessage == HoSoThaiKyRepository.ACTIVE_EXISTS_MESSAGE
        }
        assertTrue("Second active profile must be blocked", blockedSecondProfile)

        // Doctor access before assignment must be Denied
        assertEquals(ProfileAccess.Denied, hoSoBs.open("BS001", profileId))

        // Admin assigns BS001, then reassigns BS002, then back to BS001 -> tests QuanTriRepository.assign UTC bug!
        val assign1 = quanTri.assign("AD001", profileId, "BS001", "UT Phan cong lan 1")
        assertTrue("First assign must succeed: $assign1", assign1 is AdminResult.Done)
        // Verify ThoiDiemBatDau is stored in true UTC (within 60s of now, NOT shifted -7 hours!)
        val assignedAtUtc = DbHelper.queryOne(
            "SELECT TOP 1 CAST(EXTRACT(EPOCH FROM (SYSUTCDATETIME() - ThoiDiemBatDau)) AS INT) FROM dbo.PhanCongBacSi WHERE MaHoSoThaiKy = ? AND ThoiDiemKetThuc IS NULL", profileId
        ) { it.getInt(1) }!!
        assertTrue("PhanCongBacSi.ThoiDiemBatDau must be accurate UTC (drift was ${assignedAtUtc}s)", kotlin.math.abs(assignedAtUtc) < 60)
        Thread.sleep(1100) // > 1 second for DATETIME2(0) precision
        val assign2 = quanTri.assign("AD001", profileId, "BS002", "UT Doi bac si lan 2")
        assertTrue("Reassign within 7h must succeed (tests UTC timestamp bug!): $assign2", assign2 is AdminResult.Done)
        Thread.sleep(1100)
        val assign3 = quanTri.assign("AD001", profileId, "BS001", "UT Phan cong lai BS001")
        assertTrue("Third assign back to BS001 must succeed: $assign3", assign3 is AdminResult.Done)

        // Doctor BS001 now has Allowed access & confirms gestation
        assertTrue(hoSoBs.open("BS001", profileId) is ProfileAccess.Allowed)
        assertEquals(ProfileAccess.Denied, hoSoBs.open("BS002", profileId))
        assertEquals(ChangeResult.Success, hoSoBs.confirmGestation("BS001", profileId, lmp, null, "Sieu am tuan 12", "UT Xac nhan tuoi thai"))
        return patientId to profileId
    }

    private suspend fun stepFutureSlotsBookingRescheduleAndLock(patientId: String, profileId: String) {
        val futureDay = findFreeFutureDay(listOf("BS001"), startMonth = 6)
        val gen = lichLamViec.generate("AD001", "BS001", futureDay, 8 * 60, 10 * 60, 30)
        assertTrue("Generate slots must succeed: $gen", gen is GenerateResult.Done && gen.created == 4)
        val futureSlots = lichLamViec.slotsOfDay("BS001", futureDay)
        assertEquals(4, futureSlots.size)

        val book1 = lichKham.book(patientId, profileId, futureSlots[0].id, "DV001", "UT-Kham dinh ky")
        assertTrue("Booking must succeed: $book1", book1 is BookingResult.Success)
        val apptId1 = (book1 as BookingResult.Success).appointmentId
        val qrHex1 = book1.qrToken

        // Double-booking same slot must return SlotTaken
        assertEquals(BookingResult.SlotTaken, lichKham.book("BN025", "HS025", futureSlots[0].id, "DV001", "UT-Trung"))

        // Patient reschedule to slot[1]
        assertEquals(ChangeResult.Success, lichKham.reschedule(patientId, apptId1, futureSlots[1].id))

        // Reception finds appointment by QR hex & short code
        assertEquals(1, tiepNhan.findByCode(qrHex1).size)
        assertEquals(1, tiepNhan.findByCode("LK" + apptId1.takeLast(5)).size)

        // Reception reschedule to slot[2] + support note
        assertEquals(ChangeResult.Success, quay.reschedule("LT001", apptId1, futureSlots[2].id, "UT Benh nhan doi gio"))
        assertEquals(ChangeResult.Success, quay.addSupportNote("LT001", apptId1, "UT Da xac nhan qua dien thoai"))

        // Lock slot[2] (has booked appointment) -> creates LienHeLichKham + ThongBao
        val lock1 = lichLamViec.lock("AD001", futureSlots[2].id, "UT Bac si ban hop")
        assertTrue("Locking booked slot must report 1 affected: $lock1", lock1 is LockResult.Done && lock1.affected.size == 1)
        val contacts = lienHe.list(onlyPending = true).filter { it.appointmentId == apptId1 }
        assertEquals(1, contacts.size)
        assertEquals(ChangeResult.Success, lienHe.complete("LT001", contacts[0].id, "PHONE", "UT Da goi doi lich"))

        // Reschedule apptId1 to slot[3], then lock slot[3] TOO -> tests duplicate ThongBao dedupKey bug!
        assertEquals(ChangeResult.Success, quay.reschedule("LT001", apptId1, futureSlots[3].id, "UT Doi sang khung 3"))
        val lock2 = lichLamViec.lock("AD001", futureSlots[3].id, "UT Khoa tiep khung 3")
        assertTrue("Locking 2nd slot for same appointment must succeed (tests dedupKey bug!): $lock2", lock2 is LockResult.Done && lock2.affected.size == 1)

        // Patient cancels future appointment -> releases slot
        assertEquals(ChangeResult.Success, lichKham.cancel(patientId, apptId1, "UT Huy lich thu"))
    }

    private suspend fun stepTodayCheckInExamBenhAnRxAndComplete(patientId: String, profileId: String): String {
        val today = DateUtil.todayVn()
        val nowVnMin = ((System.currentTimeMillis() + 7 * 3_600_000L) % 86_400_000L / 60_000L).toInt()
        val existingTodayStarts = lichLamViec.slotsOfDay("BS001", today).map { it.startUtc }.toSet()
        var candidateMin = ((nowVnMin + 130) / 10) * 10
        while (candidateMin <= 23 * 60 + 20) {
            val candUtc = TimeUtil.startOfTodayVn() + candidateMin * 60_000L
            // khung mới dài 30 phút: không được chồng lên khung đã có (kể cả khung do lần chạy thử trước để lại)
            if (existingTodayStarts.none { kotlin.math.abs(it - candUtc) < 30 * 60_000L }) break
            candidateMin += 1
        }
        val useSlotStartUtc: Long
        val todaySlotId: String
        if (candidateMin <= 23 * 60 + 20) {
            val gToday = lichLamViec.generate("AD001", "BS001", today, candidateMin, candidateMin + 30, 30)
            assertTrue("Generate today slot: $gToday", gToday is GenerateResult.Done && gToday.created == 1)
            val expectedUtc = TimeUtil.startOfTodayVn() + candidateMin * 60_000L
            val s = lichLamViec.slotsOfDay("BS001", today).first { it.startUtc == expectedUtc }
            todaySlotId = s.id; useSlotStartUtc = s.startUtc
        } else {
            todaySlotId = "KG-UT-TODAY-" + uniqueSuffix()
            val baseLate = TimeUtil.startOfTodayVn() + 23 * 3_600_000L
            useSlotStartUtc = findFreeSlotStartUtc("BS001", baseLate, baseLate + 29 * 60_000L)
            DbHelper.execute(
                "INSERT dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao) VALUES (?,?,?,?,?)",
                todaySlotId, "BS001", Timestamp(useSlotStartUtc), Timestamp(useSlotStartUtc + 30 * 60_000L), "AD001"
            )
        }

        val rules = cauHinh.bookingRules()
        val todayApptId: String = if (useSlotStartUtc >= System.currentTimeMillis() + rules.minBookingHours * 3_600_000L) {
            (lichKham.book(patientId, profileId, todaySlotId, "DV001", "UT-Kham hom nay", actorId = "LT001", channel = "COUNTER") as BookingResult.Success).appointmentId
        } else {
            val id = "LK-UT-" + uniqueSuffix()
            DbHelper.execute(
                "INSERT dbo.LichKham (MaLichKham, MaHoSoThaiKy, MaKhungGio, MaBacSi, MaDichVu, LyDo, DonGiaLucDat, TrangThai, ChiemCho, MaNguoiTao, KenhDat) VALUES (?,?,?,?,?,?,300000,'BOOKED',1,'LT001','COUNTER')",
                id, profileId, todaySlotId, "BS001", "DV001", "UT-Kham hom nay"
            )
            id
        }

        // Check-in + idempotent re-scan + priority reorder
        val ci1 = tiepNhan.checkIn("LT001", todayApptId)
        assertTrue("Check-in must succeed: $ci1", ci1 is CheckInResult.Success)
        val queueNo = (ci1 as CheckInResult.Success).queueNo
        val ci2 = tiepNhan.checkIn("LT001", todayApptId)
        assertEquals("Re-scan must return AlreadyCheckedIn with same queueNo", CheckInResult.AlreadyCheckedIn(queueNo), ci2)

        val qEntry = tiepNhan.queue().first { it.appointmentId == todayApptId }
        assertEquals(ChangeResult.Success, tiepNhan.setPriority("LT001", qEntry.id, 1, "UT Me bau met"))

        // Doctor starts exam
        assertEquals(StartResult.Started, khamBenh.startExam("BS001", todayApptId))
        assertEquals(StartResult.Resumed, khamBenh.startExam("BS001", todayApptId))

        // Doctor saves draft BenhAn -> tries signing without conclusion (blocked) -> saves with conclusion -> signs v1
        assertTrue(benhAn.saveDraft("BS001", todayApptId, "UT Trieu chung", "UT Kham binh thuong", "", "UT Nghi ngoi", null) is RecordResult.Saved)
        assertTrue("Sign without conclusion must fail", benhAn.sign("BS001", todayApptId) is RecordResult.NotAllowed)
        assertTrue(benhAn.saveDraft("BS001", todayApptId, "UT Trieu chung", "UT Kham binh thuong", "UT Thai binh thuong", "UT Nghi ngoi", today + 14) is RecordResult.Saved)
        assertTrue("Sign v1 must succeed", benhAn.sign("BS001", todayApptId) is RecordResult.Saved)

        // Doctor starts BenhAn adjustment v2 (DRAFT) -> completeExam MUST block while BenhAn v2 is still DRAFT!
        assertTrue(benhAn.startAdjustment("BS001", todayApptId, "UT Bo sung ket qua") is RecordResult.Saved)
        assertTrue("Complete with draft BenhAn adjustment should be blocked!", khamBenh.completeExam("BS001", todayApptId) is CompleteResult.NotAllowed)
        assertTrue(benhAn.saveDraft("BS001", todayApptId, "UT Trieu chung", "UT Kham + XN mau", "UT Thai binh thuong v2", "UT Nghi ngoi", today + 14) is RecordResult.Saved)
        assertTrue("Sign v2 must succeed", benhAn.sign("BS001", todayApptId) is RecordResult.Saved)
        assertEquals(2, benhAn.versions("BS001", todayApptId).size)

        // Metrics (with extended fields) + File attachment & visibility toggle
        val met = chiSo.addMetric(
            "BS001", todayApptId, System.currentTimeMillis(), 140, 310.0, 150, "UT Sieu am",
            MetricExtra(motherKg = 56.5, systolic = 112, diastolic = 72, fundalCm = 19.5, bellyCm = 85.0, glucose = 4.8)
        )
        assertTrue("addMetric with extended fields must succeed: $met", met is MetricResult.Saved)
        val fileBytes = "UT Ket qua sieu am".toByteArray()
        val fRes = chiSo.attach("BS001", todayApptId, "ut-sieu-am.txt", "text/plain", fileBytes, patientCanView = false)
        assertTrue("attach file must succeed: $fRes", fRes is FileResult.Saved)
        val fileId = (fRes as FileResult.Saved).file.id
        assertNull("Unpublished file must NOT be downloadable by patient", ketQuaBn.fileBytes(patientId, fileId))
        assertEquals(ChangeResult.Success, chiSo.setPatientVisibility("BS001", fileId, visible = true))
        assertArrayEquals("Published file must be downloadable by patient", fileBytes, ketQuaBn.fileBytes(patientId, fileId))

        // Prescription: create draft -> DISCARD DRAFT (empty list) -> verify completeExam is NOT stuck!
        val meds = donThuoc.medicines()
        assertTrue(meds.isNotEmpty())
        val m0 = meds.first()
        val rxItem1 = RxItem(m0.id, m0.name, m0.strength, m0.form, m0.unit, "1 vien", "Uong", "Sau an sang", 14.0, today, today + 13, 2)
        assertTrue(donThuoc.saveDraft("BS001", todayApptId, listOf(rxItem1)) is RxResult.Saved)
        assertTrue("Complete with draft Rx must be blocked", khamBenh.completeExam("BS001", todayApptId) is CompleteResult.NotAllowed)
        val discarded = donThuoc.saveDraft("BS001", todayApptId, emptyList())
        assertTrue("Discarding draft Rx must succeed: $discarded", discarded is RxResult.Saved)
        val chkAfterDiscard = khamBenh.completionCheck("BS001", todayApptId)!!
        assertFalse("After discarding draft Rx, draftPrescription MUST be false (tests deadlock bug!)", chkAfterDiscard.draftPrescription)

        // Create real Rx -> issue v1 -> adjust -> issue v2
        assertTrue(donThuoc.saveDraft("BS001", todayApptId, listOf(rxItem1)) is RxResult.Saved)
        assertTrue(donThuoc.issue("BS001", todayApptId) is RxResult.Saved)
        assertTrue(donThuoc.startAdjustment("BS001", todayApptId, "UT Tang lieu") is RxResult.Saved)
        assertTrue(donThuoc.saveDraft("BS001", todayApptId, listOf(rxItem1.copy(dose = "2 vien"))) is RxResult.Saved)
        assertTrue(donThuoc.issue("BS001", todayApptId) is RxResult.Saved)
        assertTrue(donThuoc.versions("BS001", todayApptId).size >= 2)

        // Complete exam -> generates invoice + notifications + preserves priority in LichSuHangDoi
        val comp = khamBenh.completeExam("BS001", todayApptId)
        assertTrue("completeExam must succeed: $comp", comp is CompleteResult.Done)
        val doneHistPriority = DbHelper.queryOne(
            "SELECT TOP 1 MucUuTienCu FROM dbo.LichSuHangDoi WHERE MaLuotCho = ? AND TrangThaiMoi = 'DONE' ORDER BY ThoiDiemThayDoi DESC", qEntry.id
        ) { it.getInt(1) }
        assertEquals("LichSuHangDoi on DONE must preserve queue priority", 1, doneHistPriority)
        return todayApptId
    }

    private suspend fun stepPatientResultsTrackingEpdsTaskAndMoc(patientId: String, profileId: String) {
        val today = DateUtil.todayVn()
        val pResults = ketQuaBn.results(patientId, profileId)
        assertEquals(1, pResults.results.size)
        assertEquals(1, pResults.results[0].files.size)

        val pRxs = ketQuaBn.prescriptions(patientId, profileId)
        assertEquals(1, pRxs.size)
        val rxItemId = pRxs[0].items[0].itemId
        assertEquals(ChangeResult.Success, ketQuaBn.setReminders(patientId, rxItemId, listOf("08:00", "20:00")))
        assertEquals(listOf("08:00", "20:00"), ketQuaBn.prescriptions(patientId, profileId)[0].items[0].reminders)
        assertEquals(ChangeResult.Success, ketQuaBn.setReminders(patientId, rxItemId, emptyList()))

        val pMetrics = theoDoi.metrics(patientId, profileId)
        assertEquals(1, pMetrics.size)
        assertEquals(56.5, pMetrics[0].motherKg!!, 0.01)

        // EPDS urgent alert -> Doctor BS001 sees & marks contacted
        val epds = theoDoi.saveEpds(patientId, profileId, listOf(1, 2, 1, 2, 1, 2, 2, 1, 1, 2))
        assertNotNull(epds); assertTrue(epds!!.urgent)
        assertTrue(theoDoi.epdsForDoctor("BS001").any { it.id == epds.id && it.status == "ALERT" })
        assertEquals(ChangeResult.Success, theoDoi.markContacted("BS001", epds.id, "UT Da goi dien ho tro"))

        // CareTask lifecycle: doctor creates -> patient reports -> doctor requests more -> patient reports -> doctor confirms
        val dueFuture = System.currentTimeMillis() + 3 * 86_400_000L
        val tCreated = congViec.save("BS001", profileId, null, "UT-Do huyet ap", "UT Do moi sang", dueFuture) as TaskResult.Done
        assertTrue(congViec.report(patientId, tCreated.task.id) is TaskResult.Done)
        assertTrue(congViec.requestMore("BS001", tCreated.task.id, "UT Bo sung them 2 ngay") is TaskResult.Done)
        assertTrue(congViec.report(patientId, tCreated.task.id) is TaskResult.Done)
        assertTrue(congViec.confirm("BS001", tCreated.task.id, "UT Da kiem tra dat") is TaskResult.Done)

        // MocHen lifecycle: doctor adds -> patient toggles reminder -> marks DONE
        val mocAdded = mocHen.add("BS001", MocHenRepository.Role.DOCTOR, profileId, MocKind.ULTRASOUND, "UT-Sieu am 4D", today + 5, "UT Nho an sang") as MocResult.Done
        assertTrue(mocHen.setReminder(patientId, MocHenRepository.Role.PATIENT, mocAdded.moc.id, false))
        assertTrue(mocHen.setStatus(patientId, MocHenRepository.Role.PATIENT, mocAdded.moc.id, "DONE") is MocResult.Done)
    }

    private suspend fun stepPaymentRefundAndCloseProfile(patientId: String, profileId: String, todayApptId: String) {
        val inv = thanhToan.forAppointment(todayApptId)!!
        assertFalse(inv.paid)
        val start1 = thanhToan.startVnPay(patientId, inv.id) as PayStart.Ready
        val start2 = thanhToan.startVnPay(patientId, inv.id) as PayStart.Ready
        assertEquals("startVnPay must reuse same PENDING txn", start1.txn.id, start2.txn.id)

        val cfg = thanhToan.vnPayConfig()
        val baseParams = mapOf(
            "vnp_TmnCode" to cfg.tmnCode, "vnp_TxnRef" to start1.txn.id,
            "vnp_Amount" to (inv.amount * 100).toString(), "vnp_ResponseCode" to "00",
            "vnp_TransactionStatus" to "00", "vnp_TransactionNo" to "UTSIM" + (System.nanoTime() % 9999999)
        )
        assertTrue(thanhToan.handleVnPayReturn(patientId, baseParams + ("vnp_SecureHash" to "deadbeef")) is PayOutcome.Rejected)
        val wrongAmt = baseParams + ("vnp_Amount" to "100")
        assertTrue(thanhToan.handleVnPayReturn(patientId, wrongAmt + ("vnp_SecureHash" to VnPay.sign(cfg, wrongAmt))) is PayOutcome.Rejected)
        val signedParams = baseParams + ("vnp_SecureHash" to VnPay.sign(cfg, baseParams))
        assertTrue("Valid VNPAY return must succeed", thanhToan.handleVnPayReturn(patientId, signedParams) is PayOutcome.Paid)
        assertEquals(PayOutcome.AlreadyProcessed, thanhToan.handleVnPayReturn(patientId, signedParams))
        assertEquals(PayOutcome.AlreadyProcessed, thanhToan.recordCash("LT001", inv.id))

        // Refund 4-step workflow (BN13 -> LT10 reconcile -> QTV09 approve -> LT10 execute)
        val refundable = hoanPhi.refundableForApp(patientId, 7)
        assertTrue("Paid VNPAY within 7 days must appear in refundableForApp", refundable.any { it.paymentId == start1.txn.id })
        val reqRes = hoanPhi.requestFull(patientId, start1.txn.id, "UT Xin hoan phi thu", 7)
        assertTrue("requestFull must succeed: $reqRes", reqRes is HoanPhiRepository.Result.Done)
        val refundId = (reqRes as HoanPhiRepository.Result.Done).id

        assertTrue("Approve before reconcile must fail", hoanPhi.approve("AD001", refundId, "OK") is HoanPhiRepository.Result.NotAllowed)
        assertTrue(hoanPhi.reconcile("LT001", refundId, "UT Khop giao dich VNPAY") is HoanPhiRepository.Result.Done)
        assertTrue(hoanPhi.approve("AD001", refundId, "UT Dong y hoan") is HoanPhiRepository.Result.Done)
        assertTrue(hoanPhi.execute("LT001", refundId, "") is HoanPhiRepository.Result.Done)
        assertTrue(thanhToan.forAppointment(todayApptId)!!.refunded)

        // Close pregnancy profile (no active appointments left) -> patient can create a new one!
        assertEquals(ChangeResult.Success, hoSoBs.closeProfile("BS001", profileId, "UT Da sinh em be khoe manh"))
        val newProfileId = hoSoBn.create(patientId, "UT-Thai ky 2", DateUtil.todayVn() - 30, null, null, null)
        assertNotEquals(profileId, newProfileId)
    }

    // =========================================================================
    // FLOW 11: Post-Visit Tickets & Privacy Boundary (BN14/15, LT11/12, BS11/12)
    // =========================================================================
    @Test
    fun flow11_post_visit_tickets_and_privacy() = runBlocking {
        // Patient BN025 (HS025, assigned BS001) creates ticket
        val created = yeuCau.create("BN025", "HS025", "Kết quả khám", "UT-Hoi ket qua", "UT Noi dung chi tiet chuyen mon") as TicketResult.Done
        val ticketId = created.id

        // Reception inbox hides description (MoTa = "")
        val inboxItem = yeuCau.inbox().first { it.id == ticketId }
        assertEquals("Reception inbox must not leak MoTa", "", inboxItem.description)

        // Before routing, reception can read intake & reply admin / request info
        val intakeBefore = yeuCau.intake(ticketId)!!
        assertEquals(1, intakeBefore.messages.size)
        assertTrue(yeuCau.replyAdmin("LT001", ticketId, "UT Le tan tiep nhan") is TicketResult.Done)
        assertTrue(yeuCau.requestInfo("LT001", ticketId, "UT Xin bo sung ngay kham", asDoctor = false) is TicketResult.Done)
        assertTrue(yeuCau.supplement("BN025", ticketId, "UT Kham ngay hom qua") is TicketResult.Done)

        // Route to doctor BS001
        assertTrue(yeuCau.routeToDoctor("LT001", ticketId) is TicketResult.Done)

        // AFTER routing: Reception CANNOT see description/messages AND CANNOT reply!
        val intakeAfter = yeuCau.intake(ticketId)!!
        assertEquals("", intakeAfter.ticket.description)
        assertTrue("Reception must see 0 messages after routing", intakeAfter.messages.isEmpty())
        assertTrue("Reception reply after routing must be blocked", yeuCau.replyAdmin("LT001", ticketId, "UT Thu tra loi") is TicketResult.NotAllowed)

        // Unassigned doctor BS002 CANNOT open or reply
        assertNull(yeuCau.threadForDoctor("BS002", ticketId))
        assertTrue(yeuCau.replyAsDoctor("BS002", ticketId, "UT BS khac") is TicketResult.NotAllowed)

        // Assigned doctor BS001 reads, requests info, replies -> RESOLVED
        assertNotNull(yeuCau.threadForDoctor("BS001", ticketId))
        assertTrue(yeuCau.requestInfo("BS001", ticketId, "UT Me do them huyet ap nhe", asDoctor = true) is TicketResult.Done)
        assertTrue(yeuCau.replyAsDoctor("BS001", ticketId, "UT Chi so binh thuong") is TicketResult.Done)
        assertEquals("RESOLVED", yeuCau.threadForPatient("BN025", ticketId)!!.ticket.status)
    }

    // =========================================================================
    // FLOW 12: Admin CRUD (Staff, Services, Catalog, Templates, Rules, Audit, Overview)
    // =========================================================================
    @Test
    fun flow12_admin_crud_and_overview() = runBlocking {
        // Staff: create doctor -> lock -> verify cannot be assigned/scheduled -> unlock -> reset password
        val docPhone = uniquePhone()
        val staffRes = quanTri.createStaff("AD001", "DOCTOR", "UT Bac Si Moi", docPhone, "ut_$docPhone@antam.vn", "CK01")
        assertTrue("createStaff must succeed: $staffRes", staffRes is AdminResult.Done)
        val (docId, tempPw) = (staffRes as AdminResult.Done).extra!!.split("|")
        assertTrue("New staff must login with temp password", auth.login(docPhone, tempPw, setOf(Role.DOCTOR)) is LoginResult.Success)
        assertTrue("Cannot self-lock admin", quanTri.setAccountStatus("AD001", "AD001", true, "UT") is AdminResult.NotAllowed)
        assertTrue(quanTri.setAccountStatus("AD001", docId, true, "UT Nghi phep") is AdminResult.Done)
        assertTrue("Locked staff login must return Locked", auth.login(docPhone, tempPw, setOf(Role.DOCTOR)) is LoginResult.Locked)
        // Verify locked doctor cannot be assigned or have shifts generated!
        val lockAssign = quanTri.assign("AD001", "HS029", docId, "UT Thu gan BS bi khoa")
        assertTrue("Locked doctor must NOT be assignable (tests locked doctor bug!): $lockAssign", lockAssign is AdminResult.NotAllowed)
        val lockGen = lichLamViec.generate("AD001", docId, DateUtil.epochDay(2029, 7, 1), 8 * 60, 9 * 60, 30)
        assertTrue("Locked doctor must NOT get shifts generated: $lockGen", lockGen is GenerateResult.NotAllowed)

        assertTrue(quanTri.setAccountStatus("AD001", docId, false, null) is AdminResult.Done)
        val resetRes = quanTri.resetPassword("AD001", docId) as AdminResult.Done
        assertTrue("Login with reset password must succeed", auth.login(docPhone, resetRes.extra!!, setOf(Role.DOCTOR)) is LoginResult.Success)

        // Services CRUD + doctor link
        val svcName = "UT-Dich vu " + (System.nanoTime() % 100000)
        assertTrue("saveService(null) must succeed", quanTri.saveService("AD001", null, svcName, "Mo ta UT", 350000, 30) is AdminResult.Done)
        val svc = quanTri.services().first { it.name == svcName }
        assertTrue("Duplicate service name must fail", quanTri.saveService("AD001", null, svcName, null, 350000, 30) is AdminResult.NotAllowed)
        assertTrue("saveService(edit) must succeed", quanTri.saveService("AD001", svc.id, svcName, "Mo ta sua", 380000, 30) is AdminResult.Done)
        assertTrue(quanTri.setDoctorLink("AD001", svc.id, "BS001", true) is AdminResult.Done)
        assertTrue(quanTri.setServiceActive("AD001", svc.id, false) is AdminResult.Done)

        // Medicine & Specialty CRUD
        val medName = "UT-Thuoc " + (System.nanoTime() % 100000)
        assertTrue(quanTri.saveMedicine("AD001", null, medName, "Hoat chat UT", "100 mg", "Vien", "vien") is AdminResult.Done)
        val med = quanTri.medicines().first { it.name == medName }
        assertTrue(quanTri.setMedicineActive("AD001", med.id, false) is AdminResult.Done)

        val spName = "UT-Chuyen khoa " + (System.nanoTime() % 100000)
        assertTrue(quanTri.saveSpecialty("AD001", null, spName) is AdminResult.Done)
        val sp = quanTri.specialties().first { it.name == spName }
        assertTrue(quanTri.setSpecialtyActive("AD001", sp.id, false) is AdminResult.Done)

        // Reply templates CRUD
        val tplName = "UT-Mau " + (System.nanoTime() % 100000)
        assertEquals(ChangeResult.Success, mauPhanHoi.save("AD001", null, tplName, "Lịch hẹn", "Noi dung mau UT"))
        val tpl = mauPhanHoi.all().first { it.name == tplName }
        assertEquals(ChangeResult.Success, mauPhanHoi.setActive("AD001", tpl.id, false))

        // Rules read & validation
        val rules = quanTri.rules()
        assertTrue(rules.any { it.key == "BOOKING_MIN_HOURS" })
        assertTrue(quanTri.updateRule("AD001", "BOOKING_MIN_HOURS", "999") is AdminResult.NotAllowed)
        assertTrue(quanTri.updateRule("AD001", "VNPAY_HASH_SECRET", "abc") is AdminResult.NotAllowed)

        // Overview & Audit & Notifications
        val ov = quanTri.overview(TimeUtil.startOfTodayVn() - 30L * 86_400_000L, System.currentTimeMillis() + 86_400_000L)
        assertTrue("Overview collected must be > 0", ov.collected > 0)
        assertTrue("Audit log must have entries", quanTri.audit("", 50).isNotEmpty())
        assertTrue("Staff list must return entries", taiKhoan.listStaff("").isNotEmpty())
        assertTrue("Notifications for BN025 must return entries", thongBao.listForUser("BN025").isNotEmpty())
    }

    // =========================================================================
    // FLOW 13: Every Remaining Operation & Edge Case (No-Show, Staff Cancel,
    // Cash Collect, Stale Close, Refund Cancel/Reject, Ticket Cancel, Overlap,
    // Moc Cancel, Notifications Read/Dedup, Audit)
    // =========================================================================
    @Test
    fun flow13_remaining_operations_and_edge_cases() = runBlocking {
        // Fresh test patient + profile
        val phone = uniquePhone()
        val created = quay.createWalkIn("LT001", "UT Edge Cases", DateUtil.epochDay(1997, 8, 15), phone, "Da Nang") as WalkInResult.Created
        val patientId = created.patient.id
        val linkCode = quay.createLinkCode("LT001", patientId)!!
        assertEquals(AuthStep.Done, xacThuc.claimLink(phone, linkCode, "ut_$phone@example.com", "123456"))
        val profileId = hoSoBn.create(patientId, "UT-Edge Profile", DateUtil.todayVn() - 100, null, null, null)
        assertTrue(quanTri.assign("AD001", profileId, "BS001", "UT Assign edge") is AdminResult.Done)

        // 1) Overlap detection (two doctors at same time) & Staff cancel
        val futureDay = findFreeFutureDay(listOf("BS001", "BS002"), startMonth = 8)
        assertTrue(lichLamViec.generate("AD001", "BS001", futureDay, 8 * 60, 9 * 60, 30) is GenerateResult.Done)
        assertTrue(lichLamViec.generate("AD001", "BS002", futureDay, 8 * 60, 9 * 60, 30) is GenerateResult.Done)
        val bs1Slots = lichLamViec.slotsOfDay("BS001", futureDay)
        val bs2Slots = lichLamViec.slotsOfDay("BS002", futureDay)
        val b1 = lichKham.book(patientId, profileId, bs1Slots[0].id, "DV001", "UT-Edge 1") as BookingResult.Success
        val overlap = lichKham.book(patientId, profileId, bs2Slots[0].id, "DV001", "UT-Overlap")
        assertTrue("Booking overlapping time with another doctor must be blocked: $overlap", overlap is BookingResult.NotAllowed)
        // Staff cancel
        assertEquals(ChangeResult.Success, quay.cancel("LT001", b1.appointmentId, "UT Le tan huy"))
        // Now BS002 slot at that time is bookable since b1 was cancelled
        val b2 = lichKham.book(patientId, profileId, bs2Slots[0].id, "DV001", "UT-AfterCancel") as BookingResult.Success
        assertEquals(ChangeResult.Success, quay.cancel("LT001", b2.appointmentId, "UT Don sach"))

        // 2) Staff markNoShow on an overdue BOOKED appointment today
        val today = DateUtil.todayVn()
        val pastSlotId = "KG-UT-NS-" + uniqueSuffix()
        val pastMaxUtc = (System.currentTimeMillis() - 60_000L).coerceAtLeast(TimeUtil.startOfTodayVn() + 60_000L)
        val pastStart = findFreeSlotStartUtc("BS001", TimeUtil.startOfTodayVn() + 60_000L, pastMaxUtc)
        DbHelper.execute(
            "INSERT dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao) VALUES (?,?,?,?,?)",
            pastSlotId, "BS001", Timestamp(pastStart), Timestamp(pastStart + 30 * 60_000L), "AD001"
        )
        val nsApptId = "LK-UT-NS-" + uniqueSuffix()
        DbHelper.execute(
            "INSERT dbo.LichKham (MaLichKham, MaHoSoThaiKy, MaKhungGio, MaBacSi, MaDichVu, LyDo, DonGiaLucDat, TrangThai, ChiemCho, MaNguoiTao, KenhDat) VALUES (?,?,?,?,?,?,300000,'BOOKED',1,'LT001','COUNTER')",
            nsApptId, profileId, pastSlotId, "BS001", "DV001", "UT-NoShow"
        )
        assertEquals(ChangeResult.Success, quay.markNoShow("LT001", nsApptId, "UT Khach khong den"))

        // 3) Cash payment on fresh unpaid invoice + stale VNPAY close + Refund cancel & reject
        val cashSlotId = "KG-UT-CS-" + uniqueSuffix()
        val cashStart = findFreeSlotStartUtc("BS001", pastStart + 10_000L, TimeUtil.startOfTodayVn() + 23 * 3_600_000L)
        DbHelper.execute(
            "INSERT dbo.KhungGioKham (MaKhungGio, MaBacSi, ThoiDiemBatDau, ThoiDiemKetThuc, MaNguoiTao) VALUES (?,?,?,?,?)",
            cashSlotId, "BS001", Timestamp(cashStart), Timestamp(cashStart + 30 * 60_000L), "AD001"
        )
        val cashApptId = "LK-UT-CS-" + uniqueSuffix()
        DbHelper.execute(
            "INSERT dbo.LichKham (MaLichKham, MaHoSoThaiKy, MaKhungGio, MaBacSi, MaDichVu, LyDo, DonGiaLucDat, TrangThai, ChiemCho, MaNguoiTao, KenhDat) VALUES (?,?,?,?,?,?,300000,'BOOKED',1,'LT001','COUNTER')",
            cashApptId, profileId, cashSlotId, "BS001", "DV001", "UT-CashTest"
        )
        assertTrue(tiepNhan.checkIn("LT001", cashApptId) is CheckInResult.Success)
        assertEquals(StartResult.Started, khamBenh.startExam("BS001", cashApptId))
        assertTrue(benhAn.saveDraft("BS001", cashApptId, "UT", "UT", "UT Ket luan", "UT", null) is RecordResult.Saved)
        assertTrue(benhAn.sign("BS001", cashApptId) is RecordResult.Saved)
        assertTrue(khamBenh.completeExam("BS001", cashApptId) is CompleteResult.Done)
        val inv = thanhToan.forAppointment(cashApptId)!!

        // Start pending VNPAY -> fresh pending cannot be closed as stale -> backdate >16m -> closeStale succeeds!
        val pending = thanhToan.startVnPay(patientId, inv.id) as PayStart.Ready
        assertTrue("Fresh pending (<15m) must NOT be closed as stale", thanhToan.closeStale("LT001", pending.txn.id, "UT") is ChangeResult.NotAllowed)
        DbHelper.execute("UPDATE dbo.ThanhToan SET ThoiDiemTao = DATEADD(MINUTE, -20, SYSUTCDATETIME()) WHERE MaThanhToan = ?", pending.txn.id)
        assertEquals(ChangeResult.Success, thanhToan.closeStale("LT001", pending.txn.id, "UT Giao dich treo qua 15 phut"))

        // Now record CASH payment -> Paid -> repeat returns AlreadyProcessed
        assertTrue("recordCash on unpaid invoice must succeed", thanhToan.recordCash("LT001", inv.id) is PayOutcome.Paid)
        assertEquals(PayOutcome.AlreadyProcessed, thanhToan.recordCash("LT001", inv.id))
        val cashPayId = thanhToan.forAppointment(cashApptId)!!.txns.first { it.status == "SUCCEEDED" }.id

        // Refund: patient creates -> cancels own REQUESTED -> creates again -> admin rejects with reason
        val r1 = hoanPhi.request(patientId, cashPayId, 100000, "UT Xin hoan roi huy") as HoanPhiRepository.Result.Done
        assertTrue(hoanPhi.cancel(patientId, r1.id) is HoanPhiRepository.Result.Done)
        val r2 = hoanPhi.request(patientId, cashPayId, 100000, "UT Xin hoan bi tu choi") as HoanPhiRepository.Result.Done
        assertTrue("Reject without reason must fail", hoanPhi.reject("AD001", r2.id, "") is HoanPhiRepository.Result.NotAllowed)
        assertTrue(hoanPhi.reject("AD001", r2.id, "UT Khong du dieu kien hoan") is HoanPhiRepository.Result.Done)

        // 4) Ticket cancel + Doctor requestInfo blocked after unassignment
        val t1 = yeuCau.create(patientId, profileId, "Khác", "UT-Huy YC", "UT Noi dung") as TicketResult.Done
        assertTrue(yeuCau.cancel(patientId, t1.id) is TicketResult.Done)
        val t2 = yeuCau.create(patientId, profileId, "Triệu chứng", "UT-Test Unassign", "UT Hoi BS") as TicketResult.Done
        assertTrue(yeuCau.routeToDoctor("LT001", t2.id) is TicketResult.Done)
        Thread.sleep(1100)
        assertTrue(quanTri.assign("AD001", profileId, "BS002", "UT Chuyen BS khac") is AdminResult.Done)
        val oldDocReq = yeuCau.requestInfo("BS001", t2.id, "UT BS cu thu gui", asDoctor = true)
        assertTrue("Unassigned doctor must be blocked from requestInfo: $oldDocReq", oldDocReq is TicketResult.NotAllowed)

        // 5) MocHen cancel
        val moc = mocHen.add(patientId, MocHenRepository.Role.PATIENT, profileId, MocKind.LAB, "UT-XN Huy", today + 4, null) as MocResult.Done
        assertTrue(mocHen.setStatus(patientId, MocHenRepository.Role.PATIENT, moc.moc.id, "CANCELLED") is MocResult.Done)

        // 6) ThongBao dedup, unreadCount, markRead, markAllRead + NhatKy.log & recent
        val dedup = "UT-TB-" + System.nanoTime()
        assertTrue(thongBao.create(patientId, com.example.app_thongtinyte.core.model.ThongBaoType.SYSTEM, "UT Tieu de", "UT Noi dung", dedup))
        assertFalse("Duplicate KhoaChongTrung must return false", thongBao.create(patientId, com.example.app_thongtinyte.core.model.ThongBaoType.SYSTEM, "UT Tieu de", "UT Noi dung", dedup))
        assertTrue(thongBao.unreadCount(patientId) > 0)
        val firstNotice = thongBao.listForUser(patientId).first()
        assertTrue(thongBao.markRead(firstNotice.id, patientId))
        thongBao.markAllRead(patientId)
        assertEquals(0, thongBao.unreadCount(patientId))

        nhatKy.log("AD001", "UT_TEST", "UT-1", "PING_TEST", reason = "UT Kiem tra")
        assertTrue(nhatKy.recent(20, "UT_TEST").isNotEmpty())
    }
}
