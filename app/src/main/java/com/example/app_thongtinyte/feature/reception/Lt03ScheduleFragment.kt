package com.example.app_thongtinyte.feature.reception

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.RowAdapter
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.applyQuietly
import com.example.app_thongtinyte.core.ui.autoRefresh
import com.example.app_thongtinyte.core.ui.loadList
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.CounterAppointment
import com.example.app_thongtinyte.data.repository.TiepNhanRepository
import com.example.app_thongtinyte.databinding.FragmentLt03ScheduleBinding
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Tra cứu lịch (mã lịch / tên / SĐT). Từ khóa trống = mọi lịch còn hiệu lực từ hôm nay. */
class Lt03ViewModel(private val repo: TiepNhanRepository = TiepNhanRepository()) : ViewModel() {
    private val _state = MutableLiveData<UiState<List<CounterAppointment>>>(UiState.Loading)
    val state: LiveData<UiState<List<CounterAppointment>>> = _state
    private var query = ""
    private var job: Job? = null

    init { fetch() }

    fun search(text: String) {
        if (text == query) return
        query = text
        job?.cancel()
        job = viewModelScope.launch { delay(300); load() }
    }

    fun fetch() { job?.cancel(); job = viewModelScope.launch { load() } }

    /** Tải lại âm thầm với từ khóa hiện tại (màn tự làm mới); bỏ kết quả nếu người dùng vừa đổi từ khóa. */
    suspend fun refresh() {
        val q = query
        val fresh = loadList("Không có lịch phù hợp", "Thử mã lịch, tên hoặc số điện thoại khác.") { repo.search(q) }
        if (q == query) _state.applyQuietly(fresh)
    }

    private suspend fun load() {
        _state.value = UiState.Loading
        _state.value = loadList("Không có lịch phù hợp", "Thử mã lịch, tên hoặc số điện thoại khác.") { repo.search(query) }
    }
}

/** LT03 · Lịch khám (tab "Lịch khám"). */
class Lt03ScheduleFragment : Fragment() {
    private var _b: FragmentLt03ScheduleBinding? = null
    private val b get() = _b!!
    private val vm: Lt03ViewModel by viewModels()
    private val host get() = requireActivity() as BaseRoleActivity
    private var current: List<CounterAppointment> = emptyList()

    private val adapter = RowAdapter { item ->
        current.firstOrNull { it.id == item.id }?.let { host.show(Lt04DetailFragment.newInstance(it.id)) }
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentLt03ScheduleBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.lt03_title), getString(R.string.reception_breadcrumb), getString(R.string.lt03_subtitle))
        b.hero.bind(
            getString(R.string.lt03_hero_label), getString(R.string.lt03_hero_title), getString(R.string.lt03_hero_sub),
            dark = false, icon = R.drawable.ic_cal
        )
        b.rv.adapter = adapter
        b.etSearch.doAfterTextChanged { vm.search(it?.toString().orEmpty()) }
        b.btnBookFor.setOnClickListener { host.show(Lt05PatientsFragment()) }
        autoRefresh { vm.refresh() }   // thấy lịch do máy khác đặt / hủy / check-in; cũng chạy ngay khi quay lại màn

        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = vm::fetch)
            b.rv.visibility = if (ok) View.VISIBLE else View.INVISIBLE
            current = (st as? UiState.Content)?.data.orEmpty()
            adapter.submitList(current.map { toRow(it) })
        }
    }

    private fun toRow(a: CounterAppointment) = RowItem(
        id = a.id,
        title = getString(R.string.lt03_row_title, a.code, a.patientName),
        subtitle = getString(R.string.lt03_row_sub, TimeUtil.formatDateTime(a.startUtc), a.status?.label.orEmpty()),
        icon = R.drawable.ic_cal,
        warn = a.late,
    )

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
