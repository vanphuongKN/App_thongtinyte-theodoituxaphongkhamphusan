package com.example.app_thongtinyte.feature.reception

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.addInfoRows
import com.example.app_thongtinyte.core.ui.promptText
import com.example.app_thongtinyte.core.ui.showSheet
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.ContactItem
import com.example.app_thongtinyte.data.repository.LienHeRepository
import kotlinx.coroutines.launch

/**
 * LT13 · Lịch cần liên hệ: lịch hẹn nằm trong khung giờ bị quản trị khóa. Lễ tân liên hệ bệnh nhân, mở lịch (LT04) để dời hộ
 * khi bệnh nhân đồng ý, rồi ghi nhận kết quả. Lịch cũ được giữ cho đến khi dời.
 */
class Lt13ContactFragment : PageFragment<List<ContactItem>>() {
    companion object { fun newInstance(readOnly: Boolean) = Lt13ContactFragment().apply { arguments = androidx.core.os.bundleOf("readOnly" to readOnly) } }

    override val titleRes = R.string.lt13_title
    override val reloadOnResume = true
    override fun subtitle(data: List<ContactItem>?) = getString(R.string.lt13_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<ContactItem> = { _, _ -> LienHeRepository().list(onlyPending = false) }

    override fun render(data: List<ContactItem>, p: PageScope) {
        val pending = data.count { it.status == "PENDING" }
        p.hero(getString(R.string.lt13_hero_label), getString(R.string.lt13_hero_title), getString(R.string.lt13_hero_sub, pending), icon = R.drawable.ic_phone)
        if (data.isEmpty()) p.row(getString(R.string.lt13_none_title), getString(R.string.lt13_none_sub), R.drawable.ic_phone)
        data.forEach { c ->
            val done = c.status == "DONE"
            p.row(getString(R.string.lt13_row_title, c.appointmentCode, c.patientName), getString(R.string.lt13_row_sub, TimeUtil.formatDateTime(c.startUtc), getString(R.string.doctor_display_name, c.doctorName)) + "\n" +
                (if (done) getString(R.string.lt13_done_line, c.result.orEmpty()) else c.reason), R.drawable.ic_phone, warn = !done) { if (readOnly) detail(c) else if (!done) actions(c) }
        }
    }

    private val readOnly: Boolean get() = arguments?.getBoolean("readOnly") == true

    /** Quản trị chỉ xem: tình trạng liên hệ do lễ tân xử lý. */
    private fun detail(c: ContactItem) {
        showSheet("${c.appointmentCode} · ${c.patientName}", subtitle = getString(if (c.status == "DONE") R.string.lt13_status_done else R.string.lt13_status_pending), icon = R.drawable.ic_phone, content = { h ->
            addInfoRows(h, listOf(
                Triple(getString(R.string.lt13_d_when), TimeUtil.formatDateTime(c.startUtc) + " · " + getString(R.string.doctor_display_name, c.doctorName), R.drawable.ic_cal),
                Triple(getString(R.string.lt13_d_reason), c.reason, R.drawable.ic_info),
            ) + listOfNotNull(c.result?.let { Triple(getString(R.string.lt13_d_result), it, R.drawable.ic_phone) }))
        })
    }

    private fun actions(c: ContactItem) {
        val labels = arrayOf(getString(R.string.lt13_open), getString(R.string.lt13_done))
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(getString(R.string.lt13_actions_title, c.patientName, c.phone)).setItems(labels) { _, i ->
            if (i == 0) host.show(Lt04DetailFragment.newInstance(c.appointmentId)) else chooseChannel(c)
        }.setNegativeButton(R.string.action_close, null).show()
    }

    private fun chooseChannel(c: ContactItem) {
        val channels = LienHeRepository.CHANNELS
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.lt13_channel).setItems(channels.map { it.second }.toTypedArray()) { _, i ->
            promptText(R.string.lt13_done, R.string.lt13_result_hint, R.string.lt13_save) { result ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try {
                        when (val r = LienHeRepository().complete(SessionManager.get(requireContext()).requireUserId(), c.id, channels[i].first, result)) {
                            ChangeResult.Success -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.lt13_saved)); reload() }
                            is ChangeResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                        }
                    } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
                }
            }
        }.setNegativeButton(R.string.action_close, null).show()
    }
}
