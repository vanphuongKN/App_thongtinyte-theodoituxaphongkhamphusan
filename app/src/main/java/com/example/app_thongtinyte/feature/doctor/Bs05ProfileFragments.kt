package com.example.app_thongtinyte.feature.doctor

import com.example.app_thongtinyte.core.ui.promptText
import androidx.lifecycle.lifecycleScope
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
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.Notice
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.PregnancyUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.DoctorProfileView
import com.example.app_thongtinyte.data.repository.HoSoBacSiRepository
import com.example.app_thongtinyte.data.repository.ProfileAccess
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import kotlinx.coroutines.launch
import androidx.core.widget.doAfterTextChanged
import com.example.app_thongtinyte.data.model.PregnancyProfile

/** BS05 (danh sách) · Hồ sơ đang phụ trách – tab "Theo dõi". */
class Bs05ProfilesFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: DoctorViewModel by activityViewModels()
    private var query =""
    private val host get() = requireActivity() as BaseRoleActivity

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bs05_list_title), getString(R.string.doctor_breadcrumb), getString(R.string.bs05_list_subtitle))
        b.tilSearch.visibility = View.VISIBLE
        b.tilSearch.hint = getString(R.string.bs05_search_hint)
        b.etSearch.doAfterTextChanged {
            query = it?.toString().orEmpty()
            vm.profiles.value?.let(::veDanhSach)
        }
        vm.profiles.observe(viewLifecycleOwner, ::veDanhSach)
        vm.reloadProfiles()
    }
    private fun veDanhSach(st: UiState<List<Pair<PregnancyProfile, String>>>) {
        b.container.removeAllViews()
        b.state.render(st, onRetry = vm::reloadProfiles)
        if (st is UiState.Empty) b.state.showEmpty(getString(R.string.bs05_list_empty_title), getString(R.string.bs05_list_empty_message))
        val all = (st as? UiState.Content)?.data ?: return
        val found = all.filter { (p, patient) -> khopHoSo(query, patient, p.id, p.patientId) }
        if (found.isEmpty()) b.state.showEmpty(getString(R.string.bs05_search_none_title), getString(R.string.bs05_search_none_message))
        found.forEach { (p, patient) ->
            val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
            val age = PregnancyUtil.gestationalAge(p.lmpDay)?.toString()
            bindRow(r, RowItem(p.id, patient, listOfNotNull(p.name, age).joinToString(" · "), R.drawable.ic_info))
            r.root.setOnClickListener { host.show(Bs05ProfileFragment.newInstance(p.id)) }
            b.container.addView(r.root)
        }
    }
    private fun renderList(st: UiState<List<Pair<PregnancyProfile, String>>>?) {
        st ?: return
        b.container.removeAllViews()
        b.state.render(st, onRetry = vm::reloadProfiles)
        if (st is UiState.Empty) b.state.showEmpty(getString(R.string.bs05_list_empty_title), getString(R.string.bs05_list_empty_message))
        val all = (st as? UiState.Content)?.data ?: return
        val query = b.etSearch.text?.toString().orEmpty()
        val shown = all.filter { (p, patient) -> khopHoSo(query, patient, p.patientId, p.id, p.name) }
        if (shown.isEmpty()) {
            b.state.showEmpty(getString(R.string.bs05_search_none_title), getString(R.string.bs05_search_none_message))
            return
        }
        shown.forEach { (p, patient) ->
            val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
            val age = PregnancyUtil.gestationalAge(p.lmpDay)?.toString()
            bindRow(r, RowItem(p.id, patient, listOfNotNull(p.name, age).joinToString(" · "), R.drawable.ic_info))
            r.root.setOnClickListener { host.show(Bs05ProfileFragment.newInstance(p.id)) }
            b.container.addView(r.root)
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        /** Bỏ dấu và đổi về chữ thường để "nguyen" khớp "Nguyễn", "dang" khớp "Đặng". */
        internal fun boDau(s: String): String =
            java.text.Normalizer.normalize(s.trim().lowercase(), java.text.Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
                .replace('đ', 'd')

        /** Từ khóa rỗng thì khớp tất cả; ngược lại khớp khi có ít nhất một trường chứa từ khóa (không phân biệt hoa thường, dấu). */
        internal fun khopHoSo(query: String, vararg fields: String): Boolean {
            val q = boDau(query)
            return q.isEmpty() || fields.any { boDau(it).contains(q) }
        }
    }
}

class Bs05ProfileViewModel(app: Application, handle: SavedStateHandle) : AndroidViewModel(app) {
    private val profileId: String = handle["profileId"]!!
    private val repo = HoSoBacSiRepository()
    private val _state = MutableLiveData<UiState<ProfileAccess>>(UiState.Loading)
    val state: LiveData<UiState<ProfileAccess>> = _state

    init { load() }

    fun load() {
        viewModelScope.launch {
            _state.value = UiState.Loading
            _state.value = try {
                UiState.Content(repo.open(SessionManager.get(getApplication()).requireUserId(), profileId))
            } catch (e: DbException) {
                UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION)
            }
        }
    }
}

/** BS05 (chi tiết) · Hồ sơ bệnh nhân: tuổi thai, tiền sử/dị ứng, phân công; xác nhận / điều chỉnh tuổi thai. Hết quyền → màn "hết quyền xem". */
class Bs05ProfileFragment : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    private val b get() = _b!!
    private val vm: Bs05ProfileViewModel by viewModels()
    private val doctorVm: DoctorViewModel by activityViewModels()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(R.string.bs05_title), onBack = { parentFragmentManager.popBackStack() })
        parentFragmentManager.setFragmentResultListener(ConfirmGestationSheet.RESULT_KEY, viewLifecycleOwner) { _, _ ->
            b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.bs05_confirmed_title), getString(R.string.bs05_confirmed_message))
            vm.load(); doctorVm.reloadProfiles()
        }
        vm.state.observe(viewLifecycleOwner) { st ->
            b.container.removeAllViews()
            b.pregHero.visibility = View.GONE
            b.btnPrimary.visibility = View.GONE
            val ok = b.state.render(st, onRetry = vm::load)
            val access = (st as? UiState.Content)?.data
            when (access) {
                is ProfileAccess.Allowed -> render(access.view)
                ProfileAccess.Denied -> b.state.showEmpty(getString(R.string.bs05_denied_title), getString(R.string.bs05_denied_message))
                ProfileAccess.NotFound -> b.state.showEmpty(getString(R.string.state_error_title), getString(R.string.lt04_not_found))
                null -> Unit
            }
            if (ok && access is ProfileAccess.Allowed) b.state.hide()
        }
    }

    private fun render(v: DoctorProfileView) {
        val p = v.profile
        b.appBar.setSubtitle("${v.patientName} · ${p.patientId} · ${p.id.takeLast(6)}")
        b.pregHero.visibility = View.VISIBLE
        b.pregHero.bind(p, home = false)
        val age = PregnancyUtil.gestationalAge(p.lmpDay)

        fun row(title: String, sub: String, icon: Int, onClick: (() -> Unit)? = null) {
            val r = ItemMenuRowBinding.inflate(layoutInflater, b.container, false)
            bindRow(r, RowItem(title, title, sub, icon))
            onClick?.let { c -> r.root.setOnClickListener { c() } }
            b.container.addView(r.root)
        }
        val history = listOfNotNull(p.history?.takeIf { it.isNotBlank() }, p.allergy?.takeIf { it.isNotBlank() }).joinToString(" · ")
        row(getString(R.string.bs05_row_history), history.ifEmpty { getString(R.string.bs05_row_history_note) }, R.drawable.ic_info)
        row(
            getString(R.string.bs05_row_assign),
            if (v.assignmentActive) getString(R.string.bs05_row_assign_active, p.id.takeLast(6), v.assignedDoctorName.orEmpty())
            else getString(R.string.bs05_row_assign_none, p.id.takeLast(6)), R.drawable.ic_user
        )
        row(
            getString(R.string.bs05_row_age),
            if (p.confirmed && age != null) "$age" + (v.confirmedUtc?.let { " · " + TimeUtil.formatDate(it) } ?: "") else getString(R.string.bs05_row_age_none),
            R.drawable.ic_baby
        )
        p.dueDay?.let { row(getString(R.string.bs05_row_due), DateUtil.formatDmy(it), R.drawable.ic_cal) }
        v.basis?.takeIf { it.isNotBlank() }?.let { row(getString(R.string.bs05_row_basis), it, R.drawable.ic_file) }
        if (v.assignmentActive) row(getString(R.string.moc_doctor_row), getString(R.string.moc_doctor_sub), R.drawable.ic_cal) {
            (requireActivity() as BaseRoleActivity).show(com.example.app_thongtinyte.feature.patient.Bn16MocFragment.forDoctor(p.id))
        }
        if (v.assignmentActive) row(getString(R.string.bs05_plan_row), getString(R.string.bs05_plan_sub), R.drawable.ic_baby) {
            (requireActivity() as BaseRoleActivity).show(Bs10PlanFragment.newInstance(p.id))
        }

        b.btnPrimary.visibility = View.VISIBLE
        b.btnPrimary.setText(R.string.bs05_confirm_btn)
        b.btnPrimary.setOnClickListener { ConfirmGestationSheet.show(parentFragmentManager, p.id, p.lmpDay) }
        // kết thúc thai kỳ (đã sinh / kết thúc): để mẹ có thể mở thai kỳ mới
        if (v.assignmentActive) {
            b.btnSecondary.visibility = View.VISIBLE
            b.btnSecondary.setText(R.string.bs05_close_btn)
            b.btnSecondary.setOnClickListener {
                promptText(R.string.bs05_close_btn, R.string.bs05_close_hint, R.string.bs05_close_btn, message = getString(R.string.bs05_close_msg), icon = R.drawable.ic_baby) { reason ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        try {
                            val me = SessionManager.get(requireContext()).requireUserId()
                            when (val r = HoSoBacSiRepository().closeProfile(me, p.id, reason)) {
                                com.example.app_thongtinyte.data.repository.ChangeResult.Success -> { doctorVm.reloadProfiles(); parentFragmentManager.popBackStack() }
                                is com.example.app_thongtinyte.data.repository.ChangeResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                            }
                        } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
                    }
                }
            }
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        fun newInstance(profileId: String) = Bs05ProfileFragment().apply { arguments = bundleOf("profileId" to profileId) }
    }

}
