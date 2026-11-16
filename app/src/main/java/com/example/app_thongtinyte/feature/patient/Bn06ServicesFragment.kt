package com.example.app_thongtinyte.feature.patient

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.RowItem
import com.example.app_thongtinyte.core.ui.UiState
import com.example.app_thongtinyte.core.ui.bindRow
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.Doctor
import com.example.app_thongtinyte.data.model.Service
import com.example.app_thongtinyte.databinding.FragmentBn06ServicesBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.example.app_thongtinyte.databinding.ItemServiceBinding

/** BN06 · Chọn dịch vụ: chọn dịch vụ → thấy bác sĩ thực hiện → chọn bác sĩ để sang BN07. */
class Bn06ServicesFragment : Fragment() {
    private var _b: FragmentBn06ServicesBinding? = null
    private val b get() = _b!!
    private val vm: Bn06ServicesViewModel by viewModels()

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentBn06ServicesBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(
            title = getString(R.string.bn06_title),
            onBack = { parentFragmentManager.popBackStack() }
        )

        vm.services.observe(viewLifecycleOwner) { st ->
            b.state.render(st, onRetry = vm::reload)
            b.servicesContainer.removeAllViews()
            if (st is UiState.Content) {
                b.appBar.setSubtitle(getString(R.string.bn06_subtitle, st.data.size))
                renderServices(st.data, vm.selectedId.value)
            }
        }
        vm.selectedId.observe(viewLifecycleOwner) { id ->
            (vm.services.value as? UiState.Content)?.let { renderServices(it.data, id) }
        }
        vm.doctors.observe(viewLifecycleOwner) { renderDoctors(it) }
    }

    private fun renderServices(list: List<Service>, selectedId: String?) {
        b.servicesContainer.removeAllViews()
        list.forEach { svc ->
            val item = ItemServiceBinding.inflate(layoutInflater, b.servicesContainer, false)
            bindService(item, svc, svc.id == selectedId)
            item.root.setOnClickListener { vm.select(svc.id) }
            b.servicesContainer.addView(item.root)
        }
    }

    private fun renderDoctors(st: UiState<List<Doctor>>) {
        b.doctorsContainer.removeAllViews()
        val show = st is UiState.Content
        b.doctorsTitle.visibility = if (show) View.VISIBLE else View.GONE
        b.cardBefore.visibility = if (show) View.VISIBLE else View.GONE
        if (st !is UiState.Content) return
        val service = vm.selectedService() ?: return
        st.data.forEach { d ->
            val row = ItemMenuRowBinding.inflate(layoutInflater, b.doctorsContainer, false)
            bindRow(
                row,
                RowItem(
                    d.id, getString(R.string.doctor_display_name, d.name),
                    listOfNotNull(d.specialty, d.room).joinToString(" · "), R.drawable.ic_user
                )
            )
            row.root.setOnClickListener {
                (requireActivity() as BaseRoleActivity).show(Bn07BookingFragment.newInstance(service.id, d.id))
            }
            b.doctorsContainer.addView(row.root)
        }
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        /** Đổ dữ liệu một dịch vụ; [selected] = nền teal đậm, chữ trắng (như Figma). */
        fun bindService(item: ItemServiceBinding, svc: Service, selected: Boolean) {
            val ctx = item.root.context
            item.svcTitle.text = ctx.getString(R.string.service_title_chevron, svc.name)
            item.svcMeta.text = ctx.getString(R.string.bn06_service_meta, formatVnd(svc.price), svc.durationMin)
            item.svcDesc.text = svc.description
            item.svcDesc.visibility = if (svc.description.isNullOrBlank()) View.GONE else View.VISIBLE
            item.root.setCardBackgroundColor(ContextCompat.getColor(ctx, if (selected) R.color.teal_primary else R.color.surface))
            val titleColor = ContextCompat.getColor(ctx, if (selected) R.color.white else R.color.text_primary)
            val metaColor = ContextCompat.getColor(ctx, if (selected) R.color.teal_tint else R.color.text_secondary)
            item.svcTitle.setTextColor(titleColor)
            item.svcMeta.setTextColor(titleColor)
            item.svcDesc.setTextColor(metaColor)
            item.svcIcon.background = ContextCompat.getDrawable(ctx, if (selected) R.drawable.bg_circle_white_20 else R.drawable.bg_icon_badge)
            item.svcIcon.setColorFilter(ContextCompat.getColor(ctx, if (selected) R.color.white else R.color.teal_primary))
        }
    }
}
