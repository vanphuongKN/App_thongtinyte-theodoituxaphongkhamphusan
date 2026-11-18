package com.example.app_thongtinyte.feature.reception

import android.content.Context
import android.os.Bundle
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
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.repository.Ticket
import com.example.app_thongtinyte.data.repository.TicketResult
import com.example.app_thongtinyte.data.repository.TicketThread
import com.example.app_thongtinyte.data.repository.YeuCauRepository
import kotlinx.coroutines.launch

/** LT11 · Yêu cầu sau khám (tab "Yêu cầu"): hộp thư tiếp nhận. Chỉ thấy thông tin hành chính của yêu cầu. */
class Lt11RequestsFragment : PageFragment<List<Ticket>>() {
    override val titleRes = R.string.lt11_title
    override val showBack = false
    override val reloadOnResume = true
    override fun breadcrumb() = getString(R.string.reception_breadcrumb)
    override fun subtitle(data: List<Ticket>?) = getString(R.string.lt11_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<Ticket> = { _, _ -> YeuCauRepository().inbox() }

    override fun render(data: List<Ticket>, p: PageScope) {
        p.hero(getString(R.string.lt11_hero_label), getString(R.string.lt11_hero_title), getString(R.string.lt11_hero_sub), icon = R.drawable.ic_chat)
        if (data.isEmpty()) p.row(getString(R.string.lt11_none_title), getString(R.string.lt11_none_sub), R.drawable.ic_chat)
        data.forEach { t ->
            p.row(getString(R.string.lt11_row_title, t.code, t.patientName), getString(R.string.lt11_row_sub, t.statusLabel, t.group), R.drawable.ic_chat,
                warn = t.status == "NEW" && (t.dueUtc ?: Long.MAX_VALUE) < System.currentTimeMillis()) { host.show(Lt12HandleFragment.newInstance(t.id)) }
        }
        p.row(getString(R.string.lt11_scope_title), getString(R.string.lt11_scope_body), R.drawable.ic_chat)
        p.row(getString(R.string.lt11_route_title), getString(R.string.lt11_route_body), R.drawable.ic_chat)
        p.row(getString(R.string.lt11_due_title), getString(R.string.lt11_due_body), R.drawable.ic_chat)
    }
}

/**
 * LT12 · Xử lý yêu cầu: lễ tân đọc nội dung tiếp nhận (chỉ khi chưa chuyển), trả lời thủ tục bằng mẫu hoặc tự soạn,
 * xin bổ sung, hoặc chuyển bác sĩ phụ trách. Sau khi chuyển lễ tân không đọc được nội dung chuyên môn.
 */
class Lt12HandleFragment : PageFragment<TicketThread>() {
    override val titleRes = R.string.lt12_title
    override val reloadOnResume = true
    override fun subtitle(data: TicketThread?) = data?.let { "${it.ticket.code} · ${it.ticket.patientName} · ${it.ticket.profileId}" }

    override fun loader(): suspend (Context, Bundle) -> TicketThread = { _, args ->
        YeuCauRepository().intake(args.getString("id")!!) ?: throw DbException("Không tìm thấy yêu cầu này.", DbException.Kind.OTHER)
    }

    override fun render(data: TicketThread, p: PageScope) {
        val t = data.ticket
        val initials = t.patientName.trim().split(" ").filter { it.isNotEmpty() }.let { w -> (w.getOrNull(w.size - 2)?.take(1).orEmpty() + w.lastOrNull()?.take(1).orEmpty()) }.uppercase()
        p.hero(getString(R.string.lt12_hero_label, t.code), "${t.patientName} · ${t.profileId}", getString(R.string.lt12_hero_sub), pill = "${t.code} · ${t.statusLabel}", avatar = initials.ifEmpty { "?" })
        p.row(getString(R.string.lt12_status), "${t.code} · ${t.statusLabel}", R.drawable.ic_info)
        val routed = t.doctorId != null
        if (routed) {
            p.row(getString(R.string.lt12_routed_title, getString(R.string.doctor_display_name, t.doctorName.orEmpty())), getString(R.string.lt12_routed_body), R.drawable.ic_shield, warn = true)
            return
        }
        data.messages.forEach { m ->
            val staff = m.senderRole != "PATIENT"
            p.row(if (staff) m.senderName else getString(R.string.lt12_intake) + " · " + TimeUtil.formatDateTime(m.createdUtc), m.content, if (staff) R.drawable.ic_chat else R.drawable.ic_users)
        }
        p.button(1, R.string.lt12_route) { route(t) }
        p.button(2, R.string.lt12_template) { pickTemplate(t) }
        p.button(3, R.string.lt12_reply) { promptText(R.string.lt12_reply, R.string.lt12_reply_hint, R.string.lt12_send) { act { s -> YeuCauRepository().replyAdmin(s, t.id, it) } } }
        p.button(4, R.string.lt12_need_info) { promptText(R.string.lt12_need_info, R.string.lt12_info_hint, R.string.lt12_send) { act { s -> YeuCauRepository().requestInfo(s, t.id, it, asDoctor = false) } } }
    }

    private fun route(t: Ticket) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.lt12_route_title).setMessage(R.string.lt12_route_msg)
            .setNegativeButton(R.string.action_close, null).setPositiveButton(R.string.lt12_route) { _, _ -> act { s -> YeuCauRepository().routeToDoctor(s, t.id) } }.show()
    }

    private fun pickTemplate(t: Ticket) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val list = YeuCauRepository().templates()
                if (list.isEmpty()) { b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.lt12_no_template)); return@launch }
                com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.lt12_template)
                    .setItems(list.map { it.second }.toTypedArray()) { _, i -> promptText(R.string.lt12_template, R.string.lt12_reply_hint, R.string.lt12_send, initial = list[i].third) { text -> act { s -> YeuCauRepository().replyAdmin(s, t.id, text) } } }
                    .setNegativeButton(R.string.action_close, null).show()
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    private fun act(block: suspend (String) -> TicketResult) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = block(SessionManager.get(requireContext()).requireUserId())) {
                    is TicketResult.Done -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.lt12_done)); reload() }
                    is TicketResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    companion object { fun newInstance(id: String) = Lt12HandleFragment().apply { arguments = bundleOf("id" to id) } }
}
