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

/** QTV13 · Nhật ký hoạt động: 100 thao tác gần nhất, lọc theo người / đối tượng / hành động. Chỉ đọc. */
class Qtv13AuditFragment : PageFragment<List<AuditRow>>() {
    override val titleRes = R.string.qtv13_title
    override fun subtitle(data: List<AuditRow>?) = requireArguments().getString("q").orEmpty().ifEmpty { getString(R.string.qtv13_subtitle) }
    override fun loader(): suspend (Context, Bundle) -> List<AuditRow> = { _, args -> QuanTriRepository().audit(args.getString("q").orEmpty()) }

    override fun render(data: List<AuditRow>, p: PageScope) {
        p.hero(getString(R.string.qtv13_hero_label), getString(R.string.qtv13_hero_title), getString(R.string.qtv13_hero_sub), icon = R.drawable.ic_list)
        if (data.isEmpty()) p.row(getString(R.string.qtv13_none), getString(R.string.qtv13_none_sub), R.drawable.ic_info)
        data.forEach { a -> p.row("${a.action} · ${a.objectName}", "${a.actor} · ${TimeUtil.formatDateTime(a.createdUtc)}\n${a.objectId}" + (a.reason?.let { "\n$it" } ?: ""), R.drawable.ic_list) }
        p.button(1, R.string.qtv13_filter) {
            promptText(R.string.qtv13_filter, R.string.qtv13_filter_hint, R.string.qtv13_apply) { q -> parentFragmentManager.popBackStack(); host.show(newInstance(q)) }
        }
    }

    companion object { fun newInstance(q: String) = Qtv13AuditFragment().apply { arguments = bundleOf("q" to q) } }
}
