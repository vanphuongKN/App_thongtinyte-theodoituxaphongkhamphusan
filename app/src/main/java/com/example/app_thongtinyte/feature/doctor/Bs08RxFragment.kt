package com.example.app_thongtinyte.feature.doctor

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.Medicine
import com.example.app_thongtinyte.data.model.RxItem
import com.example.app_thongtinyte.databinding.DialogCancelBinding
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.example.app_thongtinyte.databinding.SheetAddMedicineBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

/** BS08 · Đơn thuốc: soạn danh sách thuốc từ danh mục, lưu nháp, phát hành, điều chỉnh (phiên bản mới + lý do). */
class Bs08RxFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Bs08RxViewModel by viewModels()
    private var data: RxData? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bs08_title), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE

        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = { vm.load() })
            if (st is UiState.Content) { data = st.data; render() }
            if (!ok) clear()
        }
        vm.items.observe(viewLifecycleOwner) { render() }
        vm.dirty.observe(viewLifecycleOwner) { render() }
        vm.busy.observe(viewLifecycleOwner) { busy ->
            listOf(b.btnPrimary, b.btnSecondary, b.btnThird, b.btnFourth).forEach { it.isEnabled = !busy }
        }
        vm.action.observe(viewLifecycleOwner) { ev -> ev?.consume()?.let(::onAction) }
    }

    private fun clear() { b.container.removeAllViews(); listOf(b.btnPrimary, b.btnSecondary, b.btnThird, b.btnFourth).forEach { it.visibility = View.GONE } }

    private fun render() {
        val d = data ?: return
        val rx = d.rx
        val items = vm.items.value.orEmpty()
        val inProgress = d.case.status == LichKhamStatus.IN_PROGRESS
        val issued = rx?.isIssued == true
        val editable = inProgress && !issued
        b.appBar.setSubtitle("${rx?.code ?: d.case.code} · ${d.case.patientName}")

        b.hero.bind(
            label = if (rx != null) getString(R.string.bs08_hero_label, rx.code) else getString(R.string.bs08_hero_label_none),
            title = getString(R.string.bs08_hero_title), info = getString(R.string.bs08_hero_sub),
            pill = when { rx == null && items.isEmpty() -> getString(R.string.bs08_pill_none); issued -> getString(R.string.bs08_pill_issued, rx!!.version); else -> getString(R.string.bs08_pill_draft) },
            dark = false, icon = R.drawable.ic_pill,
        )

        b.container.removeAllViews()
        fun row(title: String, sub: String, icon: Int, warn: Boolean = false, onClick: (() -> Unit)? = null) {
            val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
            bindRow(r, RowItem(title, title, sub, icon, warn))
            onClick?.let { r.root.setOnClickListener { it() } }
            b.container.addView(r.root)
        }
        row(getString(R.string.bs08_status_label),
            when { issued -> getString(R.string.bs08_status_issued); items.isNotEmpty() -> getString(R.string.bs08_status_draft, items.size); else -> getString(R.string.bs08_status_none) },
            R.drawable.ic_pill, warn = vm.dirty.value == true)
        items.forEachIndexed { index, it ->
            val days = (it.endDay - it.startDay + 1).toInt()
            val sub = if (it.timesPerDay != null) getString(R.string.bs08_item_sub_times, it.dose, it.timesPerDay, days) else getString(R.string.bs08_item_sub, it.dose, it.instructions.take(40), days)
            row(getString(R.string.bs08_item_title, it.name, it.strength), sub, R.drawable.ic_pill) { if (editable) askRemove(index, it) }
        }
        if (rx != null) row(getString(R.string.bs08_history), getString(R.string.bs08_history_sub), R.drawable.ic_cal) { showHistory() }

        // nút theo trạng thái
        fun btn(button: com.google.android.material.button.MaterialButton, text: Int, visible: Boolean, onClick: () -> Unit) {
            button.visibility = if (visible) View.VISIBLE else View.GONE
            if (visible) { button.setText(text); button.setOnClickListener { b.banner.hide(); onClick() } }
        }
        btn(b.btnPrimary, R.string.bs08_pick, editable) { AddMedicineSheet().show(childFragmentManager, "add_medicine") }
        btn(b.btnSecondary, R.string.bs08_save_draft, editable) { vm.saveDraft() }
        btn(b.btnThird, if (issued) R.string.bs08_adjust else R.string.bs08_issue, (editable && items.isNotEmpty()) || (issued && inProgress)) {
            if (issued) askAdjust() else vm.issue()
        }
        btn(b.btnFourth, R.string.bs08_back_exam, true) { parentFragmentManager.popBackStack() }
        if (!inProgress && d.case.status != LichKhamStatus.COMPLETED) b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bs06_not_started))
    }

    private fun askRemove(index: Int, item: RxItem) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.bs08_remove_title).setMessage(item.name)
            .setNegativeButton(R.string.action_close, null).setPositiveButton(R.string.bs08_remove) { _, _ -> vm.removeItem(index) }.show()
    }

    private fun askAdjust() {
        val dlg = DialogCancelBinding.inflate(layoutInflater)
        dlg.tilReason.hint = getString(R.string.bs06_adjust_reason)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.bs08_adjust_title).setMessage(R.string.bs08_adjust_note).setView(dlg.root)
            .setNegativeButton(R.string.action_close, null).setPositiveButton(R.string.bs08_adjust, null).create().also { d ->
                d.setOnShowListener {
                    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val reason = dlg.etReason.text?.toString().orEmpty().trim()
                        if (reason.isEmpty()) dlg.tilReason.error = getString(R.string.bs06_adjust_reason_required) else { d.dismiss(); vm.startAdjustment(reason) }
                    }
                }
            }.show()
    }

    private fun showHistory() {
        viewLifecycleOwner.lifecycleScope.launch {
            val list = try { vm.rxRepo.versions(com.example.app_thongtinyte.core.session.SessionManager.get(requireContext()).requireUserId(), vm.appointmentId) } catch (e: DbException) { emptyList() }
            val lines = list.reversed().map { v ->
                getString(R.string.bs08_version_line, v.version, v.status, v.items.size) + (v.adjustReason?.let { "\n" + getString(R.string.bs08_version_reason, it) } ?: "")
            }
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.bs08_history).setItems(lines.toTypedArray(), null).setPositiveButton(R.string.action_close, null).show()
        }
    }

    private fun onAction(a: RxAction) {
        when (a) {
            RxAction.Saved -> b.banner.show(FeedbackBanner.Type.INFO, getString(R.string.bs08_saved))
            RxAction.Issued -> b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bs08_issued))
            RxAction.AdjustStarted -> b.banner.show(FeedbackBanner.Type.INFO, getString(R.string.bs08_adjust_started))
            is RxAction.Rejected -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), a.message)
            is RxAction.Failed -> {
                b.banner.show(FeedbackBanner.Type.ERROR, getString(if (a.offline) R.string.state_offline_title else R.string.state_error_title), a.message)
                Snackbar.make(b.root, a.message, Snackbar.LENGTH_INDEFINITE).setAction(R.string.bs06_retry_save) { a.retry() }.show()
            }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        fun newInstance(appointmentId: String) = Bs08RxFragment().apply { arguments = bundleOf("appointmentId" to appointmentId) }
    }
}

/** Thêm một thuốc từ danh mục vào đơn đang soạn (dùng ViewModel của màn BS08 cha). */
class AddMedicineSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetAddMedicineBinding? = null
    private val b get() = _b!!
    private val vm: Bs08RxViewModel by viewModels(ownerProducer = { requireParentFragment() })
    private var medicines: List<Medicine> = emptyList()
    private var selected: Medicine? = null

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetAddMedicineBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                medicines = vm.rxRepo.medicines()
                fun label(m: Medicine) = "${m.name} · ${m.strength} (${m.form})"
                val byLabel = medicines.associateBy { label(it) }
                val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, medicines.map(::label))
                b.acMedicine.setAdapter(adapter)
                b.acMedicine.setOnItemClickListener { parent, _, pos, _ ->
                    selected = byLabel[parent.getItemAtPosition(pos) as? String]
                    b.tilMedicine.error = null
                }
                b.acMedicine.addTextChangedListener(object : android.text.TextWatcher {
                    override fun afterTextChanged(s: android.text.Editable?) {
                        val txt = s?.toString().orEmpty()
                        if (selected != null && label(selected!!) != txt) selected = byLabel[txt]
                    }
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
                })
            } catch (e: DbException) {
                b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_offline_title), e.userMessage)
            }
        }
        b.btnAdd.setOnClickListener { add() }
    }

    private fun add() {
        val med = selected
        val dose = b.etDose.text?.toString().orEmpty().trim()
        val instr = b.etInstructions.text?.toString().orEmpty().trim()
        val days = b.etDays.text?.toString()?.toIntOrNull() ?: 0
        b.tilMedicine.error = if (med == null) getString(R.string.rx_err_medicine) else null
        b.tilDose.error = if (dose.isEmpty()) getString(R.string.rx_err_dose) else null
        b.tilInstructions.error = if (instr.isEmpty()) getString(R.string.rx_err_instructions) else null
        b.tilDays.error = if (days <= 0) getString(R.string.rx_err_days) else null
        if (med == null || dose.isEmpty() || instr.isEmpty() || days <= 0) return
        val today = DateUtil.todayVn()
        vm.addItem(
            RxItem(med.id, med.name, med.strength, med.form, med.unit, dose, b.etRoute.text?.toString()?.trim()?.ifEmpty { null }, instr,
                b.etQuantity.text?.toString()?.toDoubleOrNull(), today, today + days - 1, b.etTimes.text?.toString()?.toIntOrNull())
        )
        dismissAllowingStateLoss()
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    @Suppress("unused") private val keep = TimeUtil
}
