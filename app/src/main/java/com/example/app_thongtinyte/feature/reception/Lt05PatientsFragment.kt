package com.example.app_thongtinyte.feature.reception

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.data.model.CounterPatient
import com.example.app_thongtinyte.data.repository.TiepNhanQuayRepository
import com.example.app_thongtinyte.data.repository.WalkInResult
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.example.app_thongtinyte.databinding.SheetWalkinBinding
import com.example.app_thongtinyte.feature.patient.CreateProfileSheet
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * LT05 · Bệnh nhân tại quầy: tìm theo tên / SĐT / mã (SĐT che bớt), tạo hồ sơ tiếp nhận cho người chưa có tài khoản,
 * rồi đặt lịch hộ, tạo hồ sơ thai kỳ hoặc cấp mã liên kết. Lễ tân chỉ thấy thông tin hành chính, không thấy chẩn đoán/đơn thuốc.
 */
class Lt05PatientsFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val repo = TiepNhanQuayRepository()
    private val host get() = requireActivity() as BaseRoleActivity
    private var job: Job? = null
    private var query = ""

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.lt05_title), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE
        b.hero.bind(getString(R.string.lt05_hero_label), getString(R.string.lt05_hero_title), getString(R.string.lt05_hero_sub), dark = false, icon = R.drawable.ic_users)
        b.tilSearch.visibility = View.VISIBLE
        b.tilSearch.hint = getString(R.string.lt05_search_hint)
        b.etSearch.doAfterTextChanged { text ->
            val q = text?.toString().orEmpty().trim()
            if (q == query) return@doAfterTextChanged
            query = q
            job?.cancel()
            job = viewLifecycleOwner.lifecycleScope.launch { delay(300); search() }
        }
        b.btnPrimary.visibility = View.VISIBLE
        b.btnPrimary.setText(R.string.lt05_new_patient)
        b.btnPrimary.setOnClickListener { CreateWalkInSheet().show(childFragmentManager, "walkin") }
        childFragmentManager.setFragmentResultListener(CreateWalkInSheet.RESULT_KEY, viewLifecycleOwner) { _, bundle ->
            bundle.getString(CreateWalkInSheet.RESULT_ID)?.let { id ->
                viewLifecycleOwner.lifecycleScope.launch {
                    try { repo.patient(id)?.let { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.lt05_created)); showActions(it) } }
                    catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
                }
            }
        }
        parentFragmentManager.setFragmentResultListener(CreateProfileSheet.RESULT_KEY, viewLifecycleOwner) { _, _ ->
            b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.lt05_profile_created))
            search()
        }
        showHint()
    }

    private fun showHint() {
        b.container.removeAllViews()
        b.state.hide()
        addRow(getString(R.string.lt05_hint_title), getString(R.string.lt05_hint_body), R.drawable.ic_info, null)
    }

    private fun search() {
        if (query.length < 2) { showHint(); return }
        b.state.render(UiState.Loading, onRetry = { search() })
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val list = repo.findPatients(query)
                b.container.removeAllViews()
                if (list.isEmpty()) { b.state.hide(); addRow(getString(R.string.lt05_none_title), getString(R.string.lt05_none_body), R.drawable.ic_info, null) }
                else { b.state.hide(); list.forEach { p -> addRow(p.name, patientSub(p), R.drawable.ic_user) { showActions(p) } } }
            } catch (e: DbException) {
                b.container.removeAllViews()
                b.state.render(UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION), onRetry = { search() })
            }
        }
    }

    private fun patientSub(p: CounterPatient) = listOfNotNull(
        p.maskedPhone, p.id, getString(if (p.hasAccount) R.string.lt05_has_account else R.string.lt05_no_account), p.profileName,
    ).joinToString(" · ")

    private fun addRow(title: String, sub: String, icon: Int, onClick: (() -> Unit)?) {
        val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
        bindRow(r, RowItem(title, title, sub, icon))
        onClick?.let { c -> r.root.setOnClickListener { c() } }
        b.container.addView(r.root)
    }

    private fun showActions(p: CounterPatient) {
        val labels = mutableListOf(getString(R.string.lt05_act_book), getString(R.string.lt05_act_profile))
        val actions = mutableListOf<() -> Unit>(
            { host.show(Lt06BookFragment.newInstance(p.id)) },
            { CreateProfileSheet.forPatient(p.id).show(parentFragmentManager, "create_profile") },
        )
        if (!p.hasAccount) { labels += getString(R.string.lt05_act_code); actions += { createCode(p) } }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(getString(R.string.lt05_actions_title, p.name + "\n" + patientSub(p)))
            .setItems(labels.toTypedArray()) { _, i -> actions[i]() }.setNegativeButton(R.string.action_close, null).show()
    }

    private fun createCode(p: CounterPatient) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val code = repo.createLinkCode(SessionManager.get(requireContext()).requireUserId(), p.id)
                if (code == null) b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.lt05_code_not_needed))
                else com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.lt05_code_title)
                    .setMessage(getString(R.string.lt05_code_body, code, p.name)).setPositiveButton(R.string.action_close, null).show()
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}

/** Tạo hồ sơ tiếp nhận (chưa có tài khoản). Kiểm tra trùng TRƯỚC khi lưu: trùng thì dùng người cũ, không tạo thêm bản ghi thừa. */
class CreateWalkInSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetWalkinBinding? = null
    private val b get() = _b!!
    private val repo = TiepNhanQuayRepository()
    private var birthDay: Long? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetWalkinBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        birthDay = savedInstanceState?.getLong("birth")?.takeIf { it != Long.MIN_VALUE }
        birthDay?.let { b.etBirth.setText(DateUtil.formatDmy(it)) }
        b.etBirth.setOnClickListener { pickBirth() }
        b.btnSave.setOnClickListener { save() }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putLong("birth", birthDay ?: Long.MIN_VALUE) }

    private fun pickBirth() {
        val p = MaterialDatePicker.Builder.datePicker().setTitleText(R.string.walkin_birth)
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointBackward.now()).build())
            .setSelection((birthDay ?: (DateUtil.todayVn() - 365L * 28)) * 86_400_000L).build()
        p.addOnPositiveButtonClickListener { birthDay = Math.floorDiv(it, 86_400_000L); b.etBirth.setText(DateUtil.formatDmy(birthDay!!)) }
        p.show(childFragmentManager, "birth")
    }

    private fun save() {
        val name = b.etName.text?.toString().orEmpty().trim()
        val phone = b.etPhone.text?.toString().orEmpty().replace(" ", "")
        b.tilName.error = if (name.length < 2) getString(R.string.walkin_err_name) else null
        b.tilPhone.error = if (!Regex("^[0-9]{9,11}$").matches(phone)) getString(R.string.walkin_err_phone) else null
        if (b.tilName.error != null || b.tilPhone.error != null) return
        b.btnSave.isEnabled = false
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val dups = repo.possibleDuplicates(name, birthDay, phone)
                if (dups.isNotEmpty()) { askDuplicate(dups, name, phone); return@launch }
                create(name, phone)
            } catch (e: DbException) { fail(e.userMessage) }
        }
    }

    private fun askDuplicate(dups: List<CounterPatient>, name: String, phone: String) {
        b.btnSave.isEnabled = true
        val lines = dups.map { "${it.name} · ${it.maskedPhone} · ${it.id}" }
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.walkin_dup_title).setMessage(getString(R.string.walkin_dup_body, lines.joinToString("\n")))
            .setPositiveButton(R.string.walkin_dup_use) { _, _ -> done(dups.first().id) }
            .setNeutralButton(R.string.walkin_dup_still) { _, _ -> b.btnSave.isEnabled = false; viewLifecycleOwner.lifecycleScope.launch { try { create(name, phone) } catch (e: DbException) { fail(e.userMessage) } } }
            .setNegativeButton(R.string.action_close, null).show()
    }

    private suspend fun create(name: String, phone: String) {
        val me = SessionManager.get(requireContext()).requireUserId()
        when (val r = repo.createWalkIn(me, name, birthDay, phone, b.etAddress.text?.toString())) {
            is WalkInResult.Created -> done(r.patient.id)
            is WalkInResult.Duplicate -> { b.btnSave.isEnabled = true; com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.walkin_dup_title)
                .setMessage(getString(R.string.walkin_dup_phone, r.existing.name, r.existing.maskedPhone))
                .setPositiveButton(R.string.walkin_dup_use) { _, _ -> done(r.existing.id) }.setNegativeButton(R.string.action_close, null).show() }
            is WalkInResult.NotAllowed -> fail(r.message)
        }
    }

    private fun fail(msg: String) { b.btnSave.isEnabled = true; b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), msg) }

    private fun done(patientId: String) {
        parentFragmentManager.setFragmentResult(RESULT_KEY, bundleOf(RESULT_ID to patientId))
        dismissAllowingStateLoss()
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object { const val RESULT_KEY = "walkin_created"; const val RESULT_ID = "id" }
}
