package com.example.app_thongtinyte.feature.patient

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.notify.AppointmentReminder
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.ChoiceItem
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.FormField
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.addSheetAction
import com.example.app_thongtinyte.core.ui.chooseSheet
import com.example.app_thongtinyte.core.ui.formSheet
import com.example.app_thongtinyte.core.ui.showSheet
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.data.repository.Moc
import com.example.app_thongtinyte.data.repository.MocHenRepository
import com.example.app_thongtinyte.data.repository.MocKind
import com.example.app_thongtinyte.data.repository.MocResult
import kotlinx.coroutines.launch

/**
 * BN16 / BS05 · Lịch siêu âm, xét nghiệm, tiêm chủng.
 * Bệnh nhân (mặc định): xem lịch của mình, tự thêm, đánh dấu đã làm, bật/tắt nhắc (08:00 trước 1 ngày và đúng ngày hẹn).
 * Bác sĩ (arg "doctor" + "profileId"): xem và thêm lịch cho hồ sơ đang phụ trách; bệnh nhân được báo trong mục Thông báo.
 */
class Bn16MocFragment : PageFragment<List<Moc>>() {
    override val titleRes = R.string.moc_title
    override val reloadOnResume = true
    private val doctor get() = arguments?.getBoolean("doctor") == true
    private val role get() = if (doctor) MocHenRepository.Role.DOCTOR else MocHenRepository.Role.PATIENT
    private val me get() = SessionManager.get(requireContext()).requireUserId()

    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun subtitle(data: List<Moc>?) = getString(if (doctor) R.string.moc_subtitle_doctor else R.string.moc_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<Moc> = { ctx, args ->
        val me = SessionManager.get(ctx).requireUserId()
        val repo = MocHenRepository()
        if (args.getBoolean("doctor")) repo.forProfile(me, MocHenRepository.Role.DOCTOR, args.getString("profileId")!!) else repo.forPatient(me)
    }

    override fun render(data: List<Moc>, p: PageScope) {
        if (!doctor) AppointmentReminder.apply(requireContext(), data)
        val open = data.filter { it.isOpen }
        val next = open.minByOrNull { it.day }
        p.hero(
            getString(R.string.moc_hero_label),
            next?.let { it.kind.label + " · " + it.title } ?: getString(R.string.moc_hero_none),
            if (open.isEmpty()) getString(R.string.moc_hero_sub_none) else getString(R.string.moc_hero_sub, open.size),
            pill = next?.let { dayText(it) }, dark = true, icon = R.drawable.ic_cal,
        )
        if (data.isEmpty()) p.row(getString(R.string.moc_none_title), getString(R.string.moc_none_sub), R.drawable.ic_cal)
        data.forEach { m ->
            val sub = DateUtil.formatDmy(m.day) + " · " + (if (m.isOpen) dayText(m) else m.statusLabel) +
                (if (m.isOpen && !doctor && !m.reminderOn) " · " + getString(R.string.moc_reminder_off) else "") +
                (if (m.createdByDoctor) " · " + getString(R.string.moc_by_doctor) else "")
            p.row(m.kind.label + " · " + m.title, sub, icon(m.kind), warn = m.isOpen && m.daysLeft() <= 1) { details(m) }
        }
        p.button(1, R.string.moc_add) { add() }
    }

    private fun icon(k: MocKind) = when (k) { MocKind.ULTRASOUND -> R.drawable.ic_baby; MocKind.LAB -> R.drawable.ic_file; MocKind.VACCINE -> R.drawable.ic_pill }

    private fun dayText(m: Moc): String = when (val d = m.daysLeft()) {
        0L -> getString(R.string.moc_today)
        1L -> getString(R.string.moc_tomorrow)
        in 2..Long.MAX_VALUE -> getString(R.string.moc_in_days, d)
        else -> getString(R.string.moc_overdue, -d)
    }

    private fun details(m: Moc) {
        val note = listOfNotNull(m.note?.takeIf { it.isNotBlank() }, if (m.createdByDoctor) getString(R.string.moc_by_doctor_full) else null).joinToString("\n\n")
        showSheet(m.title, subtitle = m.kind.label + " · " + DateUtil.formatDmy(m.day) + " · " + (if (m.isOpen) dayText(m) else m.statusLabel),
            message = note.ifEmpty { null }, icon = icon(m.kind),
            primary = if (m.isOpen) R.string.moc_mark_done else null,
            content = { h ->
                if (m.isOpen && !doctor) addSheetAction(h, if (m.reminderOn) R.string.moc_reminder_turn_off else R.string.moc_reminder_turn_on) { toggleReminder(m) }
                if (m.isOpen) addSheetAction(h, R.string.moc_cancel, danger = true) { setStatus(m, "CANCELLED") }
            }, onPrimary = { h -> h.dismiss(); setStatus(m, "DONE") })
    }

    private fun toggleReminder(m: Moc) {
        val turnOn = !m.reminderOn
        if (turnOn && Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        launchDb({ MocHenRepository().setReminder(me, role, m.id, turnOn) }) {
            b.banner.show(FeedbackBanner.Type.SUCCESS, getString(if (turnOn) R.string.moc_reminder_on_done else R.string.moc_reminder_off_done))
        }
    }

    private fun setStatus(m: Moc, status: String) {
        val uid = me
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = MocHenRepository().setStatus(uid, role, m.id, status)) {
                    is MocResult.Done -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(if (status == "DONE") R.string.moc_done_msg else R.string.moc_cancelled_msg)); reload() }
                    is MocResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    private fun <T> launchDb(block: suspend () -> T, onOk: () -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch {
            try { block(); onOk(); reload() } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    /** Thêm lịch hẹn: chọn loại → nhập tên, ngày (dd/MM/yyyy), ghi chú. */
    private fun add() {
        val kinds = MocKind.entries
        chooseSheet(getString(R.string.moc_add_kind), kinds.map { ChoiceItem(it.label, getString(kindHint(it)), icon(it)) }, icon = R.drawable.ic_cal) { i ->
            val kind = kinds[i]
            formSheet(
                getString(R.string.moc_add_title, kind.label.lowercase()),
                listOf(
                    FormField(R.string.moc_f_title, initial = ""),
                    FormField(R.string.moc_f_date),
                    FormField(R.string.moc_f_note, kind = FormField.Kind.MULTILINE, required = false),
                ), R.string.moc_save, icon = icon(kind),
                validate = { v ->
                    val day = DateUtil.parseDmy(v[1])
                    when { day == null -> getString(R.string.moc_date_invalid); day < DateUtil.todayVn() -> getString(R.string.moc_date_past); else -> null }
                },
            ) { v -> save(kind, v[0], DateUtil.parseDmy(v[1])!!, v[2]) }
        }
    }

    private fun kindHint(k: MocKind) = when (k) { MocKind.ULTRASOUND -> R.string.moc_hint_us; MocKind.LAB -> R.string.moc_hint_lab; MocKind.VACCINE -> R.string.moc_hint_vac }

    private fun save(kind: MocKind, title: String, day: Long, note: String) {
        val uid = me
        val fixedProfile = arguments?.getString("profileId")
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val repo = MocHenRepository()
                val profile = fixedProfile ?: repo.latestProfile(uid)
                if (profile == null) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), getString(R.string.moc_no_profile)); return@launch }
                when (val r = repo.add(uid, role, profile, kind, title, day, note)) {
                    is MocResult.Done -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.moc_added_msg)); reload() }
                    is MocResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    companion object {
        fun forPatient() = Bn16MocFragment()
        fun forDoctor(profileId: String) = Bn16MocFragment().apply { arguments = bundleOf("doctor" to true, "profileId" to profileId) }
    }
}
