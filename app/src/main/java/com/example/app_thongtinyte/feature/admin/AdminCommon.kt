package com.example.app_thongtinyte.feature.admin

import android.content.Context
import android.os.Bundle
import androidx.core.os.bundleOf
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.ChoiceItem
import com.example.app_thongtinyte.core.ui.FormField
import com.example.app_thongtinyte.core.ui.checkSheet
import com.example.app_thongtinyte.core.ui.chooseSheet
import com.example.app_thongtinyte.core.ui.confirmSheet
import com.example.app_thongtinyte.core.ui.infoSheet
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.formDialog
import com.example.app_thongtinyte.core.ui.promptText
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.model.StaffAccount
import com.example.app_thongtinyte.data.repository.AdminMedicine
import com.example.app_thongtinyte.data.repository.AdminOverview
import com.example.app_thongtinyte.data.repository.AdminResult
import com.example.app_thongtinyte.data.repository.AdminService
import com.example.app_thongtinyte.data.repository.AdminSpecialty
import com.example.app_thongtinyte.data.repository.AssignmentRow
import com.example.app_thongtinyte.data.repository.AuditRow
import com.example.app_thongtinyte.data.repository.ConfigItem
import com.example.app_thongtinyte.data.repository.DichVuRepository
import com.example.app_thongtinyte.data.repository.QuanTriRepository
import com.example.app_thongtinyte.data.repository.TaiKhoanRepository
import com.example.app_thongtinyte.feature.refund.Qtv09RefundFragment
import kotlinx.coroutines.launch

// Hàm dùng chung cho các màn quản trị (QTV04…QTV13). Sửa file này phải báo cả nhóm vì ai cũng dùng.
/** Chạy một thao tác quản trị rồi báo kết quả; [onDone] nhận phần dữ liệu trả kèm (ví dụ mật khẩu tạm). */
internal fun PageFragment<*>.runAdmin(banner: FeedbackBanner, okText: Int, reload: () -> Unit, onDone: ((String?) -> Unit)? = null, block: suspend (String) -> AdminResult) {
    viewLifecycleOwner.lifecycleScope.launch {
        try {
            when (val r = block(SessionManager.get(requireContext()).requireUserId())) {
                is AdminResult.Done -> { banner.show(FeedbackBanner.Type.SUCCESS, getString(okText)); reload(); onDone?.invoke(r.extra) }
                is AdminResult.NotAllowed -> banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
            }
        } catch (e: DbException) { banner.show(FeedbackBanner.Type.ERROR, getString(if (e.kind == DbException.Kind.CONNECTION) R.string.state_offline_title else R.string.state_error_title), e.userMessage) }
    }
}

internal fun Fragment_notify(f: androidx.fragment.app.Fragment, title: Int, text: String) {
    f.infoSheet(f.getString(title), text, R.drawable.ic_shield)
}
