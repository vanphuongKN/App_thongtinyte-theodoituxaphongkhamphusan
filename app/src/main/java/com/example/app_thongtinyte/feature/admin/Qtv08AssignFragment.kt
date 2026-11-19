package com.example.app_thongtinyte.feature.admin

import android.content.Context
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.ChoiceItem
import com.example.app_thongtinyte.core.ui.FormField
import com.example.app_thongtinyte.core.ui.checkSheet
import com.example.app_thongtinyte.core.ui.chooseSheet
import com.example.app_thongtinyte.core.ui.confirmSheet
import com.example.app_thongtinyte.core.ui.infoSheet
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.formDialog
import com.example.app_thongtinyte.core.ui.promptText
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.StaffAccount
import com.example.app_thongtinyte.data.repository.AdminMedicine
import com.example.app_thongtinyte.data.repository.AdminOverview
import com.example.app_thongtinyte.data.repository.AdminResult
import com.example.app_thongtinyte.data.repository.AdminService
import com.example.app_thongtinyte.data.repository.AdminSpecialty
import com.example.app_thongtinyte.data.repository.AssignmentRow
import com.example.app_thongtinyte.data.repository.AuditRow
import com.example.app_thongtinyte.data.repository.ConfigItem
import com.example.app_thongtinyte.data.repository.DichVuRepository
import com.example.app_thongtinyte.data.repository.QuanTriRepository
import com.example.app_thongtinyte.data.repository.TaiKhoanRepository
import com.example.app_thongtinyte.feature.refund.Qtv09RefundFragment
import kotlinx.coroutines.launch

/** QTV08 · Phân công bác sĩ: hồ sơ chưa có người phụ trách / có đề nghị lên đầu; đổi người cần lý do, giữ lịch sử. */
class Qtv08AssignFragment : PageFragment<List<AssignmentRow>>() {
    override val titleRes = R.string.qtv08_title
    override val reloadOnResume = true
    override fun subtitle(data: List<AssignmentRow>?) = getString(R.string.qtv08_subtitle)
    override fun loader(): suspend (Context, Bundle) -> List<AssignmentRow> = { _, _ -> QuanTriRepository().assignments() }

    override fun render(data: List<AssignmentRow>, p: PageScope) {
        p.hero(getString(R.string.qtv08_hero_label), getString(R.string.qtv08_hero_title), getString(R.string.qtv08_hero_sub), icon = R.drawable.ic_user)
        if (data.isEmpty()) p.row(getString(R.string.qtv08_none), getString(R.string.qtv08_none_sub), R.drawable.ic_user)
        data.forEach { r ->
            p.row("${r.patientName} · ${r.profileName}", r.doctorName?.let { getString(R.string.qtv08_current, getString(R.string.doctor_display_name, it), r.sinceUtc?.let(TimeUtil::formatDate).orEmpty()) } ?: getString(R.string.qtv08_unassigned),
                R.drawable.ic_user, warn = r.doctorId == null) { pick(r) }
        }
    }

    private fun pick(r: AssignmentRow) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val doctors = DichVuRepository().allDoctors().filter { it.id != r.doctorId }
                chooseSheet(getString(R.string.qtv08_pick, r.profileName), doctors.map { ChoiceItem(getString(R.string.doctor_display_name, it.name), listOfNotNull(it.specialty, it.room).joinToString(" · "), R.drawable.ic_steth) },
                    subtitle = r.patientName, icon = R.drawable.ic_user) { i ->
                    promptText(R.string.qtv08_reason_title, R.string.qtv08_reason_hint, R.string.qtv08_assign, message = getString(R.string.qtv08_reason_msg, getString(R.string.doctor_display_name, doctors[i].name), r.patientName), icon = R.drawable.ic_user) { reason ->
                        runAdmin(b.banner, R.string.qtv08_done, ::reload) { me -> QuanTriRepository().assign(me, r.profileId, doctors[i].id, reason) }
                    }
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }
}
