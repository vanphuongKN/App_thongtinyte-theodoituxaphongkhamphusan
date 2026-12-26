package com.example.app_thongtinyte.feature.doctor

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.promptText
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.repository.CareTask
import com.example.app_thongtinyte.data.repository.CongViecRepository
import com.example.app_thongtinyte.data.repository.EpdsCase
import com.example.app_thongtinyte.data.repository.TaskResult
import com.example.app_thongtinyte.data.repository.TheoDoiRepository
import com.example.app_thongtinyte.data.repository.Ticket
import com.example.app_thongtinyte.data.repository.TicketResult
import com.example.app_thongtinyte.data.repository.TicketThread
import com.example.app_thongtinyte.data.repository.YeuCauRepository
import com.example.app_thongtinyte.databinding.SheetTaskBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import kotlinx.coroutines.launch

/** BS10 · Kế hoạch sau khám: việc theo dõi bác sĩ giao cho một hồ sơ; xác nhận hoàn thành hoặc yêu cầu bổ sung căn cứ. */
class Bs10PlanFragment : PageFragment<List<CareTask>>() {
    override val titleRes = R.string.bs10_title
    override val reloadOnResume = true
    override fun subtitle(data: List<CareTask>?) = requireArguments().getString("profileId")

    override fun loader(): suspend (Context, Bundle) -> List<CareTask> = { ctx, args ->
        CongViecRepository().forDoctor(SessionManager.get(ctx).requireUserId(), args.getString("profileId")!!)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        childFragmentManager.setFragmentResultListener(TaskSheet.RESULT_KEY, viewLifecycleOwner) { _, _ ->
            b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bs10_saved)); reload()
        }
    }

    override fun render(data: List<CareTask>, p: PageScope) {
        val open = data.firstOrNull { it.isOpen }
        p.hero(getString(R.string.bs10_hero_label), getString(R.string.bs10_hero_title), getString(R.string.bs10_hero_sub), pill = open?.let { "${it.code} · ${it.statusLabel}" }, icon = R.drawable.ic_baby)
        if (data.isEmpty()) p.row(getString(R.string.bs10_none_title), getString(R.string.bs10_none_sub), R.drawable.ic_file)
        data.forEach { t ->
            p.row(t.title, getString(R.string.bs10_row_sub, t.code, t.statusLabel, TimeUtil.formatDateTime(t.dueUtc)) + (t.note?.let { "\n$it" } ?: ""), R.drawable.ic_file, warn = t.status == "PATIENT_REPORTED") { actions(t) }
        }
        p.button(1, R.string.bs10_new) { TaskSheet.newInstance(requireArguments().getString("profileId")!!, null).show(childFragmentManager, "task") }
    }

    private fun actions(t: CareTask) {
        if (!t.isOpen) { com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(t.title).setMessage(t.guide).setPositiveButton(R.string.action_close, null).show(); return }
        val labels = arrayOf(getString(R.string.bs10_act_edit), getString(R.string.bs10_act_confirm), getString(R.string.bs10_act_more), getString(R.string.bs10_act_cancel))
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(t.title + "\n" + t.guide.take(120)).setItems(labels) { _, i ->
            when (i) {
                0 -> TaskSheet.newInstance(requireArguments().getString("profileId")!!, t).show(childFragmentManager, "task")
                1 -> promptText(R.string.bs10_act_confirm, R.string.bs10_note_hint, R.string.bs10_confirm_ok) { n -> act { d -> CongViecRepository().confirm(d, t.id, n) } }
                2 -> promptText(R.string.bs10_act_more, R.string.bs10_more_hint, R.string.bs10_send) { n -> act { d -> CongViecRepository().requestMore(d, t.id, n) } }
                else -> promptText(R.string.bs10_act_cancel, R.string.bs10_cancel_hint, R.string.bs10_cancel_ok) { r -> act { d -> CongViecRepository().cancel(d, t.id, r) } }
            }
        }.setNegativeButton(R.string.action_close, null).show()
    }

    private fun act(block: suspend (String) -> TaskResult) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = block(SessionManager.get(requireContext()).requireUserId())) {
                    is TaskResult.Done -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bs10_saved)); reload() }
                    is TaskResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    companion object { fun newInstance(profileId: String) = Bs10PlanFragment().apply { arguments = bundleOf("profileId" to profileId) } }
}

/** Giao việc mới / sửa việc: tiêu đề, hướng dẫn, hạn (17:00 giờ VN của ngày chọn). */
class TaskSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetTaskBinding? = null
    private val b get() = _b!!
    private var dueDay: Long? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetTaskBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val args = requireArguments()
        if (savedInstanceState == null) {
            b.etTitle.setText(args.getString("title")); b.etGuide.setText(args.getString("guide"))
            dueDay = args.getLong("due", -1L).takeIf { it >= 0 }?.let { TimeUtil.vnDay(it) } ?: (DateUtil.todayVn() + 3)
        } else dueDay = savedInstanceState.getLong("due")
        if (args.getString("id") != null) b.sheetTitle.setText(R.string.bs10_sheet_edit)
        showDue()
        b.etDue.setOnClickListener { pickDue() }
        b.btnSave.setOnClickListener { save() }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putLong("due", dueDay ?: 0L) }

    private fun showDue() { b.etDue.setText(DateUtil.formatDmy(dueDay!!) + " · 17:00") }

    private fun pickDue() {
        val p = MaterialDatePicker.Builder.datePicker().setTitleText(R.string.bs10_f_due)
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointForward.now()).build()).setSelection(dueDay!! * 86_400_000L).build()
        p.addOnPositiveButtonClickListener { dueDay = Math.floorDiv(it, 86_400_000L); showDue() }
        p.show(childFragmentManager, "due")
    }

    private fun save() {
        val title = b.etTitle.text?.toString().orEmpty().trim(); val guide = b.etGuide.text?.toString().orEmpty().trim()
        b.tilTitle.error = if (title.isEmpty()) getString(R.string.bs10_err_title) else null
        b.tilGuide.error = if (guide.isEmpty()) getString(R.string.bs10_err_guide) else null
        if (b.tilTitle.error != null || b.tilGuide.error != null) return
        val dueUtc = dueDay!! * 86_400_000L - 7 * 3_600_000L + 17 * 3_600_000L
        b.btnSave.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = CongViecRepository().save(SessionManager.get(requireContext()).requireUserId(), requireArguments().getString("profileId")!!, requireArguments().getString("id"), title, guide, dueUtc)) {
                    is TaskResult.Done -> { parentFragmentManager.setFragmentResult(RESULT_KEY, bundleOf()); dismissAllowingStateLoss() }
                    is TaskResult.NotAllowed -> { b.btnSave.isEnabled = true; b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message) }
                }
            } catch (e: DbException) { b.btnSave.isEnabled = true; b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        const val RESULT_KEY = "task_saved"
        fun newInstance(profileId: String, t: CareTask?) = TaskSheet().apply {
            arguments = bundleOf("profileId" to profileId, "id" to t?.id, "title" to t?.title, "guide" to t?.guide, "due" to (t?.dueUtc ?: -1L))
        }
    }
}

/** BS11 · Yêu cầu được chuyển (tab "Yêu cầu"): chỉ yêu cầu lễ tân giao cho bác sĩ này và hồ sơ còn phân công. Có lối vào BS14. */
class Bs11RequestsFragment : PageFragment<Pair<List<Ticket>, List<EpdsCase>>>() {
    override val titleRes = R.string.bs11_title
    override val showBack = false
    override val reloadOnResume = true
    override fun breadcrumb() = getString(R.string.doctor_breadcrumb)
    override fun subtitle(data: Pair<List<Ticket>, List<EpdsCase>>?) = getString(R.string.bs11_subtitle)

    override fun loader(): suspend (Context, Bundle) -> Pair<List<Ticket>, List<EpdsCase>> = { ctx, _ ->
        val me = SessionManager.get(ctx).requireUserId()
        YeuCauRepository().inboxForDoctor(me) to TheoDoiRepository().epdsForDoctor(me)
    }

    override fun render(data: Pair<List<Ticket>, List<EpdsCase>>, p: PageScope) {
        val (tickets, epds) = data
        val alerts = epds.count { it.status == "ALERT" }
        p.hero(getString(R.string.bs11_hero_label), getString(R.string.bs11_hero_title), getString(R.string.bs11_hero_sub), icon = R.drawable.ic_chat)
        p.row(getString(R.string.bs11_epds_row), if (alerts > 0) getString(R.string.bs11_epds_alerts, alerts) else getString(R.string.bs11_epds_none), R.drawable.ic_shield, warn = alerts > 0) { host.show(Bs14EpdsFragment()) }
        if (tickets.isEmpty()) p.row(getString(R.string.bs11_none_title), getString(R.string.bs11_none_sub), R.drawable.ic_chat)
        tickets.forEach { t ->
            p.row(getString(R.string.bs11_row_title, t.code, t.patientName), getString(R.string.bs11_row_sub, t.statusLabel, t.title), R.drawable.ic_chat,
                warn = t.status != "RESOLVED" && (t.dueUtc ?: Long.MAX_VALUE) < System.currentTimeMillis()) { host.show(Bs12ThreadFragment.newInstance(t.id)) }
        }
        p.row(getString(R.string.bs11_due_title), getString(R.string.bs11_due_body), R.drawable.ic_chat)
        p.row(getString(R.string.bs11_scope_title), getString(R.string.bs11_scope_body), R.drawable.ic_chat)
    }
}

/** BS12 · Trao đổi sau khám: nội dung đầy đủ, phản hồi chuyên môn hoặc xin bệnh nhân bổ sung. */
class Bs12ThreadFragment : PageFragment<TicketThread>() {
    override val titleRes = R.string.bs12_title
    override val reloadOnResume = true
    override fun subtitle(data: TicketThread?) = data?.let { "${it.ticket.code} · ${it.ticket.patientName}" }

    override fun loader(): suspend (Context, Bundle) -> TicketThread = { ctx, args ->
        YeuCauRepository().threadForDoctor(SessionManager.get(ctx).requireUserId(), args.getString("id")!!)
            ?: throw DbException("Yêu cầu này chưa được giao cho bạn hoặc hồ sơ không còn phân công.", DbException.Kind.OTHER)
    }

    override fun render(data: TicketThread, p: PageScope) {
        val t = data.ticket
        val initials = t.patientName.trim().split(" ").filter { it.isNotEmpty() }.let { w -> (w.getOrNull(w.size - 2)?.take(1).orEmpty() + w.lastOrNull()?.take(1).orEmpty()) }.uppercase()
        p.hero(getString(R.string.bs12_hero_label, t.code), t.patientName, getString(R.string.bs12_hero_sub), pill = "${t.code} · ${t.statusLabel}", avatar = initials.ifEmpty { "?" })
        data.messages.forEach { m ->
            val mine = m.senderRole == "DOCTOR"
            p.row((if (mine) getString(R.string.bs12_you) else m.senderName) + " · " + TimeUtil.formatDateTime(m.createdUtc), m.content, if (mine) R.drawable.ic_steth else R.drawable.ic_chat, warn = m.type == "REQUEST_INFO")
        }
        if (t.status != "CANCELLED") {
            p.button(1, R.string.bs12_reply) { promptText(R.string.bs12_reply, R.string.bs12_reply_hint, R.string.bs12_send) { text -> act { d -> YeuCauRepository().replyAsDoctor(d, t.id, text) } } }
            if (t.status != "RESOLVED") p.button(2, R.string.bs12_need_info) { promptText(R.string.bs12_need_info, R.string.bs12_info_hint, R.string.bs12_send) { text -> act { d -> YeuCauRepository().requestInfo(d, t.id, text, asDoctor = true) } } }
        }
    }

    private fun act(block: suspend (String) -> TicketResult) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = block(SessionManager.get(requireContext()).requireUserId())) {
                    is TicketResult.Done -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bs12_done)); reload() }
                    is TicketResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    companion object { fun newInstance(id: String) = Bs12ThreadFragment().apply { arguments = bundleOf("id" to id) } }
}

/** BS14 · Sàng lọc tinh thần: kết quả EPDS của hồ sơ mình phụ trách, cảnh báo khẩn (câu 10) lên đầu; ghi nhận đã liên hệ. */
class Bs14EpdsFragment : PageFragment<List<EpdsCase>>() {
    override val titleRes = R.string.bs14_title
    override val reloadOnResume = true
    override fun subtitle(data: List<EpdsCase>?) = getString(R.string.bs14_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<EpdsCase> = { ctx, _ -> TheoDoiRepository().epdsForDoctor(SessionManager.get(ctx).requireUserId()) }

    override fun render(data: List<EpdsCase>, p: PageScope) {
        val alerts = data.count { it.status == "ALERT" }
        p.hero(getString(R.string.bs14_hero_label), getString(R.string.bs14_hero_title), getString(R.string.bs14_hero_sub), icon = R.drawable.ic_shield)
        if (alerts == 0) p.row(getString(R.string.bs14_none_title), getString(R.string.bs14_none_body), R.drawable.ic_info)
        data.forEach { c ->
            val sub = getString(R.string.bs14_row_sub, c.score, TimeUtil.formatDateTime(c.doneUtc), when (c.status) { "ALERT" -> getString(R.string.bs14_st_alert); "CONTACTED" -> getString(R.string.bs14_st_contacted); else -> getString(R.string.bs14_st_new) }) +
                (c.contactNote?.let { "\n$it" } ?: "")
            p.row(getString(R.string.bs14_row_title, c.patientName, c.profileId), sub, R.drawable.ic_shield, warn = c.status == "ALERT") { if (c.status == "ALERT") contact(c) }
        }
        p.row(getString(R.string.bs14_scope_title), getString(R.string.bs14_scope_body), R.drawable.ic_shield)
        p.row(getString(R.string.bs14_tool_title), getString(R.string.bs14_tool_body), R.drawable.ic_shield)
    }

    private fun contact(c: EpdsCase) {
        promptText(R.string.bs14_contact_title, R.string.bs14_contact_hint, R.string.bs14_contact_ok, message = getString(R.string.bs14_contact_msg, c.patientName)) { note ->
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    when (val r = TheoDoiRepository().markContacted(SessionManager.get(requireContext()).requireUserId(), c.id, note)) {
                        com.example.app_thongtinyte.data.repository.ChangeResult.Success -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bs14_contacted)); reload() }
                        is com.example.app_thongtinyte.data.repository.ChangeResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                    }
                } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
            }
        }
    }
}
