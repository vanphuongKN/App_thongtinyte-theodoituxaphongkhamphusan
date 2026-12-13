package com.example.app_thongtinyte.feature.doctor

import android.app.Application
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.Event
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.Notice
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.DoctorCase
import com.example.app_thongtinyte.data.repository.CompleteResult
import com.example.app_thongtinyte.data.repository.KhamBenhRepository
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import kotlinx.coroutines.launch

data class CompletionData(val case: DoctorCase, val check: KhamBenhRepository.CompletionCheck)

class Bs09ViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val appointmentId: String = handle["appointmentId"]!!
    private val doctorId get() = SessionManager.get(getApplication()).requireUserId()
    private val repo = KhamBenhRepository()

    private val _state = MutableLiveData<UiState<CompletionData>>(UiState.Loading)
    val state: LiveData<UiState<CompletionData>> = _state
    private val _result = MutableLiveData<Event<Pair<CompleteResult?, String?>>?>(null)
    val result: LiveData<Event<Pair<CompleteResult?, String?>>?> = _result
    private val _busy = MutableLiveData(false)
    val busy: LiveData<Boolean> = _busy

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                val c = repo.case(doctorId, appointmentId)
                val chk = repo.completionCheck(doctorId, appointmentId)
                if (c == null || chk == null) UiState.Error("Không tìm thấy ca khám này.") else UiState.Content(CompletionData(c, chk))
            } catch (e: DbException) {
                UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }

    fun complete() {
        if (_busy.value == true) return
        _busy.value = true
        viewModelScope.launch {
            val out = try { repo.completeExam(doctorId, appointmentId) to null } catch (e: DbException) { null to e.userMessage }
            _busy.value = false
            _result.value = Event(out)
            if (out.first !is CompleteResult.Done) load()
        }
    }
}

/** BS09 · Hoàn tất ca khám: kiểm tra kết quả/đơn thuốc/khoản thu rồi đóng ca (lập hóa đơn, báo bệnh nhân) trong một transaction. */
class Bs09CompleteFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Bs09ViewModel by viewModels()
    private val doctorVm: DoctorViewModel by activityViewModels()
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bs09_title), onBack = { parentFragmentManager.popBackStack() })
        b.hero.visibility = View.VISIBLE
        b.hero.bind(getString(R.string.bs09_hero_label), getString(R.string.bs09_hero_title), getString(R.string.bs09_hero_sub), icon = R.drawable.ic_info)
        b.btnPrimary.visibility = View.VISIBLE
        b.btnPrimary.setText(R.string.bs09_complete)
        b.btnPrimary.setOnClickListener { b.banner.hide(); vm.complete() }
        b.btnSecondary.visibility = View.VISIBLE
        b.btnSecondary.setText(R.string.bs09_back_result)
        b.btnSecondary.setOnClickListener { parentFragmentManager.popBackStack() }

        vm.state.observe(viewLifecycleOwner) { st ->
            b.container.removeAllViews()
            val ok = b.state.render(st, onRetry = vm::load)
            b.btnPrimary.isEnabled = false
            if (st is UiState.Content) render(st.data)
            if (!ok) return@observe
        }
        vm.busy.observe(viewLifecycleOwner) { busy ->
            val d = (vm.state.value as? UiState.Content)?.data
            b.btnPrimary.isEnabled = !busy && d != null && canComplete(d)
            b.btnPrimary.setText(if (busy) R.string.bs09_completing else R.string.bs09_complete)
        }
        vm.result.observe(viewLifecycleOwner) { ev ->
            val (res, err) = ev?.consume() ?: return@observe
            when (res) {
                is CompleteResult.Done -> {
                    doctorVm.announce(Notice(FeedbackBanner.Type.SUCCESS, getString(R.string.bs02_completed_title),
                        getString(R.string.bs02_completed_message, res.invoiceNumber, formatVnd(res.amount))))
                    doctorVm.reloadQueue()
                    host.selectTab(0)
                }
                is CompleteResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), res.message)
                null -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_offline_title), err.orEmpty())
            }
        }
    }

    private fun canComplete(d: CompletionData) = d.check.signedRecord && !d.check.draftRecord && !d.check.draftPrescription

    private fun render(d: CompletionData) {
        b.appBar.setSubtitle(getString(R.string.bs09_subtitle, d.case.code))
        fun row(title: String, sub: String, icon: Int, warn: Boolean = false) {
            val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
            bindRow(r, RowItem(title, title, sub, icon, warn)); b.container.addView(r.root)
        }
        val recordReady = d.check.signedRecord && !d.check.draftRecord
        val recordSub = when {
            d.check.draftRecord -> "Đang có bản nháp điều chỉnh chưa xác nhận"
            d.check.signedRecord -> getString(R.string.bs09_result_signed)
            else -> getString(R.string.bs09_result_none)
        }
        row(getString(R.string.bs09_row_result), recordSub, R.drawable.ic_file, warn = !recordReady)
        row(
            getString(R.string.bs09_row_rx),
            getString(when { d.check.draftPrescription -> R.string.bs09_rx_draft; d.check.issuedPrescription -> R.string.bs09_rx_issued; else -> R.string.bs09_rx_none }),
            R.drawable.ic_pill, warn = d.check.draftPrescription
        )
        row(getString(R.string.bs09_row_fee), getString(R.string.bs09_fee_sub, d.case.serviceName, formatVnd(d.check.invoiceAmount)), R.drawable.ic_card)
        b.btnPrimary.isEnabled = canComplete(d) && vm.busy.value != true
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        fun newInstance(appointmentId: String) = Bs09CompleteFragment().apply { arguments = bundleOf("appointmentId" to appointmentId) }
    }
}
