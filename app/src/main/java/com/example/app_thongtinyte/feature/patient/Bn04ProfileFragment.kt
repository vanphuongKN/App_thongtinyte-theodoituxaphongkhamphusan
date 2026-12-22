package com.example.app_thongtinyte.feature.patient

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.SectionBuilder
import com.example.app_thongtinyte.core.ui.Tone
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.repository.HoSoThaiKyRepository
import com.example.app_thongtinyte.data.repository.InvoiceView
import com.example.app_thongtinyte.data.repository.MocHenRepository
import com.example.app_thongtinyte.data.repository.ThanhToanRepository
import com.example.app_thongtinyte.data.repository.ThongBaoRepository
import com.example.app_thongtinyte.databinding.CardAccountBinding
import com.example.app_thongtinyte.databinding.FragmentTabPageBinding
import com.example.app_thongtinyte.databinding.CardBillBinding
import kotlinx.coroutines.launch

/** Dữ liệu tab Cá nhân. */
private data class AccountData(
    val name: String, val code: String, val profileCount: Int, val profileId: String?, val unread: Int,
    val unpaid: InvoiceView?, val openMoc: Int,
)

/**
 * BN04 · Cá nhân (Figma UX 03 · P04): thẻ tài khoản, hóa đơn chưa thanh toán, nhóm Liên lạc / Thanh toán / Tài khoản & cài đặt, đăng xuất.
 */
class Bn04ProfileFragment : Fragment() {
    private var _b: FragmentTabPageBinding? = null
    private val b get() = _b!!
    private val host get() = requireActivity() as BaseRoleActivity
    private lateinit var ui: SectionBuilder

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentTabPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        ui = SectionBuilder(this, b.sections)
        b.brand.bind(getString(R.string.bn04_title), getString(R.string.bn04_header_sub),
            onBell = { host.show(Bn17NotificationsFragment()) }, onAvatar = null)
    }

    override fun onResume() { super.onResume(); load() }

    private fun load() {
        val ctx = requireContext().applicationContext
        val session = SessionManager.get(ctx).current() ?: return
        if (b.sections.childCount == 0) b.state.render(com.example.app_thongtinyte.core.ui.UiState.Loading)
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val profiles = HoSoThaiKyRepository().listForPatient(session.userId)
                val unread = ThongBaoRepository().unreadCount(session.userId)
                val unpaid = ThanhToanRepository().forPatient(session.userId).firstOrNull { !it.paid }
                val moc = MocHenRepository().forPatient(session.userId).count { it.isOpen }
                b.state.hide()
                render(AccountData(session.fullName, session.userId, profiles.size, (profiles.firstOrNull { it.confirmed } ?: profiles.firstOrNull())?.id, unread, unpaid, moc))
            } catch (e: DbException) {
                b.state.render(com.example.app_thongtinyte.core.ui.UiState.Error(e.userMessage, e.kind == DbException.Kind.CONNECTION), onRetry = ::load)
            }
        }
    }

    private fun render(d: AccountData) {
        if (_b == null) return
        b.brand.setUnread(d.unread)
        ui.clear()

        val acc = CardAccountBinding.inflate(layoutInflater, b.sections, false)
        acc.acName.text = d.name
        acc.acMeta.text = getString(R.string.bn04_code, d.code)
        acc.acChip.text = getString(R.string.bn04_profiles, d.profileCount)
        b.sections.addView(acc.root)

        d.unpaid?.let { inv ->
            val bill = CardBillBinding.inflate(layoutInflater, b.sections, false)
            bill.bnTitle.text = inv.serviceName + " · " + formatVnd(inv.amount)
            bill.btnPay.setOnClickListener { host.show(Bn12PaymentFragment()) }
            (bill.root.layoutParams as ViewGroup.MarginLayoutParams).topMargin = ui.dp(14)
            b.sections.addView(bill.root)
        }

        ui.section(getString(R.string.bn04_g_contact))
        ui.card().let { c ->
            ui.row(c, R.drawable.ic_f_bell, getString(R.string.notice_title),
                if (d.unread > 0) getString(R.string.bn04_unread, d.unread) else getString(R.string.bn04_read_all),
                chip = d.unread.takeIf { it > 0 }?.toString()) { host.show(Bn17NotificationsFragment()) }
            ui.row(c, R.drawable.ic_f_chat, getString(R.string.bn04_ask_row), getString(R.string.bn04_ask_sub)) {
                val id = d.profileId
                if (id == null) b.banner.show(com.example.app_thongtinyte.core.ui.FeedbackBanner.Type.WARNING, getString(R.string.bn04_no_profile)) else host.show(Bn14RequestsFragment.newInstance(id))
            }
            ui.row(c, R.drawable.ic_f_monitor, getString(R.string.moc_title), if (d.openMoc > 0) getString(R.string.bn04_moc_n, d.openMoc) else getString(R.string.moc_subtitle), Tone.MINT) { host.show(Bn16MocFragment.forPatient()) }
        }

        ui.section(getString(R.string.bn04_g_pay))
        ui.card().let { c ->
            ui.row(c, R.drawable.ic_f_card, getString(R.string.bn04_pay_row), getString(R.string.bn04_pay_sub), Tone.AMBER) { host.show(Bn12PaymentFragment()) }
            ui.row(c, R.drawable.ic_f_swap, getString(R.string.bn03_s_refund), getString(R.string.bn04_refund_sub), Tone.AMBER) { host.show(com.example.app_thongtinyte.feature.refund.Bn13RefundFragment()) }
        }

        ui.section(getString(R.string.bn04_g_account))
        ui.card().let { c ->
            ui.row(c, R.drawable.ic_f_heart, getString(R.string.bn04_profile_row), getString(R.string.bn04_profile_sub), Tone.MINT) { host.selectTab(2) }
            ui.row(c, R.drawable.ic_f_pill, getString(R.string.bn04_remind_row), getString(R.string.bn04_remind_sub), Tone.MINT) {
                val id = d.profileId
                if (id == null) b.banner.show(com.example.app_thongtinyte.core.ui.FeedbackBanner.Type.WARNING, getString(R.string.bn04_no_profile)) else host.show(Bn10RxFragment.newInstance(id))
            }
        }

        val logout = layoutInflater.inflate(R.layout.btn_logout, b.sections, false)
        logout.setOnClickListener { host.logout() }
        (logout.layoutParams as ViewGroup.MarginLayoutParams).topMargin = ui.dp(18)
        b.sections.addView(logout)
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
