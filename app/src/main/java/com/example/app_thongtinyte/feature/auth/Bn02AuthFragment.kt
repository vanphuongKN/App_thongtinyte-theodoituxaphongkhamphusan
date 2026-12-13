package com.example.app_thongtinyte.feature.auth

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.FormField
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.ui.formDialog
import com.example.app_thongtinyte.data.repository.AuthStep
import com.example.app_thongtinyte.data.repository.XacThucRepository
import kotlinx.coroutines.launch

/**
 * BN02 · Xác thực tài khoản: đăng ký tài khoản bệnh nhân, khôi phục mật khẩu, liên kết hồ sơ tạo tại quầy.
 * Mã xác thực là MÔ PHỎNG: hiện ngay trên màn hình (không gửi email/SMS thật), hết hạn sau 10 phút, sai 5 lần thì khóa mã.
 */
class Bn02AuthFragment : PageFragment<Unit>() {
    override val titleRes = R.string.bn02_title
    override fun subtitle(data: Unit?) = getString(R.string.bn02_subtitle)
    override fun loader(): suspend (Context, Bundle) -> Unit = { _, _ -> }

    override fun render(data: Unit, p: PageScope) {
        p.hero(getString(R.string.bn02_hero_label), getString(R.string.bn02_hero_title), getString(R.string.bn02_hero_sub), icon = R.drawable.ic_shield)
        p.row(getString(R.string.bn02_register), getString(R.string.bn02_register_sub), R.drawable.ic_user) { register() }
        p.row(getString(R.string.bn02_recover), getString(R.string.bn02_recover_sub), R.drawable.ic_info) { recover() }
        p.row(getString(R.string.bn02_link), getString(R.string.bn02_link_sub), R.drawable.ic_users) { link() }
        p.row(getString(R.string.bn02_note_title), getString(R.string.bn02_note_body), R.drawable.ic_shield)
    }

    private fun launch(block: suspend () -> AuthStep, onStep: (AuthStep) -> Unit) {
        viewLifecycleOwner.lifecycleScope.launch {
            try { onStep(block()) }
            catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(if (e.kind == DbException.Kind.CONNECTION) R.string.state_offline_title else R.string.state_error_title), e.userMessage) }
        }
    }

    private fun fail(s: AuthStep.NotAllowed) = b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), s.message)

    /** Hiện mã mô phỏng rồi mở hộp nhập mã để hoàn tất. */
    private fun showCode(code: String, then: () -> Unit) {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(R.string.bn02_code_title).setMessage(getString(R.string.bn02_code_body, code))
            .setPositiveButton(R.string.bn02_code_enter) { _, _ -> then() }.setCancelable(false).show()
    }

    private fun register() {
        formDialog(R.string.bn02_register, listOf(FormField(R.string.bn02_f_email, kind = FormField.Kind.EMAIL), FormField(R.string.bn02_f_name), FormField(R.string.bn02_f_phone, kind = FormField.Kind.PHONE), FormField(R.string.bn02_f_password, kind = FormField.Kind.PASSWORD)), R.string.bn02_next) { v ->
            launch({ XacThucRepository().startRegister(v[0], v[1], v[2], v[3]) }) { st ->
                when (st) {
                    is AuthStep.CodeIssued -> showCode(st.code) { enterCode(R.string.bn02_register) { code -> XacThucRepository().verifyRegister(v[2], code) } }
                    is AuthStep.NotAllowed -> fail(st)
                    AuthStep.Done -> Unit
                }
            }
        }
    }

    private fun recover() {
        formDialog(R.string.bn02_recover, listOf(FormField(R.string.bn02_f_identifier)), R.string.bn02_next) { v ->
            launch({ XacThucRepository().startRecover(v[0]) }) { st ->
                when (st) {
                    is AuthStep.CodeIssued -> showCode(st.code) {
                        formDialog(R.string.bn02_recover, listOf(FormField(R.string.bn02_f_code, kind = FormField.Kind.NUMBER), FormField(R.string.bn02_f_new_password, kind = FormField.Kind.PASSWORD)), R.string.bn02_confirm) { w ->
                            launch({ XacThucRepository().finishRecover(v[0], w[0], w[1]) }) { r -> finish(r, R.string.bn02_recovered) }
                        }
                    }
                    is AuthStep.NotAllowed -> fail(st)
                    AuthStep.Done -> Unit
                }
            }
        }
    }

    private fun link() {
        formDialog(R.string.bn02_link, listOf(FormField(R.string.bn02_f_phone, kind = FormField.Kind.PHONE), FormField(R.string.bn02_f_code, kind = FormField.Kind.NUMBER), FormField(R.string.bn02_f_email, kind = FormField.Kind.EMAIL, required = false), FormField(R.string.bn02_f_new_password, kind = FormField.Kind.PASSWORD)), R.string.bn02_confirm) { v ->
            launch({ XacThucRepository().claimLink(v[0], v[1], v[2].ifEmpty { null }, v[3]) }) { r -> finish(r, R.string.bn02_linked) }
        }
    }

    private fun enterCode(title: Int, verify: suspend (String) -> AuthStep) {
        formDialog(title, listOf(FormField(R.string.bn02_f_code, kind = FormField.Kind.NUMBER)), R.string.bn02_confirm) { w ->
            launch({ verify(w[0]) }) { r -> finish(r, R.string.bn02_registered) }
        }
    }

    private fun finish(r: AuthStep, okText: Int) {
        when (r) {
            AuthStep.Done -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(okText)); com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setMessage(okText).setPositiveButton(R.string.bn02_to_login) { _, _ -> parentFragmentManager.popBackStack() }.show() }
            is AuthStep.NotAllowed -> fail(r)
            is AuthStep.CodeIssued -> Unit
        }
    }
}
