package com.example.app_thongtinyte.feature.patient

import android.content.Context
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.model.ThongBaoType
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.showSheet
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.ThongBao
import com.example.app_thongtinyte.data.repository.MocHenRepository
import com.example.app_thongtinyte.data.repository.ThongBaoRepository
import kotlinx.coroutines.launch

/** BN17 · Thông báo: lịch hẹn, kết quả khám, thuốc, thanh toán, việc theo dõi. Bấm một thông báo để đọc (tự đánh dấu đã đọc). */
class Bn17NotificationsFragment : PageFragment<List<ThongBao>>() {
    override val titleRes = R.string.notice_title
    override val reloadOnResume = true
    override fun subtitle(data: List<ThongBao>?) = getString(R.string.notice_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<ThongBao> = { ctx, _ ->
        ThongBaoRepository().listForUser(SessionManager.get(ctx).requireUserId(), 50)
    }

    override fun render(data: List<ThongBao>, p: PageScope) {
        val unread = data.count { !it.isRead }
        p.hero(getString(R.string.notice_hero_label), if (unread > 0) getString(R.string.notice_hero_unread, unread) else getString(R.string.notice_hero_none),
            getString(R.string.notice_hero_sub), dark = true, icon = R.drawable.ic_info)
        if (data.isEmpty()) p.row(getString(R.string.notice_none_title), getString(R.string.notice_none_sub), R.drawable.ic_info)
        data.forEach { n ->
            p.row(n.title, (n.type?.label ?: "") + " · " + TimeUtil.formatDateTime(n.scheduledUtc) + "\n" + n.body, icon(n.type), warn = !n.isRead) { open(n) }
        }
        if (unread > 0) p.button(1, R.string.notice_mark_all) { markAll() }
    }

    private fun icon(t: ThongBaoType?) = when (t) {
        ThongBaoType.APPOINTMENT -> R.drawable.ic_cal
        ThongBaoType.MEDICATION -> R.drawable.ic_pill
        ThongBaoType.PAYMENT -> R.drawable.ic_card
        ThongBaoType.CARE_TASK, ThongBaoType.FOLLOW_UP -> R.drawable.ic_chat
        else -> R.drawable.ic_info
    }

    private fun open(n: ThongBao) {
        val uid = SessionManager.get(requireContext()).requireUserId()
        if (!n.isRead) viewLifecycleOwner.lifecycleScope.launch {
            try { ThongBaoRepository().markRead(n.id, uid); reload() } catch (_: DbException) { }
        }
        val isResult = n.title.contains("Kết quả khám")
        showSheet(n.title, subtitle = (n.type?.label ?: "") + " · " + TimeUtil.formatDateTime(n.scheduledUtc), message = n.body, icon = icon(n.type),
            primary = if (isResult) R.string.notice_view_result else null,
            onPrimary = { h ->
                h.dismiss()
                viewLifecycleOwner.lifecycleScope.launch {
                    val profile = try { MocHenRepository().latestProfile(uid) } catch (_: DbException) { null }
                    if (profile != null) host.show(Bn09ResultsFragment.newInstance(profile))
                    else b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), getString(R.string.moc_no_profile))
                }
            })
    }

    private fun markAll() {
        val uid = SessionManager.get(requireContext()).requireUserId()
        viewLifecycleOwner.lifecycleScope.launch {
            try { ThongBaoRepository().markAllRead(uid); reload() }
            catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }
}
