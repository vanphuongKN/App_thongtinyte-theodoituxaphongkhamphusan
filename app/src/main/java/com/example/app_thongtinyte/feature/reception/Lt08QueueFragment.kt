package com.example.app_thongtinyte.feature.reception

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.data.model.QueueEntry
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.databinding.DialogCancelBinding
import com.example.app_thongtinyte.databinding.FragmentLt08QueueBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.google.android.material.snackbar.Snackbar

/** LT08 · Hàng đợi khám (tab "Hàng đợi"): lượt chờ hôm nay theo bác sĩ; đổi thứ tự thủ công bắt buộc ghi lý do. */
class Lt08QueueFragment : Fragment() {
    private var _b: FragmentLt08QueueBinding? = null
    private val b get() = _b!!
    private val vm: ReceptionViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentLt08QueueBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.lt08_title), getString(R.string.reception_breadcrumb), getString(R.string.lt08_subtitle))
        bindRow(b.rowScan, RowItem("scan", getString(R.string.lt08_go_scan), getString(R.string.lt08_go_scan_sub), R.drawable.ic_users))
        bindRow(b.rowPay, RowItem("pay", getString(R.string.lt08_go_pay), getString(R.string.lt08_go_pay_sub), R.drawable.ic_card))
        b.rowScan.root.setOnClickListener { host.show(Lt07CheckInFragment()) }
        b.rowPay.root.setOnClickListener { host.show(Lt09InvoicesFragment()) }
        renderHero(0)

        vm.queue.observe(viewLifecycleOwner) { render(it) }
        vm.outcome.observe(viewLifecycleOwner) { ev ->
            when (val o = ev?.consume()) {
                is CounterOutcome.Reorder -> when (val r = o.result) {
                    ChangeResult.Success -> b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.lt08_reordered))
                    is ChangeResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
                is CounterOutcome.Failed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), o.message)
                else -> Unit
            }
        }
        autoRefresh { vm.refreshQueue() }   // hàng chờ luôn khớp với các quầy / máy khác
    }

    private fun renderHero(waiting: Int) = b.hero.bind(
        getString(R.string.lt08_hero_label), getString(R.string.lt08_hero_title), getString(R.string.lt08_hero_sub),
        if (waiting == 0) getString(R.string.lt08_pill_none) else getString(R.string.lt08_pill_count, waiting),
        dark = true, icon = R.drawable.ic_users
    )

    private fun render(st: UiState<List<QueueEntry>>) {
        b.queueContainer.removeAllViews()
        b.state.render(st, onRetry = vm::reloadQueue)
        if (st is UiState.Empty) b.state.showEmpty(getString(R.string.lt08_empty_title), getString(R.string.lt08_empty_message))
        val list = (st as? UiState.Content)?.data.orEmpty()
        renderHero(list.count { it.status == "WAITING" })
        if (st !is UiState.Content) return

        // nhóm theo bác sĩ
        list.groupBy { it.doctorId }.forEach { (_, entries) ->
            val first = entries.first()
            val serving = entries.count { it.status == "IN_PROGRESS" }
            val header = TextView(requireContext()).apply {
                text = getString(R.string.lt08_doctor_header, first.doctorName, first.room ?: "") +
                    "  ·  " + getString(R.string.lt08_status_some, entries.count { it.status == "WAITING" }, serving)
                setTextAppearance(R.style.Text_Body)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(0, 8, 0, 10)
            }
            b.queueContainer.addView(header)
            entries.forEach { addEntry(it) }
        }
    }

    private fun addEntry(e: QueueEntry) {
        val row = ItemMenuRowBinding.inflate(layoutInflater, b.queueContainer, false)
        val waitMin = ((System.currentTimeMillis() - e.checkedInUtc) / 60_000L).coerceAtLeast(0).toInt()
        val title = getString(R.string.lt08_row_title, e.number, e.patientName) + if (e.priority > 0) " · " + getString(R.string.lt08_priority_badge) else ""
        val sub = if (e.status == "IN_PROGRESS") getString(R.string.lt08_row_sub_serving, e.serviceName, e.code)
        else getString(R.string.lt08_row_sub, e.serviceName, e.code, waitMin)
        bindRow(row, RowItem(e.id, title, sub, R.drawable.ic_users, warn = e.priority > 0))
        if (e.status == "WAITING") row.root.setOnClickListener { askReorder(e) }
        b.queueContainer.addView(row.root)
    }

    /** Điều phối thứ tự: bật/bỏ ưu tiên; BẮT BUỘC có lý do. */
    private fun askReorder(e: QueueEntry) {
        val dlg = DialogCancelBinding.inflate(layoutInflater)
        dlg.tilReason.hint = getString(R.string.lt08_reason_hint)
        val toPriority = if (e.priority > 0) 0 else 1
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.lt08_reorder_title) + " · " + getString(R.string.lt08_row_title, e.number, e.patientName))
            .setView(dlg.root)
            .setNegativeButton(R.string.action_close, null)
            .setPositiveButton(if (toPriority == 1) R.string.lt08_set_priority else R.string.lt08_clear_priority, null)
            .create().also { d ->
                d.setOnShowListener {
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val reason = dlg.etReason.text?.toString().orEmpty().trim()
                        if (reason.isEmpty()) dlg.tilReason.error = getString(R.string.lt08_reason_required)
                        else { d.dismiss(); vm.setPriority(e.id, toPriority, reason) }
                    }
                }
            }.show()
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
