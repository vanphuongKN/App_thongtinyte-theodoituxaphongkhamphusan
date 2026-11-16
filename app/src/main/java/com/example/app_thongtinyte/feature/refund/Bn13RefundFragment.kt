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

/** BN13 · Hoàn phí: giao dịch có thể xin hoàn, các yêu cầu đã gửi và trạng thái. */
class Bn13RefundFragment : PageFragment<Triple<List<RefundablePayment>, List<RefundView>, Int>>() {
    override val titleRes = R.string.bn13_title
    override val reloadOnResume = true
    override fun subtitle(data: Triple<List<RefundablePayment>, List<RefundView>, Int>?) = getString(R.string.bn13_subtitle)

    override fun loader(): suspend (Context, Bundle) -> Triple<List<RefundablePayment>, List<RefundView>, Int> = { ctx, _ ->
        val me = SessionManager.get(ctx).requireUserId()
        val days = com.example.app_thongtinyte.data.repository.CauHinhRepository().getInt("REFUND_WINDOW_DAYS", 7)
        val repo = HoanPhiRepository()
        Triple(repo.refundableForApp(me, days), repo.forPatient(me), repo.cashPaymentCount(me))
    }

    override fun render(data: Triple<List<RefundablePayment>, List<RefundView>, Int>, p: PageScope) {
        val (payments, requests, cash) = data
        p.hero(getString(R.string.bn13_hero_label), getString(R.string.bn13_hero_title), getString(R.string.bn13_hero_sub), icon = R.drawable.ic_card)
        if (payments.isEmpty() && requests.isEmpty()) p.row(getString(R.string.bn13_none_title), getString(R.string.bn13_none_sub), R.drawable.ic_card)
        payments.filter { !it.hasActive && it.refundable > 0 }.forEach { pay ->
            p.row(getString(R.string.bn13_pay_title, pay.invoiceNo), getString(R.string.bn13_pay_sub, formatVnd(pay.paid), formatVnd(pay.refundable)), R.drawable.ic_card) { ask(pay) }
        }
        requests.forEach { r ->
            p.row(getString(R.string.rf_row_title, r.code, r.invoiceNo), r.line(requireContext()) + (r.reviewNote?.let { "\n$it" } ?: ""), R.drawable.ic_card, warn = r.status == "REJECTED") {
                showSheet(r.code, subtitle = r.statusLabel, icon = R.drawable.ic_card, content = { h ->
                    addInfoRows(h, listOfNotNull(
                        Triple(getString(R.string.rf_d_amount), formatVnd(r.amount) + " · " + r.invoiceNo, R.drawable.ic_card),
                        Triple(getString(R.string.rf_d_reason), r.reason, R.drawable.ic_chat),
                        r.reviewNote?.let { Triple(getString(R.string.rf_d_review), it, R.drawable.ic_shield) },
                    ))
                }, primary = if (r.status == "REQUESTED") R.string.bn13_cancel else null, danger = true, onPrimary = { h ->
                    h.dismiss(); runRefund(b.banner, R.string.bn13_cancelled, ::reload) { me -> HoanPhiRepository().cancel(me, r.id) }
                })
            }
        }
        if (cash > 0) p.row(getString(R.string.bn13_cash_title), getString(R.string.bn13_cash_body, cash), R.drawable.ic_info)
        p.row(getString(R.string.bn13_how_title), getString(R.string.bn13_how_body), R.drawable.ic_shield)
    }

    private fun ask(pay: RefundablePayment) {
        // số tiền cố định = toàn bộ số còn hoàn được; hoàn một phần do lễ tân / quản trị quyết định
        formDialog(R.string.bn13_ask_title_plain, listOf(
            FormField(R.string.bn13_f_reason, "", FormField.Kind.MULTILINE),
        ), R.string.bn13_send, message = getString(R.string.bn13_ask_msg_full, pay.invoiceNo, formatVnd(pay.refundable)), icon = R.drawable.ic_card) { v ->
            runRefund(b.banner, R.string.bn13_sent, ::reload) { me ->
                val days = com.example.app_thongtinyte.data.repository.CauHinhRepository().getInt("REFUND_WINDOW_DAYS", 7)
                HoanPhiRepository().requestFull(me, pay.paymentId, v[0], days)
            }
        }
    }
}
