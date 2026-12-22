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
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.InvoiceView
import com.example.app_thongtinyte.data.repository.PayOutcome
import com.example.app_thongtinyte.data.repository.ThanhToanRepository
import kotlinx.coroutines.launch

private fun channelLabel(c: String) = if (c == "CASH_SIMULATED") "Tại quầy" else "VNPAY"
private fun statusLabel(s: String) = when (s) { "SUCCEEDED" -> "Thành công"; "PENDING" -> "Đang chờ"; "FAILED" -> "Thất bại"; else -> "Đã đóng" }

/** LT09 (danh sách) · Khoản thu & giao dịch: hóa đơn các ca đã hoàn tất, mới nhất trước. */
class Lt09InvoicesFragment : PageFragment<List<InvoiceView>>() {
    override val titleRes = R.string.lt09_title
    override val reloadOnResume = true
    override fun subtitle(data: List<InvoiceView>?) = getString(R.string.lt09_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<InvoiceView> = { _, _ -> ThanhToanRepository().recent("") }

    override fun render(data: List<InvoiceView>, p: PageScope) {
        p.hero(getString(R.string.lt09_hero_label), getString(R.string.lt09_hero_title), getString(R.string.lt09_hero_sub), icon = R.drawable.ic_card)
        if (data.isEmpty()) p.row(getString(R.string.lt09_none_title), getString(R.string.lt09_none_sub), R.drawable.ic_card)
        data.forEach { inv ->
            val state = if (inv.refunded) getString(R.string.bn12_refunded) else if (inv.paid) getString(R.string.bn12_paid) else if (inv.pending != null) getString(R.string.bn12_pending) else getString(R.string.lt09_unpaid)
            p.row(getString(R.string.lt09_row_title, inv.number, inv.patientName), getString(R.string.lt09_row_sub, state, formatVnd(inv.amount)), R.drawable.ic_card, warn = !inv.paid) {
                host.show(Lt09InvoiceFragment.newInstance(inv.appointmentId))
            }
        }
    }
}

/**
 * LT09 (chi tiết) · Hóa đơn của một ca: ghi nhận thu tại quầy (một khoản duy nhất), xem và đối chiếu giao dịch VNPAY,
 * đóng giao dịch treo quá 15 phút (lý do bắt buộc).
 */
class Lt09InvoiceFragment : PageFragment<InvoiceView>() {
    override val titleRes = R.string.lt09_detail_title
    override val reloadOnResume = true
    override fun subtitle(data: InvoiceView?) = data?.let { "${it.number} · ${it.patientName}" }

    override fun loader(): suspend (Context, Bundle) -> InvoiceView = { _, args ->
        ThanhToanRepository().forAppointment(args.getString("appointmentId")!!) ?: throw DbException("Ca khám này chưa lập khoản thu. Khoản thu được tạo khi bác sĩ hoàn tất ca.", DbException.Kind.OTHER)
    }

    override fun render(data: InvoiceView, p: PageScope) {
        val state = if (data.refunded) getString(R.string.bn12_refunded) else if (data.paid) getString(R.string.bn12_paid) else getString(R.string.lt09_unpaid)
        p.hero(getString(R.string.lt09_hero_label), getString(R.string.lt09_hero_title), getString(R.string.lt09_hero_sub), pill = state, icon = R.drawable.ic_card)
        p.row("${data.number} · ${data.patientName}", state, R.drawable.ic_card)
        p.row(data.serviceName, "${data.appointmentCode} · 01 dịch vụ × ${formatVnd(data.amount)}", R.drawable.ic_steth)
        p.row(getString(R.string.lt09_txn_title, data.number), if (data.txns.isEmpty()) getString(R.string.lt09_txn_none, data.number) else getString(R.string.lt09_txn_count, data.txns.size), R.drawable.ic_card)
        data.txns.forEach { t ->
            val stale = t.status == "PENDING" && System.currentTimeMillis() - t.createdUtc > 15 * 60_000L
            p.row("${t.code} · ${channelLabel(t.channel)} · ${statusLabel(t.status)}", formatVnd(t.amount) + " · " + TimeUtil.formatDateTime(t.paidUtc ?: t.createdUtc) + (t.failReason?.let { " · $it" } ?: "") + if (stale) " · " + getString(R.string.lt09_stale_hint) else "",
                R.drawable.ic_card, warn = stale) { if (stale) closeStale(t.id) }
        }
        if (!data.paid) p.button(1, R.string.lt09_cash) { askCash(data) }
        p.button(2, R.string.lt09_reconcile) { reload(); b.banner.show(FeedbackBanner.Type.INFO, getString(R.string.lt09_reconciled)) }
    }

    private fun askCash(inv: InvoiceView) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.lt09_cash).setMessage(getString(R.string.lt09_cash_msg, formatVnd(inv.amount), inv.patientName))
            .setNegativeButton(R.string.action_close, null).setPositiveButton(R.string.lt09_cash_ok) { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        when (val r = ThanhToanRepository().recordCash(SessionManager.get(requireContext()).requireUserId(), inv.id)) {
                            is PayOutcome.Paid -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.lt09_cash_done)); reload() }
                            PayOutcome.AlreadyProcessed -> { b.banner.show(FeedbackBanner.Type.INFO, getString(R.string.bn12_already)); reload() }
                            is PayOutcome.Rejected -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                            is PayOutcome.Failed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.reason)
                        }
                    } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
                }
            }.show()
    }

    private fun closeStale(paymentId: String) {
        promptText(R.string.lt09_close_title, R.string.lt09_close_hint, R.string.lt09_close_ok) { reason ->
            viewLifecycleOwner.lifecycleScope.launch {
                try {
                    when (val r = ThanhToanRepository().closeStale(SessionManager.get(requireContext()).requireUserId(), paymentId, reason)) {
                        ChangeResult.Success -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.lt09_closed)); reload() }
                        is ChangeResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                    }
                } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
            }
        }
    }

    companion object { fun newInstance(appointmentId: String) = Lt09InvoiceFragment().apply { arguments = bundleOf("appointmentId" to appointmentId) } }
}
