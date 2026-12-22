package com.example.app_thongtinyte.feature.reception

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.databinding.FragmentLt02HomeBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.google.android.material.snackbar.Snackbar

/** LT02 · Tiếp nhận hôm nay (tab "Tiếp nhận"): màn trung tâm của lễ tân với các lối tắt kèm số liệu. */
class Lt02HomeFragment : Fragment() {
    private var _b: FragmentLt02HomeBinding? = null
    private val b get() = _b!!
    private val vm: ReceptionViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentLt02HomeBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val now = System.currentTimeMillis()
        b.appBar.bind(
            title = getString(R.string.lt02_title), breadcrumb = getString(R.string.reception_breadcrumb),
            subtitle = TimeUtil.formatDate(now) + " · " + if (isMorning(now)) "Ca sáng" else "Ca chiều"
        )
        row(b.rowToday, R.string.lt02_row_today, getString(R.string.lt02_row_today_none), R.drawable.ic_cal) { host.selectTab(1) }
        row(b.rowScan, R.string.lt02_row_scan, getString(R.string.lt02_row_scan_sub), R.drawable.ic_list) { host.show(Lt07CheckInFragment()) }
        row(b.rowBook, R.string.lt02_row_book, getString(R.string.lt02_row_book_sub), R.drawable.ic_cal) { host.show(Lt05PatientsFragment()) }
        row(b.rowPay, R.string.lt02_row_pay, getString(R.string.lt02_row_pay_sub), R.drawable.ic_card) { host.show(Lt09InvoicesFragment()) }
        row(b.rowRefund, R.string.lt02_row_refund, getString(R.string.lt02_row_refund_sub), R.drawable.ic_card) { host.show(com.example.app_thongtinyte.feature.refund.Lt10RefundFragment()) }
        row(b.rowContact, R.string.lt02_row_contact, getString(R.string.lt02_row_contact_sub), R.drawable.ic_phone) { host.show(Lt13ContactFragment()) }
        b.btnLogout.setOnClickListener { host.logout() }

        vm.today.observe(viewLifecycleOwner) { renderToday(it) }
        vm.queue.observe(viewLifecycleOwner) { renderHero() }
        autoRefresh { vm.refreshAll() }
        renderHero()
    }

    private fun isMorning(now: Long): Boolean = TimeUtil.formatTime(now).substringBefore(":").toInt() < 12

    private fun row(binding: ItemMenuRowBinding, @androidx.annotation.StringRes title: Int, sub: String, icon: Int, onClick: () -> Unit) {
        bindRow(binding, RowItem("r", getString(title), sub, icon))
        binding.root.setOnClickListener { onClick() }
    }

    private fun renderToday(st: UiState<List<com.example.app_thongtinyte.data.model.CounterAppointment>>) {
        val list = (st as? UiState.Content)?.data.orEmpty()
        val next = list.firstOrNull { it.status == com.example.app_thongtinyte.core.model.LichKhamStatus.BOOKED } ?: list.firstOrNull()
        val sub = next?.let { "${it.code} · ${it.patientName} · ${TimeUtil.formatTime(it.startUtc)}" } ?: getString(R.string.lt02_row_today_none)
        bindRow(b.rowToday, RowItem("today", getString(R.string.lt02_row_today), sub, R.drawable.ic_cal))
        renderHero()
    }

    private fun renderHero() {
        val now = System.currentTimeMillis()
        val count = (vm.today.value as? UiState.Content)?.data?.size ?: 0
        val waiting = (vm.queue.value as? UiState.Content)?.data?.count { it.status == "WAITING" } ?: 0
        val date = TimeUtil.formatDate(now)
        b.hero.bind(
            label = getString(if (isMorning(now)) R.string.lt02_shift_morning else R.string.lt02_shift_afternoon, date),
            title = getString(R.string.lt02_greeting, vm.staffName),
            info = getString(R.string.lt02_info, count),
            pill = if (waiting == 0) getString(R.string.lt02_waiting_none) else getString(R.string.lt02_waiting_count, waiting),
            icon = R.drawable.ic_users,
        )
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

}
