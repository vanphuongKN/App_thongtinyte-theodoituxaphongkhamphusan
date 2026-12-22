package com.example.app_thongtinyte.feature.patient

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.SectionBuilder
import com.example.app_thongtinyte.core.ui.Tone
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.QrUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.Appointment
import com.example.app_thongtinyte.data.repository.KetQuaBenhNhanRepository
import com.example.app_thongtinyte.data.repository.Moc
import com.example.app_thongtinyte.data.repository.MocHenRepository
import com.example.app_thongtinyte.data.repository.MocKind
import com.example.app_thongtinyte.data.repository.PatientResult
import com.example.app_thongtinyte.databinding.CardApptQrBinding
import com.example.app_thongtinyte.databinding.CardBookNewBinding
import com.example.app_thongtinyte.databinding.FragmentTabPageBinding
import kotlinx.coroutines.launch

/**
 * BN08 · Lịch khám (Figma UX 03 · P02): ba mục Sắp tới / Lịch hẹn / Đã khám.
 * Sắp tới: thẻ đặt lịch mới, lịch khám kèm mã QR (dời / hủy), lịch siêu âm · xét nghiệm · tiêm, các lần khám gần đây.
 */
class Bn08AppointmentsFragment : Fragment() {
    private var _b: FragmentTabPageBinding? = null
    private val b get() = _b!!
    private val vm: AppointmentsViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity
    private lateinit var ui: SectionBuilder
    private var seg = 0
    private var moc: List<Moc> = emptyList()
    private var results: List<Pair<String, PatientResult>> = emptyList()   // (mã hồ sơ, kết quả)

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentTabPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ui = SectionBuilder(this, b.sections)
        b.brand.bind(getString(R.string.bn08_title_short), getString(R.string.bn08_hdr_sub),
            onBell = { host.show(Bn17NotificationsFragment()) }, onAvatar = { host.selectTab(3) })
        vm.state.observe(viewLifecycleOwner) { render() }
        vm.announcement.observe(viewLifecycleOwner) { ev ->
            val a = ev?.consume() ?: return@observe
            b.banner.show(a.type, a.title, a.message)
            a.openAppointmentId?.let { AppointmentDetailSheet.show(parentFragmentManager, it) }
        }
        if (savedInstanceState == null) vm.reload()
        autoRefresh { vm.refresh() }   // thấy số thứ tự / trạng thái vừa được lễ tân & bác sĩ cập nhật
    }

    override fun onResume() { super.onResume(); loadExtras() }

    /** Lịch hẹn siêu âm · xét nghiệm · tiêm và các lần khám đã có kết quả. */
    private fun loadExtras() {
        val uid = SessionManager.get(requireContext()).current()?.userId ?: return
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                moc = MocHenRepository().forPatient(uid)
                val profiles = com.example.app_thongtinyte.data.repository.HoSoThaiKyRepository().listForPatient(uid)
                results = profiles.flatMap { p -> KetQuaBenhNhanRepository().results(uid, p.id).results.map { p.id to it } }.sortedByDescending { it.second.startUtc }
                render()
            } catch (_: DbException) { }
        }
    }

    private fun segmented() {
        val bar = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundResource(R.drawable.bg_seg); setPadding(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4))
        }
        listOf(R.string.seg_upcoming, R.string.seg_moc, R.string.seg_done).forEachIndexed { i, label ->
            bar.addView(TextView(requireContext()).apply {
                setText(label); gravity = Gravity.CENTER; textSize = 13f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                val sel = i == seg
                setTextColor(if (sel) Color.WHITE else ContextCompat.getColor(context, R.color.text_secondary))
                if (sel) setBackgroundResource(R.drawable.bg_seg_selected)
                setOnClickListener { seg = i; render() }
            }, LinearLayout.LayoutParams(0, ui.dp(40), 1f))
        }
        b.sections.addView(bar)
    }

    private fun render() {
        if (_b == null) return
        val st = vm.state.value
        b.state.hide()
        ui.clear()
        if (st is UiState.Loading || st == null) { b.state.render(st ?: UiState.Loading, onRetry = vm::reload); return }
        if (st is UiState.Error) { b.state.render(st, onRetry = vm::reload); return }
        val list = (st as? UiState.Content)?.data.orEmpty()

        segmented()
        (b.sections.getChildAt(0).layoutParams as LinearLayout.LayoutParams).bottomMargin = ui.dp(14)
        when (seg) {
            0 -> upcoming(list)
            1 -> mocTab()
            else -> doneTab()
        }
    }

    private fun upcoming(list: List<Appointment>) {
        val book = CardBookNewBinding.inflate(layoutInflater, b.sections, false)
        book.btnChoose.setOnClickListener { host.show(Bn06ServicesFragment()) }
        b.sections.addView(book.root)

        ui.section(getString(R.string.bn08_upcoming))
        if (list.isEmpty()) ui.singleRow(R.drawable.ic_f_cal, getString(R.string.appt_none_title), getString(R.string.appt_none_sub))
        list.forEach { addApptCard(it) }

        ui.section(getString(R.string.sec_moc), getString(R.string.sec_add)) { host.show(Bn16MocFragment.forPatient()) }
        mocRows(moc.filter { it.isOpen }.take(3))

        if (results.isNotEmpty()) {
            ui.section(getString(R.string.sec_done_recent), getString(R.string.sec_all)) { seg = 2; render() }
            resultRows(results.take(2))
        }
    }

    private fun mocTab() {
        ui.section(getString(R.string.sec_moc), getString(R.string.sec_add)) { host.show(Bn16MocFragment.forPatient()) }
        mocRows(moc)
    }

    private fun doneTab() {
        ui.section(getString(R.string.sec_done_recent))
        if (results.isEmpty()) ui.singleRow(R.drawable.ic_f_file, getString(R.string.done_none)) else resultRows(results)
    }

    private fun mocRows(items: List<Moc>) {
        val c = ui.card()
        if (items.isEmpty()) { ui.row(c, R.drawable.ic_f_cal, getString(R.string.moc_none_title), getString(R.string.moc_none_sub), onClick = { host.show(Bn16MocFragment.forPatient()) }); return }
        items.forEach { m ->
            val tone = when (m.kind) { MocKind.ULTRASOUND -> Tone.PINK; MocKind.LAB -> Tone.AMBER; MocKind.VACCINE -> Tone.PINK }
            val icon = when (m.kind) { MocKind.ULTRASOUND -> R.drawable.ic_f_monitor; MocKind.LAB -> R.drawable.ic_f_flask; MocKind.VACCINE -> R.drawable.ic_f_pill }
            val sub = TimeUtil.weekday(m.day * 86_400_000L) + " " + DateUtil.formatDmy(m.day).substring(0, 5) + " · " + (if (m.isOpen) (if (m.createdByDoctor) getString(R.string.moc_by_doctor) else getString(R.string.moc_self_added)) else m.statusLabel)
            ui.row(c, icon, m.title, sub, tone) { host.show(Bn16MocFragment.forPatient()) }
        }
    }

    private fun resultRows(items: List<Pair<String, PatientResult>>) {
        val c = ui.card()
        items.forEach { (profile, r) ->
            ui.row(c, R.drawable.ic_f_file, getString(R.string.done_row_title, TimeUtil.formatDayMonth(r.startUtc)),
                getString(R.string.doctor_display_name, r.doctorName), chip = getString(R.string.done_view_result)) { host.show(Bn09ResultsFragment.newInstance(profile)) }
        }
    }

    private fun addApptCard(a: Appointment) {
        val c = CardApptQrBinding.inflate(layoutInflater, b.sections, false)
        val today = AppointmentUi.isToday(a)
        c.aqWhen.text = (if (today) getString(R.string.moc_today) else TimeUtil.weekday(a.startUtc) + " " + TimeUtil.formatDayMonth(a.startUtc)).uppercase() + " · " + TimeUtil.formatTime(a.startUtc)
        c.aqStatus.text = AppointmentUi.statusShort(a)
        c.aqTitle.text = a.serviceName
        c.aqDoctor.text = getString(R.string.doctor_display_name, a.doctorName)
        c.aqMeta.text = listOfNotNull(a.room, a.profileName.takeIf { it.isNotBlank() }).joinToString(" · ")
        val token = a.qrToken
        if (token != null && a.status == LichKhamStatus.BOOKED) c.aqQr.setImageBitmap(QrUtil.bitmap(token, 360, ContextCompat.getColor(requireContext(), R.color.text_primary)))
        else c.aqQrBox.visibility = View.GONE
        val bookedOnly = a.status == LichKhamStatus.BOOKED
        c.aqResched.visibility = if (bookedOnly) View.VISIBLE else View.GONE
        c.aqCancel.visibility = if (bookedOnly) View.VISIBLE else View.GONE
        c.aqResched.setOnClickListener { RescheduleSheet.show(parentFragmentManager, a.id) }
        c.aqCancel.setOnClickListener { AppointmentDetailSheet.show(parentFragmentManager, a.id) }
        c.root.setOnClickListener { AppointmentDetailSheet.show(parentFragmentManager, a.id) }
        b.sections.addView(c.root)
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
