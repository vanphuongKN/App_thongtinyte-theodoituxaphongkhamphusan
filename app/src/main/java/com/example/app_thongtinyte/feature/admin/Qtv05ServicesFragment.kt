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

/** QTV05 · Dịch vụ & bảng giá: thêm/sửa dịch vụ, đổi giá (không ảnh hưởng hóa đơn cũ), bật/tắt, chọn bác sĩ thực hiện. */
class Qtv05ServicesFragment : PageFragment<List<AdminService>>() {
    override val titleRes = R.string.qtv05_title
    override val reloadOnResume = true
    override fun subtitle(data: List<AdminService>?) = getString(R.string.qtv05_subtitle)
    override fun loader(): suspend (Context, Bundle) -> List<AdminService> = { _, _ -> QuanTriRepository().services() }

    override fun render(data: List<AdminService>, p: PageScope) {
        p.hero(getString(R.string.qtv05_hero_label), getString(R.string.qtv05_hero_title), getString(R.string.qtv05_hero_sub), icon = R.drawable.ic_steth)
        data.forEach { s ->
            p.row(s.name + if (s.active) "" else " (" + getString(R.string.qtv10_off) + ")", getString(R.string.qtv05_row_sub, formatVnd(s.price), s.minutes, s.doctorCount), R.drawable.ic_steth, warn = !s.active) { actions(s) }
        }
        p.button(1, R.string.qtv05_new) { edit(null) }
    }

    private fun actions(s: AdminService) {
        val items = listOf(
            ChoiceItem(getString(R.string.qtv05_edit), getString(R.string.qtv05_edit_sub), R.drawable.ic_file),
            ChoiceItem(getString(R.string.qtv05_doctors), getString(R.string.qtv05_doctors_sub), R.drawable.ic_users),
            ChoiceItem(getString(if (s.active) R.string.qtv05_disable else R.string.qtv05_enable), getString(if (s.active) R.string.qtv05_off_sub else R.string.qtv05_on_sub), R.drawable.ic_settings, warn = s.active),
        )
        chooseSheet(s.name, items, subtitle = getString(R.string.qtv05_row_sub, formatVnd(s.price), s.minutes, s.doctorCount), icon = R.drawable.ic_steth) { i ->
            when (i) { 0 -> edit(s); 1 -> doctors(s); else -> runAdmin(b.banner, R.string.qtv05_saved, ::reload) { me -> QuanTriRepository().setServiceActive(me, s.id, !s.active) } }
        }
    }

    private fun edit(s: AdminService?) {
        formDialog(if (s == null) R.string.qtv05_new else R.string.qtv05_edit, listOf(
            FormField(R.string.qtv05_f_name, s?.name.orEmpty()), FormField(R.string.qtv05_f_desc, s?.description.orEmpty(), required = false),
            FormField(R.string.qtv05_f_price, s?.price?.toString().orEmpty(), FormField.Kind.NUMBER), FormField(R.string.qtv05_f_minutes, (s?.minutes ?: 30).toString(), FormField.Kind.NUMBER),
        ), R.string.qtv05_save) { v ->
            runAdmin(b.banner, R.string.qtv05_saved, ::reload) { me -> QuanTriRepository().saveService(me, s?.id, v[0], v[1].ifEmpty { null }, v[2].toLongOrNull() ?: -1L, v[3].toIntOrNull() ?: 0) }
        }
    }

    private fun doctors(s: AdminService) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val links = QuanTriRepository().doctorLinks(s.id)
                checkSheet(getString(R.string.qtv05_doctors_title, s.name), links.map { getString(R.string.doctor_display_name, it.doctorName) to it.enabled }, R.string.qtv05_save, subtitle = getString(R.string.qtv05_doctors_hint)) { checked ->
                    runAdmin(b.banner, R.string.qtv05_saved, ::reload) { me ->
                        links.forEachIndexed { i, l -> if (l.enabled != checked[i]) QuanTriRepository().setDoctorLink(me, s.id, l.doctorId, checked[i]) }
                        AdminResult.Done()
                    }
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }
}
