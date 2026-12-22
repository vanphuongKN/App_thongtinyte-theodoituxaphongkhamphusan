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

/** QTV06 · Lịch làm việc: tổng quan số khung giờ 14 ngày tới của từng bác sĩ; vào QTV07 để lập ca / khóa khung. */
class Qtv06ScheduleFragment : PageFragment<List<Pair<String, List<Pair<Long, Int>>>>>() {
    override val titleRes = R.string.qtv06_title
    override val reloadOnResume = true
    override fun subtitle(data: List<Pair<String, List<Pair<Long, Int>>>>?) = getString(R.string.qtv06_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<Pair<String, List<Pair<Long, Int>>>> = { _, _ ->
        val repo = com.example.app_thongtinyte.data.repository.LichLamViecRepository()
        val today = DateUtil.todayVn()
        val doctors = DichVuRepository().allDoctors()
        val counts = repo.openSlotCounts(today, 14)
        doctors.map { d -> d.name to (0 until 14).map { today + it }.map { day -> day to (counts[d.id to day] ?: 0) } }
    }

    override fun render(data: List<Pair<String, List<Pair<Long, Int>>>>, p: PageScope) {
        p.hero(getString(R.string.qtv06_hero_label), getString(R.string.qtv06_hero_title), getString(R.string.qtv06_hero_sub), icon = R.drawable.ic_cal)
        data.forEach { (name, days) ->
            val total = days.sumOf { it.second }
            val working = days.filter { it.second > 0 }
            p.row(getString(R.string.doctor_display_name, name), getString(R.string.qtv06_row_sub, total, working.size) + if (working.isEmpty()) "" else "\n" + working.take(7).joinToString(" · ") { DateUtil.formatDmy(it.first).substring(0, 5) + " (" + it.second + ")" },
                R.drawable.ic_steth, warn = total == 0) { host.show(Qtv07ShiftFragment()) }
        }
        p.button(1, R.string.qtv06_edit) { host.show(Qtv07ShiftFragment()) }
    }
}
