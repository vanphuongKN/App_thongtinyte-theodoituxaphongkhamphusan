package com.example.app_thongtinyte.feature.patient

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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
import com.example.app_thongtinyte.databinding.SheetNewTicketBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch

/** BN14 · Yêu cầu sau khám: danh sách yêu cầu của bệnh nhân + gửi yêu cầu mới. */
class Bn14RequestsFragment : PageFragment<List<Ticket>>() {
    override val titleRes = R.string.bn14_title
    override val reloadOnResume = true
    override fun subtitle(data: List<Ticket>?) = getString(R.string.bn14_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<Ticket> = { ctx, _ -> YeuCauRepository().listForPatient(SessionManager.get(ctx).requireUserId()) }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        childFragmentManager.setFragmentResultListener(NewTicketSheet.RESULT_KEY, viewLifecycleOwner) { _, bundle ->
            reload()
            b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bn14_sent_title), getString(R.string.bn14_sent_body))
            bundle.getString(NewTicketSheet.RESULT_ID)?.let { host.show(Bn15ThreadFragment.newInstance(it)) }
        }
    }

    override fun render(data: List<Ticket>, p: PageScope) {
        p.hero(getString(R.string.bn14_hero_label), getString(R.string.bn14_hero_title), getString(R.string.bn14_hero_sub), icon = R.drawable.ic_chat)
        if (data.isEmpty()) p.row(getString(R.string.bn14_none_title), getString(R.string.bn14_none_sub), R.drawable.ic_chat)
        data.forEach { t ->
            p.row(getString(R.string.bn14_row_title, t.code, t.title), t.statusLabel + " · " + TimeUtil.formatDayMonth(t.createdUtc),
                if (t.group == "Kết quả khám") R.drawable.ic_file else R.drawable.ic_chat) { host.show(Bn15ThreadFragment.newInstance(t.id)) }
        }
        p.row(getString(R.string.bn14_how_title), getString(R.string.bn14_how_body), R.drawable.ic_shield)
        p.button(1, R.string.bn14_send) { NewTicketSheet.newInstance(requireArguments().getString("profileId")!!).show(childFragmentManager, "new_ticket") }
    }

    companion object { fun newInstance(profileId: String) = Bn14RequestsFragment().apply { arguments = bundleOf("profileId" to profileId) } }
}

/** Gửi yêu cầu mới: chọn nhóm, tiêu đề, nội dung. Lễ tân tiếp nhận trong 4 giờ làm việc. */
class NewTicketSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetNewTicketBinding? = null
    private val b get() = _b!!
    private var group = YeuCauRepository.GROUPS.first()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetNewTicketBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        group = savedInstanceState?.getString("group") ?: group
        YeuCauRepository.GROUPS.forEach { g ->
            b.groupChips.addView((layoutInflater.inflate(R.layout.chip_filter, b.groupChips, false) as Chip).apply {
                text = g; isChecked = g == group; setOnClickListener { group = g }
            })
        }
        b.btnSend.setOnClickListener { send() }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putString("group", group) }

    private fun send() {
        val title = b.etTitle.text?.toString().orEmpty().trim()
        val body = b.etBody.text?.toString().orEmpty().trim()
        b.tilTitle.error = if (title.isEmpty()) getString(R.string.bn14_err_title) else null
        b.tilBody.error = if (body.isEmpty()) getString(R.string.bn14_err_body) else null
        if (b.tilTitle.error != null || b.tilBody.error != null) return
        b.btnSend.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = YeuCauRepository().create(SessionManager.get(requireContext()).requireUserId(), requireArguments().getString("profileId")!!, group, title, body)) {
                    is TicketResult.Done -> { parentFragmentManager.setFragmentResult(RESULT_KEY, bundleOf(RESULT_ID to r.id)); dismissAllowingStateLoss() }
                    is TicketResult.NotAllowed -> { b.btnSend.isEnabled = true; b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message) }
                }
            } catch (e: DbException) { b.btnSend.isEnabled = true; b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        const val RESULT_KEY = "ticket_created"; const val RESULT_ID = "id"
        fun newInstance(profileId: String) = NewTicketSheet().apply { arguments = bundleOf("profileId" to profileId) }
    }
}

/** BN15 · Trao đổi một yêu cầu: tình trạng, các tin nhắn, bổ sung thông tin, hủy. */
class Bn15ThreadFragment : PageFragment<TicketThread>() {
    override val titleRes = R.string.bn15_title
    override val reloadOnResume = true
    override fun subtitle(data: TicketThread?) = data?.ticket?.title

    override fun loader(): suspend (Context, Bundle) -> TicketThread = { ctx, args ->
        YeuCauRepository().threadForPatient(SessionManager.get(ctx).requireUserId(), args.getString("id")!!)
            ?: throw DbException("Không tìm thấy yêu cầu này.", DbException.Kind.OTHER)
    }

    override fun render(data: TicketThread, p: PageScope) {
        val t = data.ticket
        val initials = (t.doctorName ?: getString(R.string.bn15_clinic)).trim().split(" ").filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase()
        p.hero(getString(R.string.bn15_hero_label, t.code), t.doctorName?.let { getString(R.string.doctor_display_name, it) } ?: getString(R.string.bn15_clinic),
            getString(if (t.doctorId != null) R.string.bn15_hero_doctor else R.string.bn15_hero_clinic), avatar = initials)
        p.row(getString(R.string.bn15_status), t.code + " · " + t.statusLabel, R.drawable.ic_chat)
        data.messages.forEach { m ->
            val mine = m.senderRole == "PATIENT"
            p.row(if (mine) getString(R.string.bn15_you, TimeUtil.formatDateTime(m.createdUtc)) else m.senderName + " · " + TimeUtil.formatDateTime(m.createdUtc),
                m.content, if (m.type == "REQUEST_INFO") R.drawable.ic_info else R.drawable.ic_chat, warn = m.type == "REQUEST_INFO")
        }
        if (t.status != "CANCELLED") {
            p.button(1, R.string.bn15_supplement) {
                promptText(R.string.bn15_supplement, R.string.bn15_supplement_hint, R.string.bn15_send) { text -> act { YeuCauRepository().supplement(it, t.id, text) } }
            }
            if (t.status != "RESOLVED") p.button(2, R.string.bn15_cancel) { act { YeuCauRepository().cancel(it, t.id) } }
        }
    }

    private fun act(block: suspend (String) -> TicketResult) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = block(SessionManager.get(requireContext()).requireUserId())) {
                    is TicketResult.Done -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bn15_done)); reload() }
                    is TicketResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    companion object { fun newInstance(id: String) = Bn15ThreadFragment().apply { arguments = bundleOf("id" to id) } }
}
