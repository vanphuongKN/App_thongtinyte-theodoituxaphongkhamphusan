package com.example.app_thongtinyte.feature.doctor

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
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.google.android.material.snackbar.Snackbar

/** BS02 · Hôm nay của bác sĩ (tab "Khám bệnh"): ca làm, lối tắt tới hàng đợi, hồ sơ phụ trách. */
class Bs02HomeFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: DoctorViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bs02_title), getString(R.string.doctor_breadcrumb))
        b.hero.visibility = View.VISIBLE
        b.btnSecondary.visibility = View.VISIBLE
        b.btnSecondary.setText(R.string.logout)
        b.btnSecondary.setOnClickListener { host.logout() }

        vm.doctor.observe(viewLifecycleOwner) { render() }
        vm.shift.observe(viewLifecycleOwner) { render() }
        vm.queue.observe(viewLifecycleOwner) { render() }
        vm.profiles.observe(viewLifecycleOwner) { render() }
        vm.notice.observe(viewLifecycleOwner) { ev -> ev?.consume()?.let { b.banner.show(it.type, it.title, it.message) } }
        if (savedInstanceState == null) { vm.reloadInfo(); vm.reloadProfiles() }
        autoRefresh { vm.refreshQueue(); vm.refreshInfo() }   // số người đang chờ luôn mới
        render()
    }

    private fun render() {
        val now = System.currentTimeMillis()
        val doc = vm.doctor.value
        val shift = vm.shift.value
        val waiting = (vm.queue.value as? UiState.Content)?.data?.count { it.queueStatus == "WAITING" } ?: 0
        val name = doc?.name ?: ""
        val morning = TimeUtil.formatTime(now).substringBefore(":").toInt() < 12
        b.appBar.setSubtitle(getString(R.string.bs02_subtitle, name, doc?.room.orEmpty()).trim(' ', '·'))

        val range = if (shift?.second != null && shift.third != null) TimeUtil.formatRange(shift.second!!, shift.third!!) else null
        b.hero.bind(
            label = getString(R.string.bs02_shift_label, getString(if (morning) R.string.bs02_shift_morning else R.string.bs02_shift_afternoon), (doc?.room ?: "").uppercase()),
            title = getString(R.string.bs02_greeting, name.ifEmpty { "…" }),
            info = listOfNotNull(doc?.specialty, range).joinToString(" · "),
            pill = if (waiting == 0) getString(R.string.bs02_waiting_none) else getString(R.string.bs02_waiting_count, waiting),
            avatar = doc?.initials ?: "…",
        )

        b.container.removeAllViews()
        row(RowItem("sch", getString(R.string.bs02_row_schedule), shift?.first?.takeIf { it > 0 }?.let { getString(R.string.bs02_row_schedule_sub, it) }
            ?: getString(R.string.bs02_row_schedule_none), R.drawable.ic_cal)) { host.selectTab(1) }
        row(RowItem("queue", getString(R.string.bs02_row_queue), getString(R.string.bs02_row_queue_sub), R.drawable.ic_users)) {
            host.show(Bs04QueueFragment())
        }
        val first = (vm.profiles.value as? UiState.Content)?.data?.firstOrNull()
        val sub = first?.let { (p, patient) ->
            listOfNotNull(patient, p.id.takeLast(6), PregnancyUtil.gestationalAge(p.lmpDay)?.toString()).joinToString(" · ")
        } ?: getString(R.string.bs02_row_profiles_none)
        row(RowItem("profiles", getString(R.string.bs02_row_profiles), sub, R.drawable.ic_info)) { host.selectTab(2) }
        row(RowItem("plan", getString(R.string.bs02_row_plan), getString(R.string.bs02_row_plan_sub), R.drawable.ic_file)) { host.selectTab(2) }
    }

    private fun row(item: RowItem, onClick: () -> Unit) {
        val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
        bindRow(r, item)
        r.root.setOnClickListener { onClick() }
        b.container.addView(r.root)
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
