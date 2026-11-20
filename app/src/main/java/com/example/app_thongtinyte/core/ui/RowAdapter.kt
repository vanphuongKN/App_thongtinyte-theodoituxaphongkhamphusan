package com.example.app_thongtinyte.core.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding

/** Dữ liệu một hàng chuẩn (Row/Card trong Figma): icon + tiêu đề + mô tả; [warn] = nền vàng cảnh báo. */
data class RowItem(
    val id: String,
    val title: String,
    val subtitle: String,
    @DrawableRes val icon: Int = R.drawable.ic_shield,
    val warn: Boolean = false,
    val chip: String? = null,
)

/**
 * Adapter dùng chung cho MỌI danh sách hàng chuẩn (bài 8: RecyclerView + ListAdapter + DiffUtil).
 * Màn cần dữ liệu riêng chỉ việc map sang [RowItem], không cần viết adapter mới.
 */
class RowAdapter(private val onClick: ((RowItem) -> Unit)? = null) :
    ListAdapter<RowItem, RowAdapter.Holder>(Diff) {

    class Holder(val b: ItemMenuRowBinding) : RecyclerView.ViewHolder(b.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemMenuRowBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(h: Holder, position: Int) {
        val item = getItem(position)
        bindRow(h.b, item)
        h.b.root.setOnClickListener(if (onClick != null) View.OnClickListener { onClick.invoke(item) } else null)
        h.b.root.isClickable = onClick != null
    }

    private object Diff : DiffUtil.ItemCallback<RowItem>() {
        override fun areItemsTheSame(a: RowItem, b: RowItem) = a.id == b.id
        override fun areContentsTheSame(a: RowItem, b: RowItem) = a == b
    }
}

/** Đổ [RowItem] vào một hàng chuẩn; cũng dùng cho các hàng cố định bằng `<include>`. */
fun bindRow(b: ItemMenuRowBinding, item: RowItem) {
    b.rowTitle.text = item.title
    b.rowSubtitle.text = item.subtitle
    b.rowIcon.setImageResource(item.icon)
    val ctx = b.root.context
    // cảnh báo: ô icon vàng (thẻ vẫn trắng như Figma); thường: ô icon hồng
    b.root.setCardBackgroundColor(ContextCompat.getColor(ctx, R.color.surface))
    b.rowIcon.setBackgroundResource(if (item.warn) R.drawable.bg_badge_amber else R.drawable.bg_badge_pink)
    b.rowIcon.imageTintList = ContextCompat.getColorStateList(ctx, if (item.warn) R.color.warn_text else R.color.teal_primary)
    b.rowChip.visibility = if (item.chip.isNullOrEmpty()) View.GONE else View.VISIBLE
    b.rowChip.text = item.chip
    if (item.warn) { b.rowChip.setBackgroundResource(R.drawable.bg_chip_amber); b.rowChip.setTextColor(ContextCompat.getColor(ctx, R.color.warn_text)) }
    else { b.rowChip.setBackgroundResource(R.drawable.bg_chip_pink); b.rowChip.setTextColor(ContextCompat.getColor(ctx, R.color.teal_primary)) }
    b.rowSubtitle.visibility = if (item.subtitle.isEmpty()) View.GONE else View.VISIBLE
}
