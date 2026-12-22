package com.example.app_thongtinyte.core.ui

import android.content.res.ColorStateList
import android.text.InputType
import android.view.View
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.databinding.ItemFieldBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import com.example.app_thongtinyte.databinding.SheetBaseBinding
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/** Điều khiển một bảng thao tác đang mở. */
class SheetHandle(val dialog: BottomSheetDialog, private val b: SheetBaseBinding) {
    val content: LinearLayout get() = b.shContent
    fun error(message: String) = b.shBanner.show(FeedbackBanner.Type.ERROR, message)
    fun clearError() = b.shBanner.hide()
    fun dismiss() = dialog.dismiss()
}

/** Một lựa chọn trong [chooseSheet]. */
data class ChoiceItem(val title: String, val subtitle: String = "", @DrawableRes val icon: Int = R.drawable.ic_info, val warn: Boolean = false)

/**
 * Bảng thao tác dùng chung (thay cho hộp thoại hệ thống): tay nắm, tiêu đề + icon + hình mẹ & bé nhỏ, nội dung tùy ý,
 * nút chính (tùy chọn) và nút "Đóng". [onPrimary] tự quyết định có đóng bảng hay không (để báo lỗi tại chỗ).
 */
fun Fragment.showSheet(
    title: String, subtitle: String? = null, message: String? = null, @DrawableRes icon: Int = R.drawable.ic_info,
    @StringRes primary: Int? = null, danger: Boolean = false, art: MbArt = MbArt.BUMP,
    content: (SheetHandle) -> Unit = {}, onPrimary: ((SheetHandle) -> Unit)? = null,
): SheetHandle {
    val b = SheetBaseBinding.inflate(layoutInflater)
    val dialog = BottomSheetDialog(requireContext())
    val handle = SheetHandle(dialog, b)
    b.shTitle.text = title
    b.shSubtitle.text = subtitle; b.shSubtitle.visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
    b.shMessage.text = message; b.shMessage.visibility = if (message.isNullOrEmpty()) View.GONE else View.VISIBLE
    b.shIcon.setImageResource(icon)
    // hình minh họa xanh ngọc cũ lệch tông hồng của giao diện mới: ẩn đi để bảng gọn và đồng bộ
    b.shArt.visibility = View.GONE
    if (primary != null) {
        b.shPrimary.visibility = View.VISIBLE
        b.shPrimary.setText(primary)
        if (danger) b.shPrimary.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.danger))
        b.shPrimary.setOnClickListener { handle.clearError(); onPrimary?.invoke(handle) }
    }
    b.shSecondary.setOnClickListener { dialog.dismiss() }
    content(handle)
    dialog.setContentView(b.root)
    dialog.setOnShowListener { dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED; dialog.behavior.skipCollapsed = true }
    dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    dialog.show()
    return handle
}

/** Danh sách lựa chọn dạng hàng chuẩn (icon + tiêu đề + mô tả), bấm một hàng là chọn và đóng bảng. */
fun Fragment.chooseSheet(title: String, items: List<ChoiceItem>, subtitle: String? = null, @DrawableRes icon: Int = R.drawable.ic_list, onPick: (Int) -> Unit) {
    showSheet(title, subtitle, icon = icon, content = { h ->
        items.forEachIndexed { i, it ->
            val r = ItemMenuRowBinding.inflate(layoutInflater, h.content, false)
            bindRow(r, RowItem(i.toString(), it.title, it.subtitle, it.icon, it.warn))
            if (it.subtitle.isEmpty()) r.rowSubtitle.visibility = View.GONE
            r.root.isFocusable = false
            r.root.rippleColor = ContextCompat.getColorStateList(requireContext(), R.color.ripple_row)
            r.root.setOnClickListener { h.dismiss(); onPick(i) }
            h.content.addView(r.root)
        }
    })
}

/** Xác nhận một thao tác (có thể là thao tác nguy hiểm: nút đỏ). */
fun Fragment.confirmSheet(title: String, message: String, @StringRes positive: Int, danger: Boolean = false, @DrawableRes icon: Int = R.drawable.ic_info, onOk: () -> Unit) {
    showSheet(title, message = message, icon = icon, primary = positive, danger = danger, onPrimary = { h -> h.dismiss(); onOk() })
}

/** Thông tin chỉ đọc. */
fun Fragment.infoSheet(title: String, message: String, @DrawableRes icon: Int = R.drawable.ic_info) { showSheet(title, message = message, icon = icon) }

/** Chọn nhiều mục bằng ô tích (ví dụ bác sĩ thực hiện dịch vụ). [onOk] nhận trạng thái tích theo thứ tự. */
fun Fragment.checkSheet(title: String, items: List<Pair<String, Boolean>>, @StringRes positive: Int, subtitle: String? = null, @DrawableRes icon: Int = R.drawable.ic_users, onOk: (List<Boolean>) -> Unit) {
    val boxes = mutableListOf<MaterialCheckBox>()
    showSheet(title, subtitle, icon = icon, primary = positive, content = { h ->
        items.forEach { (label, checked) ->
            val box = MaterialCheckBox(requireContext()).apply { text = label; isChecked = checked; textSize = 15f; setTextColor(ContextCompat.getColor(context, R.color.text_primary)) }
            boxes += box; h.content.addView(box)
        }
    }, onPrimary = { h -> h.dismiss(); onOk(boxes.map { it.isChecked }) })
}

/** Bảng nhập nhiều ô; ô bắt buộc để trống thì báo lỗi ngay trên ô và không đóng bảng. [onOk] nhận giá trị đã cắt khoảng trắng. */
fun Fragment.formSheet(
    title: String, fields: List<FormField>, @StringRes positive: Int, subtitle: String? = null, message: String? = null,
    @DrawableRes icon: Int = R.drawable.ic_file, validate: ((List<String>) -> String?)? = null, onOk: (List<String>) -> Unit,
) {
    val inputs = mutableListOf<Pair<TextInputLayout, TextInputEditText>>()
    showSheet(title, subtitle, message, icon, primary = positive, content = { h ->
        fields.forEach { f ->
            val fb = ItemFieldBinding.inflate(layoutInflater, h.content, false)
            (fb.root as TextInputLayout).hint = getString(f.hint)
            fb.et.setText(f.initial)
            fb.et.inputType = when (f.kind) {
                FormField.Kind.MULTILINE -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                FormField.Kind.NUMBER -> InputType.TYPE_CLASS_NUMBER
                FormField.Kind.PHONE -> InputType.TYPE_CLASS_PHONE
                FormField.Kind.EMAIL -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                FormField.Kind.PASSWORD -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            }
            if (f.kind == FormField.Kind.PASSWORD) (fb.root as TextInputLayout).endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            if (f.kind == FormField.Kind.MULTILINE) { fb.et.minLines = 3; fb.et.maxLines = 8 }
            inputs += (fb.root as TextInputLayout) to fb.et
            h.content.addView(fb.root)
        }
    }, onPrimary = { h ->
        var ok = true
        inputs.forEachIndexed { i, (til, et) ->
            val empty = et.text?.toString().orEmpty().trim().isEmpty()
            til.error = if (fields[i].required && empty) getString(R.string.prompt_required) else null
            if (til.error != null) ok = false
        }
        if (ok) {
            val values = inputs.map { it.second.text?.toString().orEmpty().trim() }
            val err = validate?.invoke(values)
            if (err != null) h.error(err) else { h.dismiss(); onOk(values) }
        }
    })
}

/** Thêm các hàng thông tin chỉ đọc (tiêu đề, mô tả, icon) vào nội dung một bảng. */
fun Fragment.addInfoRows(h: SheetHandle, rows: List<Triple<String, String, Int>>) {
    rows.forEach { (title, sub, icon) ->
        val r = ItemMenuRowBinding.inflate(layoutInflater, h.content, false)
        bindRow(r, RowItem(title, title, sub, icon))
        h.content.addView(r.root)
    }
}

/** Thêm một nút phụ (nền nhạt, chữ đỏ khi [danger]) vào nội dung bảng, ví dụ "Từ chối". Bấm nút sẽ đóng bảng rồi chạy [onClick]. */
fun Fragment.addSheetAction(h: SheetHandle, @StringRes text: Int, danger: Boolean = false, onClick: () -> Unit) {
    val btn = layoutInflater.inflate(R.layout.item_sheet_action, h.content, false) as com.google.android.material.button.MaterialButton
    btn.setText(text)
    if (danger) btn.setTextColor(ContextCompat.getColor(requireContext(), R.color.danger))
    btn.setOnClickListener { h.dismiss(); onClick() }
    h.content.addView(btn)
}
