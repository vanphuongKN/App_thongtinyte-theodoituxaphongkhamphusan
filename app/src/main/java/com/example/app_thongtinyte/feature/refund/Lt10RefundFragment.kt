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

/** LT10 · Xử lý hoàn phí: đối chiếu giao dịch gốc, rồi thực hiện hoàn sau khi quản trị duyệt. */
class Lt10RefundFragment : PageFragment<List<RefundView>>() {
    override val titleRes = R.string.lt10_title
    override val reloadOnResume = true
    override fun subtitle(data: List<RefundView>?) = getString(R.string.lt10_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<RefundView> = { _, _ -> HoanPhiRepository().forReception() }

    override fun render(data: List<RefundView>, p: PageScope) {
        p.hero(getString(R.string.lt10_hero_label), getString(R.string.lt10_hero_title), getString(R.string.lt10_hero_sub), icon = R.drawable.ic_card)
        if (data.isEmpty()) p.row(getString(R.string.lt10_none_title), getString(R.string.lt10_none_sub), R.drawable.ic_card)
        data.forEach { r ->
            p.row(getString(R.string.rf_row_title, r.code, r.patientName), r.line(requireContext()) + "\n" + getString(R.string.lt10_row_pay, r.invoiceNo, formatVnd(r.paymentAmount)), R.drawable.ic_card,
                warn = r.status == "APPROVED") { act(r) }
        }
    }

    private fun act(r: RefundView) {
        when {
            r.status == "REQUESTED" && !r.reconciled -> promptText(R.string.lt10_reconcile, R.string.lt10_reconcile_hint, R.string.lt10_reconcile_ok, message = getString(R.string.lt10_reconcile_msg, r.invoiceNo, formatVnd(r.paymentAmount), r.reason)) { note ->
                runRefund(b.banner, R.string.lt10_reconciled, ::reload) { me -> HoanPhiRepository().reconcile(me, r.id, note) }
            }
            r.status == "REQUESTED" -> b.banner.show(FeedbackBanner.Type.INFO, getString(R.string.lt10_wait_admin))
            r.status == "APPROVED" -> confirmSheet(getString(R.string.lt10_execute), getString(R.string.lt10_execute_msg, formatVnd(r.amount), r.patientName), R.string.lt10_execute_ok, icon = R.drawable.ic_card) {
                runRefund(b.banner, R.string.lt10_done, ::reload) { me -> HoanPhiRepository().execute(me, r.id, "") }
            }
        }
    }
}
