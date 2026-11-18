package com.example.app_thongtinyte.feature.admin

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.databinding.FragmentAdminSegmentedBinding
import com.example.app_thongtinyte.feature.refund.Qtv09RefundFragment

/** Một mục của tab quản trị: nhãn trên thanh chọn và cách dựng màn (màn con chạy ở chế độ nhúng: không có đầu trang riêng). */
class SegmentItem(val label: Int, val create: () -> Fragment)

/** Khung tab quản trị có thanh chọn mục; mục đang chọn được giữ khi xoay máy. */
abstract class AdminSegmentedFragment : Fragment() {
    private var _b: FragmentAdminSegmentedBinding? = null
    private val b get() = _b!!
    protected abstract val subtitleRes: Int
    protected abstract val items: List<SegmentItem>
    private var current = 0

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentAdminSegmentedBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        current = savedInstanceState?.getInt("seg") ?: 0
        b.header.bind(getString(subtitleRes)) { showAccountSheet() }
        b.segment.setItems(items.map { getString(it.label) }, current)
        b.segment.onSelect = { i -> current = i; show(i) }
        if (savedInstanceState == null) show(current)
    }

    private fun show(i: Int) {
        val f = items[i].create()
        f.arguments = (f.arguments ?: Bundle()).apply { putBoolean("embedded", true) }
        childFragmentManager.beginTransaction().replace(R.id.seg_content, f).commit()
    }

    /** Đổi nhãn một mục (ví dụ thêm số yêu cầu đang chờ). */
    protected fun setSegmentLabel(index: Int, label: String) { _b?.segment?.setLabel(index, label) }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("seg", current) }
    override fun onDestroyView() { _b = null; super.onDestroyView() }
}

/** Tab Lịch & dịch vụ: Lịch làm việc (QTV06) | Biểu giá & Dịch vụ (QTV05). */
class AdminScheduleTabFragment : AdminSegmentedFragment() {
    override val subtitleRes = R.string.at_sched_sub
    override val items = listOf(
        SegmentItem(R.string.at_sched_work) { Qtv06ScheduleFragment() },
        SegmentItem(R.string.at_sched_price) { Qtv05ServicesFragment() },
    )
}

/** Tab Hoàn phí: Xét duyệt hoàn phí (QTV09) | Nhật ký hoạt động (QTV13). */
class AdminRefundTabFragment : AdminSegmentedFragment() {
    override val subtitleRes = R.string.at_refund_sub
    override val items = listOf(
        SegmentItem(R.string.at_refund_review) { Qtv09RefundFragment() },
        SegmentItem(R.string.at_refund_audit) { Qtv13AuditFragment.newInstance("") },
    )
}
