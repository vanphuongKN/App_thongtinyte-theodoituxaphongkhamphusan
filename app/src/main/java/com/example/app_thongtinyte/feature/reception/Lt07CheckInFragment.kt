package com.example.app_thongtinyte.feature.reception

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.CounterAppointment
import com.example.app_thongtinyte.data.repository.CheckInResult
import com.example.app_thongtinyte.data.repository.TiepNhanRepository
import com.example.app_thongtinyte.databinding.FragmentLt07CheckinBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import kotlinx.coroutines.launch

/** Trạng thái tra cứu ở LT07. */
sealed interface LookupUi {
    data object Idle : LookupUi
    data object Searching : LookupUi
    data class Found(val items: List<CounterAppointment>) : LookupUi
    data object NotFound : LookupUi
    data class Failed(val message: String, val offline: Boolean) : LookupUi
}

class Lt07ViewModel(private val repo: TiepNhanRepository = TiepNhanRepository()) : ViewModel() {
    private val _ui = MutableLiveData<LookupUi>(LookupUi.Idle)
    val ui: LiveData<LookupUi> = _ui

    /** Lịch được chọn để check-in (giữ khi xoay máy). */
    var selectedId: String? = null
    var lastCode: String = ""

    fun lookup(code: String) {
        lastCode = code
        selectedId = null
        _ui.value = LookupUi.Searching
        viewModelScope.launch {
            _ui.value = try {
                val found = repo.findByCode(code)
                if (found.isEmpty()) LookupUi.NotFound else LookupUi.Found(found).also { if (found.size == 1) selectedId = found[0].id }
            } catch (e: DbException) {
                LookupUi.Failed(e.userMessage, e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    fun reset() { selectedId = null; lastCode = ""; _ui.value = LookupUi.Idle }
}

/** LT07 · QR & tiếp nhận: quét QR hoặc nhập mã → đối chiếu người → check-in (cấp số thứ tự, quét lại không tạo lượt mới). */
class Lt07CheckInFragment : Fragment() {
    private var _b: FragmentLt07CheckinBinding? = null
    private val b get() = _b!!
    private val vm: Lt07ViewModel by viewModels()
    private val reception: ReceptionViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity
    private var done = false   // đã check-in xong ở lần này (ẩn nút xác nhận, hiện nút tiếp theo)

    private var scanning = false

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startScan() else b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.lt07_cam_denied_title), getString(R.string.lt07_cam_denied_message))
    }

    private val onScanned = object : BarcodeCallback {
        override fun barcodeResult(result: BarcodeResult) {
            val text = result.text?.takeIf { it.isNotBlank() } ?: return
            stopScan()
            b.etCode.setText(text.take(80))
            vm.lookup(text)
        }
    }

    /** Mở khung camera ngay dưới nút; quét được một mã thì tự đóng và tra cứu. */
    private fun startScan() {
        if (_b == null) return
        b.banner.hide()
        scanning = true
        b.scanCard.visibility = View.VISIBLE
        b.scanView.barcodeView.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
        b.scanView.setStatusText(getString(R.string.lt07_scan_prompt))
        b.scanView.resume()
        b.scanView.decodeSingle(onScanned)
        b.btnScan.setText(R.string.lt07_scan_close)
    }

    private fun stopScan() {
        scanning = false
        if (_b == null) return
        b.scanView.pause()
        b.scanCard.visibility = View.GONE
        b.btnScan.setText(R.string.lt07_scan)
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentLt07CheckinBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.lt07_title), subtitle = getString(R.string.lt07_subtitle), onBack = { parentFragmentManager.popBackStack() })
        heroIdle()

        b.btnScan.setOnClickListener {
            when {
                scanning -> stopScan()
                ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED -> startScan()
                else -> askCamera.launch(Manifest.permission.CAMERA)
            }
        }
        b.btnLookup.setOnClickListener { lookup() }
        b.etCode.setOnEditorActionListener { _, _, _ -> lookup(); true }
        b.btnConfirm.setOnClickListener { vm.selectedId?.let { reception.checkIn(it) } }
        b.btnOpenQueue.setOnClickListener { host.selectTab(2) }
        b.btnNext.setOnClickListener { done = false; b.banner.hide(); b.etCode.setText(""); vm.reset(); heroIdle() }

        vm.ui.observe(viewLifecycleOwner) { render(it) }
        reception.busy.observe(viewLifecycleOwner) { busy ->
            b.btnConfirm.isEnabled = !busy
            b.btnConfirm.setText(if (busy) R.string.lt07_confirming else R.string.lt07_confirm)
        }
        reception.outcome.observe(viewLifecycleOwner) { ev -> ev?.consume()?.let(::onOutcome) }

        // mở từ LT04 với mã sẵn
        arguments?.getString(ARG_CODE)?.let { code ->
            arguments?.remove(ARG_CODE)
            if (savedInstanceState == null && code.isNotBlank()) { b.etCode.setText(code); vm.lookup(code) }
        }
    }

    private fun lookup() {
        val code = b.etCode.text?.toString().orEmpty().trim()
        if (code.isEmpty()) { b.tilCode.error = getString(R.string.lt07_invalid_title); return }
        b.tilCode.error = null
        b.banner.hide(); done = false
        vm.lookup(code)
    }

    private fun heroIdle() = b.hero.bind(
        getString(R.string.lt07_hero_label), getString(R.string.lt07_hero_title), getString(R.string.lt07_hero_sub),
        getString(R.string.lt07_pill_idle), dark = true, icon = R.drawable.ic_list
    )

    private fun render(st: LookupUi) {
        b.results.removeAllViews()
        b.pickTitle.visibility = View.GONE
        b.btnConfirm.visibility = View.GONE
        when (st) {
            LookupUi.Idle -> b.state.hide()
            LookupUi.Searching -> b.state.showLoading()
            LookupUi.NotFound -> {
                b.state.hide()
                b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.lt07_invalid_title), getString(R.string.lt07_invalid_message))
            }
            is LookupUi.Failed -> {
                b.state.hide()
                b.banner.show(FeedbackBanner.Type.ERROR, getString(if (st.offline) R.string.state_offline_title else R.string.state_error_title), st.message)
            }
            is LookupUi.Found -> {
                b.state.hide()
                b.banner.hide()
                b.pickTitle.visibility = if (st.items.size > 1) View.VISIBLE else View.GONE
                st.items.forEach { addCandidate(it) }
                b.btnConfirm.visibility = if (!done && vm.selectedId != null) View.VISIBLE else View.GONE
            }
        }
    }

    private fun addCandidate(a: CounterAppointment) {
        val row = ItemMenuRowBinding.inflate(layoutInflater, b.results, false)
        bindRow(
            row,
            RowItem(
                a.id, "${a.patientName} · ${a.patientId}",
                "${TimeUtil.formatDateTime(a.startUtc)} · ${getString(R.string.doctor_display_name, a.doctorName)} · ${a.status?.label.orEmpty()}",
                R.drawable.ic_user,
            )
        )
        if (vm.selectedId == a.id) row.root.strokeColor = androidx.core.content.ContextCompat.getColor(requireContext(), R.color.teal_primary)
        if (vm.selectedId == a.id) row.root.strokeWidth = (2 * resources.displayMetrics.density).toInt()
        row.root.setOnClickListener { if (!done) { vm.selectedId = a.id; render(vm.ui.value ?: return@setOnClickListener) } }
        b.results.addView(row.root)
    }

    private fun onOutcome(o: CounterOutcome) {
        when (o) {
            is CounterOutcome.CheckIn -> when (val r = o.result) {
                is CheckInResult.Success -> {
                    showDone(getString(R.string.lt07_success_title),
                        getString(R.string.lt07_success_message, r.queueNo) + if (r.late) " · " + getString(R.string.lt07_late_note) else "",
                        FeedbackBanner.Type.SUCCESS)
                }
                is CheckInResult.AlreadyCheckedIn ->
                    showDone(getString(R.string.lt07_already_title), getString(R.string.lt07_already_message, r.queueNo), FeedbackBanner.Type.INFO)
                is CheckInResult.NotAllowed ->
                    b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.lt07_not_allowed_title), r.message)
            }
            is CounterOutcome.Failed ->
                b.banner.show(FeedbackBanner.Type.ERROR, getString(if (o.offline) R.string.state_offline_title else R.string.state_error_title), o.message)
            is CounterOutcome.Reorder -> Unit
        }
    }

    private fun showDone(title: String, message: String, type: FeedbackBanner.Type) {
        done = true
        b.banner.show(type, title, message)
        b.btnConfirm.visibility = View.GONE
        b.btnOpenQueue.visibility = View.VISIBLE
        b.btnNext.visibility = View.VISIBLE
        b.hero.bind(getString(R.string.lt07_hero_label), getString(R.string.lt07_hero_title), getString(R.string.lt07_hero_sub),
            getString(R.string.lt07_pill_done), dark = true, icon = R.drawable.ic_list)
    }

    override fun onResume() { super.onResume(); if (scanning && _b != null) { b.scanView.resume(); b.scanView.decodeSingle(onScanned) } }
    override fun onPause() { if (scanning && _b != null) b.scanView.pause(); super.onPause() }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        private const val ARG_CODE = "code"
        fun newInstance(code: String) = Lt07CheckInFragment().apply { arguments = bundleOf(ARG_CODE to code) }
    }
}
