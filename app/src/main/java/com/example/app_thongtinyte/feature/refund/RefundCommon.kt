package com.example.app_thongtinyte.feature.refund

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.FormField
import com.example.app_thongtinyte.core.ui.addInfoRows
import com.example.app_thongtinyte.core.ui.addSheetAction
import com.example.app_thongtinyte.core.ui.confirmSheet
import com.example.app_thongtinyte.core.ui.formDialog
import com.example.app_thongtinyte.core.ui.promptText
import com.example.app_thongtinyte.core.ui.showSheet
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.core.util.formatVnd
import com.example.app_thongtinyte.data.repository.HoanPhiRepository
import com.example.app_thongtinyte.data.repository.HoanPhiRepository.Result
import com.example.app_thongtinyte.data.repository.RefundView
import com.example.app_thongtinyte.data.repository.RefundablePayment
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

// Hàm dùng chung cho 3 màn hoàn phí (bệnh nhân BN13, lễ tân LT10, quản trị QTV09). Sửa file này phải báo cả nhóm.
/** Chạy một thao tác hoàn phí rồi báo kết quả trên banner của trang. */
internal fun PageFragment<*>.runRefund(banner: FeedbackBanner, okText: Int, reload: () -> Unit, block: suspend (String) -> Result) {
    viewLifecycleOwner.lifecycleScope.launch {
        try {
            when (val r = block(SessionManager.get(requireContext()).requireUserId())) {
                is Result.Done -> { banner.show(FeedbackBanner.Type.SUCCESS, getString(okText)); reload() }
                is Result.NotAllowed -> banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
            }
        } catch (e: DbException) { banner.show(FeedbackBanner.Type.ERROR, getString(if (e.kind == DbException.Kind.CONNECTION) R.string.state_offline_title else R.string.state_error_title), e.userMessage) }
    }
}

internal fun RefundView.line(ctx: Context) = ctx.getString(R.string.rf_row_sub, formatVnd(amount), statusLabel, TimeUtil.formatDayMonth(requestedUtc))
