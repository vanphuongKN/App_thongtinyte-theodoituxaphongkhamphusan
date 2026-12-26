package com.example.app_thongtinyte.feature.doctor

import com.example.app_thongtinyte.core.util.extraLine
import android.app.Application
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.model.LichKhamStatus
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.CaseFile
import com.example.app_thongtinyte.data.model.DoctorCase
import com.example.app_thongtinyte.data.model.Metric
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.ChiSoRepository
import com.example.app_thongtinyte.data.repository.FileResult
import com.example.app_thongtinyte.data.repository.KhamBenhRepository
import com.example.app_thongtinyte.data.repository.MetricResult
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.example.app_thongtinyte.databinding.ItemMetricBarBinding
import com.example.app_thongtinyte.databinding.SheetAddMetricBinding
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.MaterialDatePicker
import kotlinx.coroutines.launch

data class MetricsData(val case: DoctorCase, val metrics: List<Metric>, val files: List<CaseFile>)

class Bs07ViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    val appointmentId: String = handle["appointmentId"]!!
    private val doctorId get() = SessionManager.get(getApplication()).requireUserId()
    private val kham = KhamBenhRepository()
    val repo = ChiSoRepository()

    private val _state = MutableLiveData<UiState<MetricsData>>(UiState.Loading)
    val state: LiveData<UiState<MetricsData>> = _state
    private val _message = MutableLiveData<Event<Pair<FeedbackBanner.Type, String>>?>(null)
    val message: LiveData<Event<Pair<FeedbackBanner.Type, String>>?> = _message

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val c = kham.case(doctorId, appointmentId)
                if (c == null) UiState.Error("Không tìm thấy ca khám này.")
                else UiState.Content(MetricsData(c, repo.forAppointment(doctorId, appointmentId), repo.files(doctorId, appointmentId)))
            } catch (e: DbException) {
                UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    fun addMetric(measuredUtc: Long, ageDays: Int, weight: Double?, hr: Int?, source: String, extra: com.example.app_thongtinyte.data.repository.MetricExtra = com.example.app_thongtinyte.data.repository.MetricExtra(), onResult: (String?) -> Unit) {
        viewModelScope.launch {
            try {
                when (val r = repo.addMetric(doctorId, appointmentId, measuredUtc, ageDays, weight, hr, source, extra)) {
                    is MetricResult.Saved -> { _message.value = Event(FeedbackBanner.Type.SUCCESS to "ok"); load(); onResult(null) }
                    is MetricResult.NotAllowed -> onResult(r.message)
                }
            } catch (e: DbException) { onResult(e.userMessage) }
        }
    }

    fun attach(name: String, mime: String, bytes: ByteArray, share: Boolean) {
        viewModelScope.launch {
            try {
                when (val r = repo.attach(doctorId, appointmentId, name, mime, bytes, share)) {
                    is FileResult.Saved -> { _message.value = Event(FeedbackBanner.Type.SUCCESS to "file"); load() }
                    is FileResult.NotAllowed -> _message.value = Event(FeedbackBanner.Type.ERROR to r.message)
                }
            } catch (e: DbException) { _message.value = Event(FeedbackBanner.Type.ERROR to e.userMessage) }
        }
    }

    fun setVisible(fileId: String, visible: Boolean) {
        viewModelScope.launch {
            try {
                when (val r = repo.setPatientVisibility(doctorId, fileId, visible)) {
                    ChangeResult.Success -> load()
                    is ChangeResult.NotAllowed -> _message.value = Event(FeedbackBanner.Type.ERROR to r.message)
                }
            } catch (e: DbException) { _message.value = Event(FeedbackBanner.Type.ERROR to e.userMessage) }
        }
    }
}

/** BS07 · Chỉ số & tệp kết quả: ghi lần đo thai kỳ (cân nặng, nhịp tim, nguồn) và thêm tệp ≤ 2 MB kèm quyền xem của bệnh nhân. */
class Bs07MetricsFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Bs07ViewModel by viewModels()
    private var data: MetricsData? = null

    private val picker = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(::onFilePicked) }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bs07_title), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE
        b.hero.bind(getString(R.string.bs07_hero_label), getString(R.string.bs07_hero_title), getString(R.string.bs07_hero_sub), dark = false, icon = R.drawable.ic_chart)
        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::load)
            b.container.removeAllViews()
            if (st is UiState.Content) { data = st.data; render(st.data) }
            if (!ok) hideButtons()
        }
        vm.message.observe(viewLifecycleOwner) { ev ->
            val (type, text) = ev?.consume() ?: return@observe
            when (text) {
                "ok" -> b.banner.show(type, getString(R.string.bs07_metric_saved))
                "file" -> b.banner.show(type, getString(R.string.bs07_file_saved))
                else -> b.banner.show(type, getString(R.string.state_error_title), text)
            }
        }
    }

    private fun hideButtons() = listOf(b.btnPrimary, b.btnSecondary, b.btnThird, b.btnFourth).forEach { it.visibility = View.GONE }

    private fun render(d: MetricsData) {
        b.appBar.setSubtitle("${d.case.profileName} · ${d.case.code}")
        val editable = d.case.status == LichKhamStatus.IN_PROGRESS

        // biểu đồ cân nặng thai theo từng lần đo
        val card = com.google.android.material.card.MaterialCardView(requireContext(), null, 0).apply {
            setCardBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.surface))
            radius = resources.getDimension(R.dimen.radius_card); cardElevation = 0f
            strokeColor = androidx.core.content.ContextCompat.getColor(context, R.color.stroke_soft); strokeWidth = (1 * resources.displayMetrics.density).toInt()
            layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = (12 * resources.displayMetrics.density).toInt() }
        }
        val inner = android.widget.LinearLayout(requireContext()).apply { orientation = android.widget.LinearLayout.VERTICAL; val p = (16 * resources.displayMetrics.density).toInt(); setPadding(p, p, p, p) }
        inner.addView(android.widget.TextView(requireContext()).apply { text = getString(R.string.bs07_weight_title); setTextAppearance(R.style.Text_Body); setTypeface(typeface, android.graphics.Typeface.BOLD) })
        val withWeight = d.metrics.filter { it.weightG != null }
        if (withWeight.isEmpty()) inner.addView(android.widget.TextView(requireContext()).apply { text = getString(R.string.bs07_no_metrics); setTextAppearance(R.style.Text_Subtitle); setPadding(0, 12, 0, 12) })
        val max = withWeight.maxOfOrNull { it.weightG!! } ?: 1.0
        withWeight.forEach { m ->
            val bar = ItemMetricBarBinding.inflate(layoutInflater, inner, false)
            bar.mbLabel.text = getString(R.string.bs07_row_date, TimeUtil.formatDayMonth(m.measuredUtc), m.ageText)
            bar.mbBar.progress = ((m.weightG!! / max) * 100).toInt().coerceAtLeast(3)
            bar.mbValue.text = m.weightG.toInt().toString()
            inner.addView(bar.root)
        }
        d.metrics.lastOrNull { it.fetalHeartRate != null }?.let { m ->
            inner.addView(android.widget.TextView(requireContext()).apply { text = getString(R.string.bs07_hr_row, m.fetalHeartRate); setTextAppearance(R.style.Text_Subtitle); setPadding(0, 8, 0, 0) })
        }
        inner.addView(android.widget.TextView(requireContext()).apply { text = getString(R.string.bs07_weight_note); setTextAppearance(R.style.Text_Subtitle); textSize = 11f; setPadding(0, 8, 0, 0) })
        card.addView(inner); b.container.addView(card)

        // các chỉ số khác (cân nặng mẹ, huyết áp, cao tử cung…) của từng lần đo
        d.metrics.filter { it.extraLine() != null }.forEach { m ->
            addRow(getString(R.string.bs07_row_date, TimeUtil.formatDayMonth(m.measuredUtc), m.ageText), m.extraLine().orEmpty(), R.drawable.ic_chart)
        }

        // tệp của ca khám
        if (d.files.isEmpty()) addRow(getString(R.string.bs07_files_title), getString(R.string.bs07_files_none), R.drawable.ic_file)
        d.files.forEach { f ->
            addRow(f.name, getString(R.string.bs07_file_sub, formatSize(f.size), getString(if (f.patientCanView) R.string.bs07_file_visible else R.string.bs07_file_hidden)), R.drawable.ic_file) {
                if (editable) toggleVisibility(f)
            }
        }

        fun btn(button: com.google.android.material.button.MaterialButton, text: Int, visible: Boolean, click: () -> Unit) {
            button.visibility = if (visible) View.VISIBLE else View.GONE
            if (visible) { button.setText(text); button.setOnClickListener { b.banner.hide(); click() } }
        }
        btn(b.btnPrimary, R.string.bs07_add_metric, editable) { AddMetricSheet().show(childFragmentManager, "add_metric") }
        btn(b.btnSecondary, R.string.bs07_add_file, editable) { picker.launch("*/*") }
        btn(b.btnThird, R.string.bs08_back_exam, true) { parentFragmentManager.popBackStack() }
        b.btnThird.setBackgroundTintList(androidx.core.content.ContextCompat.getColorStateList(requireContext(), R.color.teal_tint))
        b.btnThird.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.teal_primary))
        b.btnFourth.visibility = View.GONE
        if (!editable && d.case.status != LichKhamStatus.COMPLETED) b.banner.show(FeedbackBanner.Type.WARNING, getString(R.string.bs06_not_started))
    }

    private fun addRow(title: String, sub: String, icon: Int, onClick: (() -> Unit)? = null) {
        val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
        bindRow(r, RowItem(title, title, sub, icon))
        onClick?.let { r.root.setOnClickListener { it() } }
        b.container.addView(r.root)
    }

    private fun formatSize(bytes: Long): String = if (bytes >= 1024 * 1024) "%.1f MB".format(bytes / 1048576.0) else "%.1f KB".format(bytes / 1024.0)

    private fun toggleVisibility(f: CaseFile) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.bs07_file_toggle_title).setMessage(f.name)
            .setPositiveButton(if (f.patientCanView) R.string.bs07_file_unshare else R.string.bs07_file_share) { _, _ -> vm.setVisible(f.id, !f.patientCanView) }
            .setNegativeButton(R.string.action_close, null).show()
    }

    /** Đọc tệp đã chọn (giới hạn 2 MB), hỏi quyền xem của bệnh nhân rồi lưu vào DB. */
    private fun onFilePicked(uri: Uri) {
        viewLifecycleOwner.lifecycleScope.launch {
            val cr = requireContext().contentResolver
            val name = cr.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null } ?: "tep-dinh-kem"
            val bytes = try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { cr.openInputStream(uri)?.use { it.readNBytesCompat(ChiSoRepository.MAX_FILE_BYTES + 1) } }
            } catch (e: Exception) { null }
            if (bytes == null) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.bs07_read_error)); return@launch }
            var share = false
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(getString(R.string.bs07_attach_title, name))
                .setMultiChoiceItems(arrayOf(getString(R.string.bs07_attach_share)), booleanArrayOf(false)) { _, _, checked -> share = checked }
                .setPositiveButton(R.string.bs07_attach_ok) { _, _ -> vm.attach(name, cr.getType(uri).orEmpty(), bytes, share) }
                .setNegativeButton(R.string.action_close, null).show()
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        fun newInstance(appointmentId: String) = Bs07MetricsFragment().apply { arguments = bundleOf("appointmentId" to appointmentId) }
    }
}

/** Đọc tối đa [limit] byte từ luồng (API 24 chưa có readNBytes). */
private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0
    while (total < limit) {
        val n = read(buf, 0, minOf(buf.size, limit - total))
        if (n <= 0) break
        out.write(buf, 0, n); total += n
    }
    return out.toByteArray()
}

/** Ghi một lần đo: tuổi thai tự tính từ ngày kinh cuối (sửa được), cân nặng / nhịp tim, nguồn kết quả bắt buộc. */
class AddMetricSheet : com.example.app_thongtinyte.core.ui.AnTamSheet() {
    private var _b: SheetAddMetricBinding? = null
    private val b get() = _b!!
    private val vm: Bs07ViewModel by viewModels(ownerProducer = { requireParentFragment() })
    private var day: Long = DateUtil.todayVn()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = SheetAddMetricBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        day = savedInstanceState?.getLong("day") ?: DateUtil.todayVn()
        showDate(prefillAge = savedInstanceState == null)
        b.etDate.setOnClickListener { pickDate() }
        b.btnSave.setOnClickListener { save() }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putLong("day", day) }

    private fun showDate(prefillAge: Boolean) {
        b.etDate.setText(DateUtil.formatDmy(day))
        if (prefillAge) {
            val lmp = ((vm.state.value as? UiState.Content)?.data?.case?.lmpDay)
            PregnancyUtil.gestationalAge(lmp, day)?.let { b.etWeeks.setText(it.weeks.toString()); b.etDays.setText(it.days.toString()) }
        }
    }

    private fun pickDate() {
        val p = MaterialDatePicker.Builder.datePicker().setTitleText(R.string.metric_date)
            .setCalendarConstraints(CalendarConstraints.Builder().setValidator(DateValidatorPointBackward.now()).build()).setSelection(day * 86_400_000L).build()
        p.addOnPositiveButtonClickListener { day = Math.floorDiv(it, 86_400_000L); showDate(prefillAge = true) }
        p.show(childFragmentManager, "metric_date")
    }

    private fun save() {
        b.banner.hide()
        b.tilSource.error = null
        b.tilWeight.error = null
        b.tilBp.error = null

        val check = com.example.app_thongtinyte.data.repository.TrackingMetricValidator.validate(
            dateText = b.etDate.text?.toString().orEmpty(),
            weeksText = b.etWeeks.text?.toString().orEmpty(),
            daysText = b.etDays.text?.toString().orEmpty(),
            weightText = b.etWeight.text?.toString().orEmpty(),
            hrText = b.etHr.text?.toString().orEmpty(),
            motherKgText = b.etMother.text?.toString().orEmpty(),
            sysText = b.etSys.text?.toString().orEmpty(),
            diaText = b.etDia.text?.toString().orEmpty(),
            fundalText = b.etFundal.text?.toString().orEmpty(),
            bellyText = b.etBelly.text?.toString().orEmpty(),
            glucoseText = b.etGlucose.text?.toString().orEmpty(),
            sourceText = b.etSource.text?.toString().orEmpty(),
        )

        b.tilSource.error = check.sourceError
        b.tilWeight.error = check.weightError
        b.tilBp.error = check.bpError
        check.bannerError?.let { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), it) }
        val valid = check.value ?: return

        b.btnSave.isEnabled = false
        // giờ đo = giữa trưa giờ VN của ngày đã chọn (tránh lệch múi giờ)
        val measured = day * 86_400_000L - 7 * 3_600_000L + 12 * 3_600_000L
        vm.addMetric(measured, valid.ageDays, valid.weightG, valid.fetalHeartRate, valid.source, valid.extra) { err ->
            if (err == null) dismissAllowingStateLoss()
            else { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), err); b.btnSave.isEnabled = true }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
