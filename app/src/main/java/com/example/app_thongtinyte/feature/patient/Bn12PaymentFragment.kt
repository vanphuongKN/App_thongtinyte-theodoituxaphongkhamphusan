package com.example.app_thongtinyte.feature.patient

import com.example.app_thongtinyte.core.ui.formSheet
import com.example.app_thongtinyte.core.ui.FormField
import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.payment.VnPay
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.repository.InvoiceView
import com.example.app_thongtinyte.data.repository.PayOutcome
import com.example.app_thongtinyte.data.repository.PayStart
import com.example.app_thongtinyte.data.repository.ThanhToanRepository
import kotlinx.coroutines.launch

/** BN12 · Thanh toán: hóa đơn sau khám, trạng thái giao dịch, thanh toán VNPAY Sandbox (hoặc tại quầy). */
class Bn12PaymentFragment : PageFragment<List<InvoiceView>>() {
    override val titleRes = R.string.bn12_title
    override val reloadOnResume = true
    override fun subtitle(data: List<InvoiceView>?) = getString(R.string.bn12_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<InvoiceView> = { ctx, _ -> ThanhToanRepository().forPatient(SessionManager.get(ctx).requireUserId()) }

    override fun render(data: List<InvoiceView>, p: PageScope) {
        p.hero(getString(R.string.bn12_hero_label), getString(R.string.bn12_hero_title), getString(R.string.bn12_hero_sub), icon = R.drawable.ic_card)
        if (data.isEmpty()) p.row(getString(R.string.bn12_none_title), getString(R.string.bn12_none_sub), R.drawable.ic_card)
        data.forEach { inv ->
            val state = when { inv.refunded -> getString(R.string.bn12_refunded); inv.paid -> getString(R.string.bn12_paid); inv.pending != null -> getString(R.string.bn12_pending); else -> getString(R.string.bn12_unpaid) }
            p.row(getString(R.string.bn12_row_title, inv.number, TimeUtil.formatDayMonth(inv.createdUtc), state),
                getString(R.string.bn12_row_sub, inv.serviceName, formatVnd(inv.amount)), R.drawable.ic_card, warn = !inv.paid) { if (!inv.paid) pay(inv) }
        }
        p.row(getString(R.string.bn12_refund_row), getString(R.string.bn12_refund_sub), R.drawable.ic_card) { host.show(com.example.app_thongtinyte.feature.refund.Bn13RefundFragment()) }
        p.row(getString(R.string.bn12_note_title), getString(R.string.bn12_note_body), R.drawable.ic_shield)
    }

    private fun pay(inv: InvoiceView) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = ThanhToanRepository().startVnPay(SessionManager.get(requireContext()).requireUserId(), inv.id)) {
                    is PayStart.Ready -> {
                        // giao dịch chờ được dùng lại: dựng lại URL từ chính giao dịch đó
                        val cfg = ThanhToanRepository().vnPayConfig()
                        if (cfg.simulated) host.show(SimulatedGatewayFragment.newInstance(r.txn.id, r.txn.amount))
                        else host.show(VnPayWebFragment.newInstance(r.url.ifEmpty { VnPay.buildPaymentUrl(cfg, r.txn.id, r.txn.amount, "Thanh toan hoa don ${r.txn.id}", "127.0.0.1") }))
                    }
                    PayStart.AlreadyPaid -> { b.banner.show(FeedbackBanner.Type.INFO, getString(R.string.bn12_already)); reload() }
                    PayStart.NotConfigured -> b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bn12_not_configured_title), getString(R.string.bn12_not_configured_body))
                    is PayStart.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(if (e.kind == DbException.Kind.CONNECTION) R.string.state_offline_title else R.string.state_error_title), e.userMessage) }
        }
    }
}

/**
 * Trang thanh toán VNPAY trong WebView. URL trả về (miền giả định `antam.local`) bị chặn ngay trong WebView, kiểm chữ ký rồi ghi nhận
 * đúng một lần; mở lại URL trả về không ghi thêm giao dịch.
 */
class VnPayWebFragment : Fragment() {
    private var web: WebView? = null
    private var handled = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreateView(i: android.view.LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        val w = WebView(requireContext())
        w.settings.javaScriptEnabled = true
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                val url = req.url.toString()
                if (url.startsWith(RETURN_PREFIX)) { onReturn(url); return true }
                return false
            }
        }
        web = w
        w.loadUrl(requireArguments().getString("url")!!)
        return w
    }

    private fun onReturn(url: String) {
        if (handled) return
        handled = true
        viewLifecycleOwner.lifecycleScope.launch {
            val msg = try {
                when (val r = ThanhToanRepository().handleVnPayReturn(SessionManager.get(requireContext()).requireUserId(), VnPay.parseQuery(url))) {
                    is PayOutcome.Paid -> getString(R.string.bn12_result_paid)
                    PayOutcome.AlreadyProcessed -> getString(R.string.bn12_result_already)
                    is PayOutcome.Failed -> r.reason
                    is PayOutcome.Rejected -> r.message
                }
            } catch (e: DbException) { e.userMessage }
            android.widget.Toast.makeText(requireContext(), msg, android.widget.Toast.LENGTH_LONG).show()
            parentFragmentManager.popBackStack()
        }
    }

    override fun onDestroyView() { web?.destroy(); web = null; super.onDestroyView() }

    companion object {
        const val RETURN_PREFIX = "https://antam.local/vnpay_return"
        fun newInstance(url: String) = VnPayWebFragment().apply { arguments = bundleOf("url" to url) }
    }
}

/**
 * Cổng thanh toán MÔ PHỎNG (không tiền thật): hiện mã giao dịch và để người dùng chọn kết quả. Kết quả đi qua CÙNG đường xử lý như VNPAY
 * thật (ký bằng khóa mô phỏng, kiểm chữ ký + số tiền, ghi đúng một lần), nên chống ghi trùng được kiểm tra đầy đủ.
 */
class SimulatedGatewayFragment : PageFragment<Pair<String, Long>>() {
    override val titleRes = R.string.sim_title
    override fun subtitle(data: Pair<String, Long>?) = getString(R.string.sim_subtitle)
    private var busy = false

    override fun loader(): suspend (Context, Bundle) -> Pair<String, Long> = { _, args -> args.getString("txn")!! to args.getLong("amount") }

    override fun render(data: Pair<String, Long>, p: PageScope) {
        val (txn, amount) = data
        p.hero(getString(R.string.sim_hero_label), formatVnd(amount), getString(R.string.sim_hero_sub), pill = getString(R.string.sim_code, txn), icon = R.drawable.ic_card)
        p.row(getString(R.string.sim_code, txn), getString(R.string.sim_row_sub), R.drawable.ic_info)
        // bệnh nhân không tự bấm "thành công": phải nhập thẻ thử + OTP như cổng thật; sai thì báo lỗi và giao dịch vẫn chờ
        p.button(1, R.string.sim_pay) { cardForm(txn, amount) }
        p.button(2, R.string.sim_cancel) { finish(txn, amount, "24") }
    }

    private fun cardForm(txn: String, amount: Long) {
        formSheet(getString(R.string.sim_form_title), listOf(
            FormField(R.string.sim_f_card, "", FormField.Kind.NUMBER),
            FormField(R.string.sim_f_otp, "", FormField.Kind.NUMBER),
        ), R.string.sim_confirm_pay, subtitle = getString(R.string.sim_form_hint, com.example.app_thongtinyte.core.payment.SIM_CARD, com.example.app_thongtinyte.core.payment.SIM_OTP), icon = R.drawable.ic_card,
            validate = { v -> if (v[0].filter { it.isDigit() } != com.example.app_thongtinyte.core.payment.SIM_CARD) getString(R.string.sim_err_card) else if (v[1].trim() != com.example.app_thongtinyte.core.payment.SIM_OTP) getString(R.string.sim_err_otp) else null }) {
            finish(txn, amount, "00")
        }
    }

    private fun finish(txn: String, amount: Long, code: String) {
        if (busy) return
        busy = true
        viewLifecycleOwner.lifecycleScope.launch {
            val msg = try {
                val repo = ThanhToanRepository()
                val cfg = repo.vnPayConfig()
                val raw = mapOf("vnp_TmnCode" to cfg.tmnCode, "vnp_TxnRef" to txn, "vnp_Amount" to (amount * 100).toString(), "vnp_ResponseCode" to code,
                    "vnp_TransactionStatus" to code, "vnp_TransactionNo" to "SIM" + System.currentTimeMillis().toString().takeLast(8))
                when (val r = repo.handleVnPayReturn(SessionManager.get(requireContext()).requireUserId(), raw + ("vnp_SecureHash" to VnPay.sign(cfg, raw)))) {
                    is PayOutcome.Paid -> getString(R.string.bn12_result_paid)
                    PayOutcome.AlreadyProcessed -> getString(R.string.bn12_result_already)
                    is PayOutcome.Failed -> r.reason
                    is PayOutcome.Rejected -> r.message
                }
            } catch (e: DbException) { e.userMessage }
            android.widget.Toast.makeText(requireContext(), msg, android.widget.Toast.LENGTH_LONG).show()
            parentFragmentManager.popBackStack()
        }
    }

    companion object { fun newInstance(txn: String, amount: Long) = SimulatedGatewayFragment().apply { arguments = bundleOf("txn" to txn, "amount" to amount) } }
}
