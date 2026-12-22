package com.example.app_thongtinyte.feature.doctor

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.data.model.DoctorCase
import com.example.app_thongtinyte.data.repository.StartResult
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding

/** BS04 · Hàng đợi khám: lượt của bác sĩ đã được lễ tân check-in; xem hồ sơ trước khám, bắt đầu / tiếp tục khám. */
class Bs04QueueFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: DoctorViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bs04_title), subtitle = getString(R.string.bs04_subtitle), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE
        renderHero(0)

        vm.queue.observe(viewLifecycleOwner) { render(it) }
        vm.start.observe(viewLifecycleOwner) { ev ->
            val o = ev?.consume() ?: return@observe
            when (val r = o.result) {
                StartResult.Started, StartResult.Resumed -> host.show(Bs06ExamFragment.newInstance(o.appointmentId))
                is StartResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.state_error_title), r.message)
                null -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_offline_title), o.error.orEmpty())
            }
        }
        autoRefresh { vm.refreshQueue() }   // ca mới được lễ tân check-in hiện ra không cần tự tải lại
    }

    private fun renderHero(waiting: Int) = b.hero.bind(
        getString(R.string.bs04_hero_label), getString(R.string.bs04_hero_title), getString(R.string.bs04_hero_sub),
        pill = if (waiting == 0) getString(R.string.bs02_waiting_none) else getString(R.string.bs02_waiting_count, waiting),
        icon = R.drawable.ic_users,
    )

    private fun render(st: UiState<List<DoctorCase>>) {
        b.container.removeAllViews()
        b.btnPrimary.visibility = View.GONE
        b.state.render(st, onRetry = vm::reloadQueue)
        if (st is UiState.Empty) {
            b.state.showEmpty(getString(R.string.bs04_empty_title), getString(R.string.bs04_empty_message))
            b.btnPrimary.visibility = View.VISIBLE
            b.btnPrimary.setText(R.string.bs04_back_overview)
            b.btnPrimary.setOnClickListener { host.selectTab(0) }
        }
        val list = (st as? UiState.Content)?.data.orEmpty()
        renderHero(list.count { it.queueStatus == "WAITING" })
        list.forEach { addRow(it) }
    }

    private fun addRow(c: DoctorCase) {
        val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
        val serving = c.status == LichKhamStatus.IN_PROGRESS
        val age = PregnancyUtil.gestationalAge(c.lmpDay)?.toString()
        val title = getString(R.string.bs04_row_title, c.queueNo ?: 0, c.patientName) +
            (if (c.priority > 0) " · " + getString(R.string.bs04_row_priority) else "")
        val sub = listOfNotNull(age, c.serviceName, if (serving) getString(R.string.bs04_row_serving) else c.code).joinToString(" · ")
        bindRow(r, RowItem(c.appointmentId, title, sub, R.drawable.ic_users, warn = c.priority > 0))
        r.root.setOnClickListener { askAction(c, serving) }
        b.container.addView(r.root)
    }

    private fun askAction(c: DoctorCase, serving: Boolean) {
        val labels = arrayOf(
            getString(R.string.bs04_action_profile),
            getString(if (serving) R.string.bs04_action_resume else R.string.bs04_action_start),
        )
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.bs04_row_title, c.queueNo ?: 0, c.patientName))
            .setItems(labels) { _, which ->
                if (which == 0) host.show(Bs05ProfileFragment.newInstance(c.profileId)) else vm.startExam(c.appointmentId)
            }
            .setNegativeButton(R.string.action_close, null)
            .show()
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
