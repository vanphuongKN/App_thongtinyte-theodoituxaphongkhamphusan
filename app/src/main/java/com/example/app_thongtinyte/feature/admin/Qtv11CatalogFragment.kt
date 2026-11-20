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

/** QTV11 · Thuốc & chuyên khoa: danh mục dùng khi kê đơn và khi cấp tài khoản bác sĩ; bật/tắt thay vì xóa. */
class Qtv11CatalogFragment : PageFragment<Pair<List<AdminMedicine>, List<AdminSpecialty>>>() {
    override val titleRes = R.string.qtv11_title
    override val reloadOnResume = true
    override fun subtitle(data: Pair<List<AdminMedicine>, List<AdminSpecialty>>?) = getString(R.string.qtv11_subtitle)
    override fun loader(): suspend (Context, Bundle) -> Pair<List<AdminMedicine>, List<AdminSpecialty>> = { _, _ -> QuanTriRepository().let { it.medicines() to it.specialties() } }

    override fun render(data: Pair<List<AdminMedicine>, List<AdminSpecialty>>, p: PageScope) {
        p.hero(getString(R.string.qtv11_hero_label), getString(R.string.qtv11_hero_title), getString(R.string.qtv11_hero_sub), icon = R.drawable.ic_pill)
        data.second.forEach { s -> p.row(s.name + if (s.active) "" else " (" + getString(R.string.qtv10_off) + ")", getString(R.string.qtv11_specialty), R.drawable.ic_steth, warn = !s.active) { specialty(s) } }
        data.first.forEach { m ->
            p.row(m.name + if (m.active) "" else " (" + getString(R.string.qtv10_off) + ")", listOfNotNull(m.strength, m.form, m.unit, m.ingredient).joinToString(" · "), R.drawable.ic_pill, warn = !m.active) { medicine(m) }
        }
        p.button(1, R.string.qtv11_new_med) { editMedicine(null) }
        p.button(2, R.string.qtv11_new_specialty) { editSpecialty(null) }
    }

    private fun medicine(m: AdminMedicine) {
        chooseSheet(m.name, listOf(
            ChoiceItem(getString(R.string.qtv10_edit), getString(R.string.qtv11_edit_med_sub), R.drawable.ic_file),
            ChoiceItem(getString(if (m.active) R.string.qtv11_disable_med else R.string.qtv11_enable_med), getString(if (m.active) R.string.qtv11_off_sub else R.string.qtv11_on_sub), R.drawable.ic_settings, warn = m.active),
        ), subtitle = listOfNotNull(m.strength, m.form).joinToString(" · "), icon = R.drawable.ic_pill) { i ->
            if (i == 0) editMedicine(m) else runAdmin(b.banner, R.string.qtv11_saved, ::reload) { me -> QuanTriRepository().setMedicineActive(me, m.id, !m.active) }
        }
    }

    private fun editMedicine(m: AdminMedicine?) {
        formDialog(R.string.qtv11_med_title, listOf(FormField(R.string.qtv11_f_name, m?.name.orEmpty()), FormField(R.string.qtv11_f_ingredient, m?.ingredient.orEmpty(), required = false),
            FormField(R.string.qtv11_f_strength, m?.strength.orEmpty()), FormField(R.string.qtv11_f_form, m?.form.orEmpty()), FormField(R.string.qtv11_f_unit, m?.unit.orEmpty())), R.string.qtv05_save) { v ->
            runAdmin(b.banner, R.string.qtv11_saved, ::reload) { me -> QuanTriRepository().saveMedicine(me, m?.id, v[0], v[1].ifEmpty { null }, v[2], v[3], v[4]) }
        }
    }

    private fun specialty(s: AdminSpecialty) {
        chooseSheet(s.name, listOf(
            ChoiceItem(getString(R.string.qtv10_edit), getString(R.string.qtv11_edit_sp_sub), R.drawable.ic_file),
            ChoiceItem(getString(if (s.active) R.string.qtv11_disable_sp else R.string.qtv11_enable_sp), getString(if (s.active) R.string.qtv11_off_sub else R.string.qtv11_on_sub), R.drawable.ic_settings, warn = s.active),
        ), subtitle = getString(R.string.qtv11_specialty), icon = R.drawable.ic_steth) { i ->
            if (i == 0) editSpecialty(s) else runAdmin(b.banner, R.string.qtv11_saved, ::reload) { me -> QuanTriRepository().setSpecialtyActive(me, s.id, !s.active) }
        }
    }

    private fun editSpecialty(s: AdminSpecialty?) {
        formDialog(R.string.qtv11_specialty_title, listOf(FormField(R.string.qtv11_f_name, s?.name.orEmpty())), R.string.qtv05_save) { v ->
            runAdmin(b.banner, R.string.qtv11_saved, ::reload) { me -> QuanTriRepository().saveSpecialty(me, s?.id, v[0]) }
        }
    }
}
