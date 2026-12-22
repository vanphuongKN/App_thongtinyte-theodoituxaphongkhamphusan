package com.example.app_thongtinyte.feature.patient

import com.example.app_thongtinyte.core.util.MetricKind
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.notify.AppointmentReminder
import com.example.app_thongtinyte.core.notify.NoticePush
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.infoSheet
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.Appointment
import com.example.app_thongtinyte.data.model.Metric
import com.example.app_thongtinyte.data.model.PregnancyProfile
import com.example.app_thongtinyte.data.model.ThongBao
import com.example.app_thongtinyte.data.repository.KetQuaBenhNhanRepository
import com.example.app_thongtinyte.data.repository.MocHenRepository
import com.example.app_thongtinyte.data.repository.TheoDoiRepository
import com.example.app_thongtinyte.data.repository.ThongBaoRepository
import com.example.app_thongtinyte.databinding.CardNextApptBinding
import com.example.app_thongtinyte.databinding.FragmentBn03HomeBinding
import com.example.app_thongtinyte.databinding.ItemArticleBinding
import com.example.app_thongtinyte.databinding.ItemMetricTileBinding
import com.example.app_thongtinyte.databinding.ItemSectionHeaderBinding
import com.example.app_thongtinyte.databinding.ItemTaskRowBinding
import com.example.app_thongtinyte.databinding.ItemUtilCellBinding
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/** Dữ liệu phụ của Trang chủ: thông báo chưa đọc, giờ uống thuốc kế tiếp, chỉ số gần nhất. */
private data class HomeExtras(val unread: List<ThongBao>, val nextMed: Pair<String, String>?, val metrics: List<Metric>)

/**
 * BN03 · Trang chủ (Figma UX 03 · P01): chào theo giờ, thẻ thai kỳ + mốc khuyến nghị, lịch khám sắp tới,
 * việc cần làm hôm nay, chỉ số gần nhất, tiện ích, cẩm nang theo tuần thai và dải gọi phòng khám.
 */
class Bn03HomeFragment : Fragment() {
    private var _b: FragmentBn03HomeBinding? = null
    private val b get() = _b!!
    private val pregnancy: PregnancyViewModel by activityViewModels()
    private val appointments: AppointmentsViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity
    private val askNotif = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private var extras: HomeExtras? = null
    private var extrasProfileId: String? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentBn03HomeBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.brand.bind(greeting(), getString(R.string.bn03_sub_today, TimeUtil.formatDayMonthWeekday(System.currentTimeMillis())),
            onBell = { host.show(Bn17NotificationsFragment()) }, onAvatar = { host.selectTab(3) })
        b.btnStartCreate.setOnClickListener { CreateProfileSheet().show(parentFragmentManager, "create_profile") }
        b.hero.setOnClickListener { host.selectTab(2) }
        b.msBook.setOnClickListener { host.show(Bn06ServicesFragment()) }
        parentFragmentManager.setFragmentResultListener(CreateProfileSheet.RESULT_KEY, viewLifecycleOwner) { _, bundle ->
            bundle.getString(CreateProfileSheet.RESULT_ID)?.let(pregnancy::onCreated)
        }

        pregnancy.state.observe(viewLifecycleOwner) { renderPregnancy(it); rebuild() }
        pregnancy.selectedId.observe(viewLifecycleOwner) { id ->
            pregnancy.selected()?.let { p -> b.hero.bind(p, home = true); renderMilestone(p) }
            if (id != null && id != extrasProfileId) refreshExtras()
            rebuild()
        }
        appointments.state.observe(viewLifecycleOwner) { rebuild() }
        if (savedInstanceState == null) { pregnancy.reload(); appointments.reload() }
        autoRefresh { appointments.refresh() }
    }

    override fun onResume() {
        super.onResume()
        refreshExtras()
    }

    private fun greeting(): String {
        val hour = Math.floorMod((System.currentTimeMillis() + 7 * 3_600_000L) / 3_600_000L, 24L).toInt()
        val res = when { hour < 11 -> R.string.bn03_greet_morning; hour < 13 -> R.string.bn03_greet_noon; hour < 18 -> R.string.bn03_greet_afternoon; else -> R.string.bn03_greet_evening }
        return getString(res, pregnancy.firstName)
    }

    // ------------------------------------------------------------------ dữ liệu phụ

    /** Số thông báo chưa đọc, thuốc sắp uống, chỉ số mới nhất; đẩy thông báo hệ thống cho thông báo mới và đặt lại nhắc lịch hẹn. */
    private fun refreshExtras() {
        val ctx = requireContext().applicationContext
        val uid = SessionManager.get(ctx).current()?.userId ?: return
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val unread = ThongBaoRepository().listForUser(uid, 50).filter { !it.isRead }
                NoticePush.show(ctx, unread)
                AppointmentReminder.apply(ctx, MocHenRepository().forPatient(uid))
                val profile = pregnancy.selected()?.id
                var med: Pair<String, String>? = null
                var metrics: List<Metric> = emptyList()
                if (profile != null) {
                    val today = DateUtil.todayVn()
                    val nowHm = TimeUtil.formatTime(System.currentTimeMillis())
                    med = KetQuaBenhNhanRepository().prescriptions(uid, profile).flatMap { it.items }
                        .filter { it.activeOn(today) }.flatMap { i -> i.reminders.map { t -> t to (i.name + " · " + i.dose) } }
                        .sortedBy { it.first }.let { l -> l.firstOrNull { it.first >= nowHm } ?: l.firstOrNull() }
                    metrics = TheoDoiRepository().metrics(uid, profile)
                }
                extras = HomeExtras(unread, med, metrics)
                extrasProfileId = profile
                _b?.brand?.setUnread(unread.size)
                rebuild()
            } catch (_: DbException) { /* không có mạng: giữ nguyên, lần mở sau sẽ thử lại */ }
        }
    }

    // ------------------------------------------------------------------ thẻ thai kỳ

    private fun renderPregnancy(st: UiState<List<PregnancyProfile>>) {
        when (st) {
            is UiState.Content -> {
                b.state.hide(); b.cardStart.visibility = View.GONE; b.hero.visibility = View.VISIBLE
                pregnancy.selected()?.let { b.hero.bind(it, home = true); renderMilestone(it) }
            }
            is UiState.Empty -> { b.state.hide(); b.hero.visibility = View.GONE; b.cardMilestone.visibility = View.GONE; b.cardStart.visibility = View.VISIBLE }
            else -> { b.hero.visibility = View.GONE; b.cardMilestone.visibility = View.GONE; b.cardStart.visibility = View.GONE; b.state.render(st, onRetry = pregnancy::reload) }
        }
    }

    /** Mốc khuyến nghị theo tuần thai hiện tại (cùng danh sách với màn Thai kỳ). */
    private fun renderMilestone(p: PregnancyProfile) {
        val weeks = PregnancyUtil.gestationalAge(p.lmpDay)?.weeks
        val m = weeks?.let { w -> Bn05ProfileFragment.MILESTONES.firstOrNull { w in it.from..it.to } }
        if (m == null) { b.cardMilestone.visibility = View.GONE; return }
        b.cardMilestone.visibility = View.VISIBLE
        b.msLabel.text = getString(R.string.bn03_ms_label, if (m.from == m.to) "${m.from}" else "${m.from}–${m.to}")
        b.msTitle.text = m.note
    }

    // ------------------------------------------------------------------ các mục bên dưới

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun section(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
        val h = ItemSectionHeaderBinding.inflate(layoutInflater, b.sections, false)
        h.secTitle.text = title
        if (action != null) { h.secAction.text = action; h.secAction.visibility = View.VISIBLE; h.secAction.setOnClickListener { onAction?.invoke() } }
        (h.root.layoutParams as LinearLayout.LayoutParams).topMargin = dp(18)
        (h.root.layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(8)
        b.sections.addView(h.root)
    }

    private fun listCard(): LinearLayout {
        val card = layoutInflater.inflate(R.layout.card_list, b.sections, false) as MaterialCardView
        b.sections.addView(card)
        return card.findViewById(R.id.card_list_body)
    }

    private fun addRow(parent: LinearLayout, @DrawableRes icon: Int, badge: Int, title: String, sub: String, chip: String? = null, onClick: () -> Unit) {
        if (parent.childCount > 0) parent.addView(View(requireContext()).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.stroke_soft)) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        val r = ItemTaskRowBinding.inflate(layoutInflater, parent, false)
        r.trIcon.setImageResource(icon); r.trIcon.setBackgroundResource(badge)
        r.trIcon.imageTintList = ContextCompat.getColorStateList(requireContext(), if (badge == R.drawable.bg_badge_mint) R.color.mint_text else if (badge == R.drawable.bg_badge_amber) R.color.warn_text else R.color.teal_primary)
        r.trTitle.text = title; r.trSub.text = sub
        if (chip != null) { r.trChip.text = chip; r.trChip.visibility = View.VISIBLE; r.trChev.visibility = View.GONE }
        r.root.setOnClickListener { onClick() }
        parent.addView(r.root)
    }

    private fun rebuild() {
        if (_b == null) return
        b.sections.removeAllViews()
        val profile = pregnancy.selected()
        val hasProfile = pregnancy.state.value is UiState.Content
        // chỉ lịch của hồ sơ thai kỳ đang chọn (mỗi lịch khám luôn gắn một hồ sơ)
        val list = (appointments.state.value as? UiState.Content)?.data?.filter { profile == null || it.profileId == profile.id }
        val shown = list?.firstOrNull { AppointmentUi.isToday(it) } ?: list?.firstOrNull()

        if (hasProfile || shown != null) {
            section(getString(R.string.sec_next_appt), getString(R.string.sec_all)) { host.selectTab(1) }
            if (shown != null) addApptCard(shown) else {
                val body = listCard()
                addRow(body, R.drawable.ic_f_cal, R.drawable.bg_badge_pink, getString(R.string.bn03_no_today_title), getString(R.string.bn03_no_today_message), getString(R.string.bn03_ms_book)) { host.show(Bn06ServicesFragment()) }
            }
        }

        val ex = extras
        val tasks = mutableListOf<() -> Unit>()
        if (ex != null && (ex.unread.isNotEmpty() || ex.nextMed != null)) {
            section(getString(R.string.sec_todo))
            val body = listCard()
            ex.unread.take(2).forEach { n ->
                addRow(body, icon(n.type), badge(n.type), n.title, n.body, getString(R.string.todo_new)) { host.show(Bn17NotificationsFragment()) }
            }
            ex.nextMed?.let { (t, what) ->
                addRow(body, R.drawable.ic_f_pill, R.drawable.bg_badge_mint, getString(R.string.todo_med_title, t), what) { profile?.let { host.show(Bn10RxFragment.newInstance(it.id)) } }
            }
        }

        // chỉ số gần nhất: tối đa 4 ô, mỗi ô lấy lần đo mới nhất có chỉ số đó (cân nặng thai, huyết áp, tim thai, cân nặng mẹ, cao tử cung…)
        if (profile != null && ex != null && ex.metrics.isNotEmpty()) {
            val kinds = listOf(MetricKind.FETAL_WEIGHT, MetricKind.BLOOD_PRESSURE, MetricKind.FETAL_HR, MetricKind.MOTHER_WEIGHT, MetricKind.FUNDAL, MetricKind.BELLY, MetricKind.GLUCOSE)
                .filter { it.hasData(ex.metrics) }.take(4)
            if (kinds.isNotEmpty()) {
                section(getString(R.string.sec_metrics), getString(R.string.sec_chart)) { host.show(Bn11TrackingFragment.newInstance(profile.id)) }
                kinds.chunked(2).forEach { pair ->
                    val row = LinearLayout(requireContext()).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(12) }
                    }
                    pair.forEachIndexed { i, k ->
                        val m = ex.metrics.last { k.value(it) != null }
                        val t = ItemMetricTileBinding.inflate(layoutInflater, row, false)
                        t.mtIcon.setImageResource(when (k) { MetricKind.FETAL_HR -> R.drawable.ic_f_heart; MetricKind.BLOOD_PRESSURE -> R.drawable.ic_f_pulse; MetricKind.GLUCOSE -> R.drawable.ic_f_flask; else -> R.drawable.ic_f_chart })
                        t.mtLabel.text = k.label; t.mtValue.text = k.format(m); t.mtUnit.text = k.unit
                        (t.root.layoutParams as LinearLayout.LayoutParams).marginEnd = if (i == pair.lastIndex && pair.size == 2) 0 else dp(12)
                        row.addView(t.root)
                    }
                    if (pair.size == 1) row.addView(View(requireContext()), LinearLayout.LayoutParams(0, 1, 1f))
                    b.sections.addView(row)
                }
                val last = ex.metrics.last()
                b.sections.addView(TextView(requireContext()).apply {
                    text = getString(R.string.home_metric_note, TimeUtil.formatDate(last.measuredUtc)); textSize = 12f
                    setTextColor(ContextCompat.getColor(context, R.color.mint_text)); setPadding(dp(4), 0, 0, 0)
                })
            }
        }

        // tiện ích
        section(getString(R.string.sec_utils))
        addUtilities(profile)

        // cẩm nang
        val week = profile?.let { PregnancyUtil.gestationalAge(it.lmpDay)?.weeks } ?: 0
        section(getString(R.string.sec_guide, week), getString(R.string.sec_all_posts)) { infoSheet(getString(R.string.sec_all_posts), getString(R.string.guide_nutrition_body) + "\n\n" + getString(R.string.guide_exercise_body)) }
        addArticle(R.drawable.ph_food, getString(R.string.guide_nutrition), getString(R.string.guide_nutrition_title, week), getString(R.string.guide_meta_nutrition), getString(R.string.guide_nutrition_body))
        addArticle(R.drawable.ph_yoga, getString(R.string.guide_exercise), getString(R.string.guide_exercise_title), getString(R.string.guide_meta_exercise), getString(R.string.guide_exercise_body))
        addCallBanner()
    }

    private fun icon(t: ThongBaoType?) = when (t) {
        ThongBaoType.APPOINTMENT -> R.drawable.ic_f_file; ThongBaoType.MEDICATION -> R.drawable.ic_f_pill
        ThongBaoType.PAYMENT -> R.drawable.ic_f_card; ThongBaoType.CARE_TASK, ThongBaoType.FOLLOW_UP -> R.drawable.ic_f_chat
        else -> R.drawable.ic_f_bell
    }

    private fun badge(t: ThongBaoType?) = when (t) {
        ThongBaoType.MEDICATION -> R.drawable.bg_badge_mint; ThongBaoType.PAYMENT -> R.drawable.bg_badge_amber; else -> R.drawable.bg_badge_pink
    }

    private fun addApptCard(a: Appointment) {
        val c = CardNextApptBinding.inflate(layoutInflater, b.sections, false)
        val today = AppointmentUi.isToday(a)
        val day = DateUtil.fromEpochDay(TimeUtil.vnDay(a.startUtc))
        c.apWeekday.text = TimeUtil.weekdayShort(a.startUtc); c.apDay.text = "%02d".format(day.day)
        c.apWhen.text = (if (today) getString(R.string.moc_today) else TimeUtil.weekday(a.startUtc) + " " + TimeUtil.formatDayMonth(a.startUtc)).uppercase() + " · " + TimeUtil.formatTime(a.startUtc)
        c.apStatus.text = AppointmentUi.statusShort(a)
        c.apTitle.text = a.serviceName
        c.apDoctor.text = getString(R.string.doctor_display_name, a.doctorName)
        c.apMeta.text = listOfNotNull(a.room, a.profileName.takeIf { it.isNotBlank() }).joinToString(" · ")
        c.btnQr.setOnClickListener { AppointmentDetailSheet.show(parentFragmentManager, a.id) }
        c.btnResched.setOnClickListener {
            if (a.status == LichKhamStatus.BOOKED) RescheduleSheet.show(parentFragmentManager, a.id) else AppointmentDetailSheet.show(parentFragmentManager, a.id)
        }
        b.sections.addView(c.root)
    }

    private fun addUtilities(profile: PregnancyProfile?) {
        fun withProfile(open: (String) -> Unit): () -> Unit = {
            val id = profile?.id
            if (id == null) Snackbar.make(b.root, R.string.bn04_no_profile, Snackbar.LENGTH_SHORT).show() else open(id)
        }
        data class U(@DrawableRes val icon: Int, val label: Int, val badge: Int, val onClick: () -> Unit)
        val items = listOf(
            U(R.drawable.ic_f_cal, R.string.util_book, R.drawable.bg_badge_pink) { host.show(Bn06ServicesFragment()) },
            U(R.drawable.ic_f_file, R.string.util_results, R.drawable.bg_badge_mint, withProfile { host.show(Bn09ResultsFragment.newInstance(it)) }),
            U(R.drawable.ic_f_pill, R.string.util_meds, R.drawable.bg_badge_amber, withProfile { host.show(Bn10RxFragment.newInstance(it)) }),
            U(R.drawable.ic_f_chat, R.string.util_ask, R.drawable.bg_badge_pink, withProfile { host.show(Bn14RequestsFragment.newInstance(it)) }),
            U(R.drawable.ic_f_monitor, R.string.util_appts, R.drawable.bg_badge_mint) { host.show(Bn16MocFragment.forPatient()) },
            U(R.drawable.ic_f_chart, R.string.util_track, R.drawable.bg_badge_pink, withProfile { host.show(Bn11TrackingFragment.newInstance(it)) }),
            U(R.drawable.ic_f_card, R.string.util_pay, R.drawable.bg_badge_amber) { host.show(Bn12PaymentFragment()) },
            U(R.drawable.ic_f_smile, R.string.util_epds, R.drawable.bg_badge_pink, withProfile { host.show(Bn11TrackingFragment.newInstance(it)) }),
        )
        val body = listCard()
        body.orientation = LinearLayout.VERTICAL
        items.chunked(4).forEach { rowItems ->
            val row = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { u ->
                val cell = ItemUtilCellBinding.inflate(layoutInflater, row, false)
                cell.ucIcon.setImageResource(u.icon); cell.ucIcon.setBackgroundResource(u.badge)
                cell.ucIcon.imageTintList = ContextCompat.getColorStateList(requireContext(), if (u.badge == R.drawable.bg_badge_mint) R.color.mint_text else if (u.badge == R.drawable.bg_badge_amber) R.color.warn_text else R.color.teal_primary)
                cell.ucLabel.setText(u.label)
                cell.root.setOnClickListener { u.onClick() }
                row.addView(cell.root)
            }
            body.addView(row)
        }
    }

    private fun addArticle(@DrawableRes photo: Int, tag: String, title: String, meta: String, body: String) {
        val a = ItemArticleBinding.inflate(layoutInflater, b.sections, false)
        a.arPhoto.setImageResource(photo); a.arTag.text = tag; a.arTitle.text = title; a.arMeta.text = meta
        a.root.setOnClickListener { infoSheet(title, body, R.drawable.ic_f_file) }
        b.sections.addView(a.root)
    }

    /** Dải ảnh tư vấn + nút Gọi phòng khám (số lấy từ cấu hình CLINIC_PHONE). */
    private fun addCallBanner() {
        val v = layoutInflater.inflate(R.layout.card_call_banner, b.sections, false)
        v.findViewById<View>(R.id.btn_call).setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                val phone = try { TheoDoiRepository().clinicPhone().trim() } catch (_: DbException) { "" }
                if (phone.isEmpty()) infoSheet(getString(R.string.call_title), getString(R.string.call_no_phone), R.drawable.ic_f_phone)
                else startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.replace(" ", ""))))
            }
        }
        b.sections.addView(v)
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
