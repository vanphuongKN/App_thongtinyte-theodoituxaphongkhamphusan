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

/** QTV04 · Tài khoản & nhân sự: danh sách, cấp tài khoản, khóa/mở khóa (lý do bắt buộc), đặt lại mật khẩu (mật khẩu tạm hiện một lần). */
class Qtv04StaffFragment : PageFragment<List<StaffAccount>>() {
    override val titleRes = R.string.qtv04_title
    override val reloadOnResume = true
    override fun subtitle(data: List<StaffAccount>?) = data?.let { getString(R.string.qtv04_count, it.size) } ?: getString(R.string.qtv04_subtitle)
    override fun loader(): suspend (Context, Bundle) -> List<StaffAccount> = { _, _ -> TaiKhoanRepository().listStaff("") }

    override val showBack = false
    private var all: List<StaffAccount> = emptyList()
    private var roleFilter: String? = null
    private var query = ""
    private var listBox: android.widget.LinearLayout? = null
    private var chipBox: android.widget.LinearLayout? = null

    override fun onViewCreated(view: android.view.View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val h = AdminHeaderView(requireContext())
        h.bind(getString(R.string.at_staff_sub)) { showAccountSheet() }
        replaceAppBar(h)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun render(data: List<StaffAccount>, p: PageScope) {
        all = data
        val ctx = requireContext()

        // 4 ô thống kê
        val stats = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        fun stat(label: Int, value: Int, bg: Int, last: Boolean) {
            val t = com.example.app_thongtinyte.databinding.ItemTileStatBinding.inflate(layoutInflater, stats, false)
            t.stLabel.setText(label); t.stLabel.textSize = 11f; t.stValue.text = value.toString(); t.stValue.textSize = 22f
            t.root.setPadding(dp(10), dp(10), dp(10), dp(10)); t.root.setBackgroundResource(bg)
            (t.root.layoutParams as android.widget.LinearLayout.LayoutParams).marginEnd = if (last) 0 else dp(8)
            stats.addView(t.root)
        }
        stat(R.string.at_stat_total, data.size, R.drawable.bg_card_tile, false)
        stat(R.string.at_stat_doctor, data.count { it.role?.name == "DOCTOR" }, R.drawable.bg_tile_mint, false)
        stat(R.string.at_stat_reception, data.count { it.role?.name == "RECEPTION" }, R.drawable.bg_card_tile, false)
        stat(R.string.at_stat_locked, data.count { it.status?.name == "LOCKED" }, R.drawable.bg_tile_red, true)
        p.addView(stats)

        // điều phối hồ sơ thai kỳ: lối vào phân công bác sĩ
        val dispatch = layoutInflater.inflate(R.layout.card_dispatch, null, false)
        dispatch.layoutParams = android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12); bottomMargin = dp(12) }
        dispatch.findViewById<android.view.View>(R.id.btn_dispatch).setOnClickListener { host.show(Qtv08AssignFragment()) }
        p.addView(dispatch)

        // ô tìm kiếm
        val search = android.widget.EditText(ctx).apply {
            hint = getString(R.string.at_search_hint); textSize = 14f; setSingleLine()
            setBackgroundResource(R.drawable.bg_seg); setPadding(dp(18), 0, dp(18), 0)
            setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_f_search, 0, 0, 0); compoundDrawablePadding = dp(10)
            compoundDrawableTintList = androidx.core.content.ContextCompat.getColorStateList(ctx, R.color.text_secondary)
            setText(query)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { query = s?.toString().orEmpty(); fillList() }
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) = Unit
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
            })
        }
        search.layoutParams = android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, dp(50))
        p.addView(search)

        // lọc theo vai trò
        val scroll = android.widget.HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; setPadding(0, dp(12), 0, dp(12)) }
        chipBox = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        scroll.addView(chipBox)
        p.addView(scroll)

        listBox = android.widget.LinearLayout(ctx).apply { orientation = android.widget.LinearLayout.VERTICAL }
        p.addView(listBox!!)
        fillChips()
        fillList()
        p.button(1, R.string.qtv04_new) { create() }
    }

    private fun fillChips() {
        val box = chipBox ?: return
        box.removeAllViews()
        val ctx = requireContext()
        listOf<Pair<String?, Pair<Int, Int>>>(
            null to (R.string.at_f_all to all.size),
            "DOCTOR" to (R.string.at_f_doctor to all.count { it.role?.name == "DOCTOR" }),
            "RECEPTION" to (R.string.at_f_reception to all.count { it.role?.name == "RECEPTION" }),
            "ADMIN" to (R.string.at_f_admin to all.count { it.role?.name == "ADMIN" }),
        ).forEach { (role, rc) ->
            val on = roleFilter == role
            box.addView(android.widget.TextView(ctx).apply {
                text = getString(rc.first, rc.second); textSize = 13f; typeface = android.graphics.Typeface.DEFAULT_BOLD
                setBackgroundResource(if (on) R.drawable.bg_seg_selected else R.drawable.bg_seg)
                setTextColor(if (on) android.graphics.Color.WHITE else androidx.core.content.ContextCompat.getColor(ctx, R.color.text_primary))
                setPadding(dp(16), dp(9), dp(16), dp(9))
                setOnClickListener { roleFilter = role; fillChips(); fillList() }
            }, android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        }
    }

    private fun fillList() {
        val box = listBox ?: return
        box.removeAllViews()
        val q = query.trim().lowercase()
        all.filter { (roleFilter == null || it.role?.name == roleFilter) && (q.isEmpty() || it.fullName.lowercase().contains(q) || it.phone.contains(q)) }.forEach { a ->
            val c = com.example.app_thongtinyte.databinding.ItemStaffCardBinding.inflate(layoutInflater, box, false)
            val locked = a.status?.name == "LOCKED"
            c.scAvatar.text = a.fullName.trim().split(" ").lastOrNull()?.take(1)?.uppercase().orEmpty()
            c.scName.text = a.fullName
            c.scRole.text = a.role?.label.orEmpty()
            c.scStatus.text = getString(if (locked) R.string.at_locked else R.string.at_active)
            c.scStatus.setBackgroundResource(if (locked) R.drawable.bg_badge_red_pill else R.drawable.bg_chip_mint)
            c.scStatus.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), if (locked) R.color.danger else R.color.mint_text))
            c.scContact.text = listOfNotNull(a.phone, a.email?.takeIf { it.isNotBlank() }).joinToString(" · ")
            c.scManage.setOnClickListener { actions(a) }
            c.root.setOnClickListener { actions(a) }
            box.addView(c.root)
        }
    }

    private fun actions(a: StaffAccount) {
        val locked = a.status?.name == "LOCKED"
        val items = listOf(
            ChoiceItem(getString(if (locked) R.string.qtv04_unlock else R.string.qtv04_lock), getString(if (locked) R.string.qtv04_unlock_sub else R.string.qtv04_lock_sub), R.drawable.ic_shield, warn = !locked),
            ChoiceItem(getString(R.string.qtv04_reset), getString(R.string.qtv04_reset_sub), R.drawable.ic_settings),
        )
        chooseSheet(a.fullName, items, subtitle = listOfNotNull(a.role?.label, a.phone).joinToString(" · "), icon = R.drawable.ic_user) { i ->
            if (i == 1) confirmSheet(getString(R.string.qtv04_reset), getString(R.string.qtv04_reset_confirm, a.fullName), R.string.qtv04_reset, icon = R.drawable.ic_settings) {
                runAdmin(b.banner, R.string.qtv04_reset_done, ::reload, { pw -> Fragment_notify(this, R.string.qtv04_temp_title, getString(R.string.qtv04_temp_body, a.fullName, pw.orEmpty())) }) { me -> QuanTriRepository().resetPassword(me, a.id) }
            }
            else if (locked) runAdmin(b.banner, R.string.qtv04_unlocked, ::reload) { me -> QuanTriRepository().setAccountStatus(me, a.id, false, null) }
            else promptText(R.string.qtv04_lock, R.string.qtv04_lock_hint, R.string.qtv04_lock, message = getString(R.string.qtv04_lock_msg, a.fullName), icon = R.drawable.ic_shield) { reason -> runAdmin(b.banner, R.string.qtv04_locked, ::reload) { me -> QuanTriRepository().setAccountStatus(me, a.id, true, reason) } }
        }
    }

    private fun create() {
        val roles = listOf("DOCTOR" to getString(R.string.role_doctor), "RECEPTION" to getString(R.string.role_reception), "ADMIN" to getString(R.string.role_admin))
        val icons = mapOf("DOCTOR" to R.drawable.ic_steth, "RECEPTION" to R.drawable.ic_user, "ADMIN" to R.drawable.ic_shield)
        val subs = mapOf("DOCTOR" to R.string.qtv04_role_doctor_sub, "RECEPTION" to R.string.qtv04_role_reception_sub, "ADMIN" to R.string.qtv04_role_admin_sub)
        chooseSheet(getString(R.string.qtv04_role), roles.map { ChoiceItem(it.second, getString(subs.getValue(it.first)), icons.getValue(it.first)) }, subtitle = getString(R.string.qtv04_role_sub), icon = R.drawable.ic_users) { i ->
            formDialog(R.string.qtv04_new, listOf(FormField(R.string.qtv04_f_name), FormField(R.string.qtv04_f_phone, kind = FormField.Kind.PHONE), FormField(R.string.qtv04_f_email, kind = FormField.Kind.EMAIL, required = false)), R.string.qtv04_create, message = getString(R.string.qtv04_new_note, roles[i].second), icon = icons.getValue(roles[i].first)) { v ->
                if (roles[i].first == "DOCTOR") chooseSpecialty { sp -> doCreate(roles[i].first, v, sp) } else doCreate(roles[i].first, v, null)
            }
        }
    }

    private fun chooseSpecialty(onPick: (String?) -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch {
            val list = try { QuanTriRepository().specialties().filter { it.active } } catch (e: DbException) { emptyList() }
            if (list.isEmpty()) { onPick(null); return@launch }
            chooseSheet(getString(R.string.qtv04_specialty), list.map { ChoiceItem(it.name, icon = R.drawable.ic_steth) }, icon = R.drawable.ic_steth) { i -> onPick(list[i].id) }
        }
    }

    private fun doCreate(role: String, v: List<String>, specialty: String?) {
        runAdmin(b.banner, R.string.qtv04_created, ::reload, { extra ->
            val (id, pw) = extra.orEmpty().split("|").let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
            Fragment_notify(this, R.string.qtv04_temp_title, getString(R.string.qtv04_new_body, v[0], id, pw))
        }) { me -> QuanTriRepository().createStaff(me, role, v[0], v[1], v[2].ifEmpty { null }, specialty) }
    }
}
