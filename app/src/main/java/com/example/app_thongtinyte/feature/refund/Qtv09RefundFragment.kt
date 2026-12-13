package com.example.app_thongtinyte.feature.refund

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.FormField
import com.example.app_thongtinyte.core.ui.addInfoRows
import com.example.app_thongtinyte.core.ui.addSheetAction
import com.example.app_thongtinyte.core.ui.confirmSheet
import com.example.app_thongtinyte.core.ui.formDialog
import com.example.app_thongtinyte.core.ui.promptText
import com.example.app_thongtinyte.core.ui.showSheet
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.repository.HoanPhiRepository
import com.example.app_thongtinyte.data.repository.HoanPhiRepository.Result
import com.example.app_thongtinyte.data.repository.RefundView
import com.example.app_thongtinyte.data.repository.RefundablePayment
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

/** QTV09 · Duyệt hoàn phí (tab "Hoàn phí"): chỉ duyệt khi lễ tân đã đối chiếu; từ chối bắt buộc lý do. */
class Qtv09RefundFragment : PageFragment<List<RefundView>>() {
    override val titleRes = R.string.qtv09_title
    override val showBack = false
    override val reloadOnResume = true
    override fun breadcrumb() = getString(R.string.admin_breadcrumb)
    override fun subtitle(data: List<RefundView>?) = getString(R.string.qtv09_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<RefundView> = { _, _ -> HoanPhiRepository().forAdmin() }

    override fun render(data: List<RefundView>, p: PageScope) {
        val waiting = data.count { it.status == "REQUESTED" && it.reconciled }
        p.hero(getString(R.string.qtv09_hero_label), getString(R.string.qtv09_hero_title), getString(R.string.qtv09_hero_sub, waiting), icon = R.drawable.ic_card)
        if (data.isEmpty()) p.row(getString(R.string.qtv09_none_title), getString(R.string.qtv09_none_sub), R.drawable.ic_card)
        data.forEach { r ->
            val shortChip = when (r.status) {
                "REQUESTED" -> if (r.reconciled) "Chờ duyệt" else "Chờ đối chiếu"
                "APPROVED" -> "Đã duyệt"
                "SUCCEEDED" -> "Đã hoàn"
                "REJECTED" -> "Từ chối"
                "CANCELLED" -> "Đã hủy"
                else -> r.statusLabel
            }
            val sub = "${formatVnd(r.amount)} · ${TimeUtil.formatDayMonth(r.requestedUtc)}\n${r.reason}"
            p.row(getString(R.string.rf_row_title, r.code, r.patientName), sub, R.drawable.ic_card, warn = r.status == "REQUESTED" && r.reconciled, chip = shortChip) { decide(r) }
        }
        p.row(getString(R.string.qtv09_net_title), getString(R.string.qtv09_net_body), R.drawable.ic_chart)
    }

    private fun decide(r: RefundView) {
        val rows = listOfNotNull(
            Triple(getString(R.string.rf_d_amount), getString(R.string.qtv09_amount_line, formatVnd(r.amount), formatVnd(r.paymentAmount), r.invoiceNo), R.drawable.ic_card),
            Triple(getString(R.string.rf_d_reason), r.reason, R.drawable.ic_chat),
            r.resultNote?.let { Triple(getString(R.string.rf_d_reconcile), it, R.drawable.ic_shield) },
            r.reviewNote?.let { Triple(getString(R.string.rf_d_review), it, R.drawable.ic_info) },
        )
        if (r.status != "REQUESTED") { showSheet(getString(R.string.rf_row_title, r.code, r.patientName), subtitle = r.statusLabel, icon = R.drawable.ic_card, content = { h -> addInfoRows(h, rows) }); return }
        if (!r.reconciled) { b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.qtv09_not_reconciled)); return }
        showSheet(getString(R.string.rf_row_title, r.code, r.patientName), subtitle = r.statusLabel, icon = R.drawable.ic_card, primary = R.string.qtv09_approve,
            content = { h ->
                addInfoRows(h, rows)
                addSheetAction(h, R.string.qtv09_reject, danger = true) {
                    promptText(R.string.qtv09_reject, R.string.qtv09_reject_hint, R.string.qtv09_reject, icon = R.drawable.ic_info) { n -> runRefund(b.banner, R.string.qtv09_rejected, ::reload) { me -> HoanPhiRepository().reject(me, r.id, n) } }
                }
            },
            onPrimary = { h -> h.dismiss(); runRefund(b.banner, R.string.qtv09_approved, ::reload) { me -> HoanPhiRepository().approve(me, r.id, "") } })
    }
}
