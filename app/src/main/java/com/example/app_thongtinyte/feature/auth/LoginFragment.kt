package com.example.app_thongtinyte.feature.auth

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.session.Role
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.BaseRoleActivity
import com.example.app_thongtinyte.core.ui.RoleRouter
import com.example.app_thongtinyte.core.ui.ScreenHost
import com.example.app_thongtinyte.databinding.FragmentLoginBinding
import com.google.android.material.snackbar.Snackbar

/** Màn đăng nhập dùng chung (BN01 / LT01 / BS01 / QTV01) – nội dung theo [LoginVariant]. */
class LoginFragment : Fragment() {

    private var _b: FragmentLoginBinding? = null
    private val b get() = _b!!
    private val vm: LoginViewModel by viewModels()
    private val variant by lazy { LoginVariant.valueOf(requireArguments().getString(ARG_VARIANT)!!) }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentLoginBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val v = variant
        b.tvBreadcrumb.setText(v.breadcrumb)
        b.tvTitle.setText(v.title)
        b.tvSubtitle.setText(v.subtitle)
        b.tvHeroTitle.setText(v.heroTitle)
        b.tvHeroSub.setText(v.heroSub)
        b.tilIdentifier.hint = getString(v.identifierHint)
        b.etIdentifier.inputType = v.identifierInputType
        b.btnRegister.visibility = if (v.showRegister) View.VISIBLE else View.GONE
        b.btnForgot.visibility = if (v.showForgot) View.VISIBLE else View.GONE
        if (v.infoTitle != null && v.infoBody != null) {
            b.cardInfo.visibility = View.VISIBLE
            b.tvInfoTitle.setText(v.infoTitle)
            b.tvInfoBody.setText(v.infoBody)
        }

        b.btnLogin.setOnClickListener { submit() }
        b.btnRegister.setOnClickListener { (requireActivity() as ScreenHost).show(Bn02AuthFragment()) }
        b.btnForgot.setOnClickListener { showForgot() }

        vm.state.observe(viewLifecycleOwner) { render(it) }
    }

    private fun submit() {
        val id = b.etIdentifier.text?.toString().orEmpty().trim()
        val pass = b.etPassword.text?.toString().orEmpty()
        b.tilIdentifier.error = if (id.length < 5) getString(R.string.login_error_identifier) else null
        b.tilPassword.error = if (pass.isEmpty()) getString(R.string.login_error_password) else null
        if (b.tilIdentifier.error == null && b.tilPassword.error == null) vm.login(id, pass, if (variant.anyRole) null else variant.role)
    }

    private fun render(st: LoginUiState) {
        b.btnLogin.isEnabled = st !is LoginUiState.Loading
        b.btnLogin.setText(if (st is LoginUiState.Loading) R.string.action_login_loading else R.string.action_login)
        when (st) {
            is LoginUiState.Success -> {
                SessionManager.get(requireContext()).save(st.session)
                vm.consume()
                val act = requireActivity()
                if (act is BaseRoleActivity) act.onLoggedIn() else RoleRouter.open(act, st.session.role)   // man chung: mo dung vai tro cua tai khoan
            }
            is LoginUiState.Error -> {
                when (st.kind) {
                    LoginUiState.Kind.CREDENTIALS -> b.tilPassword.error = getString(R.string.login_error_credentials)
                    LoginUiState.Kind.LOCKED -> b.tilPassword.error = getString(R.string.login_error_locked)
                    LoginUiState.Kind.ROLE -> b.tilPassword.error = getString(R.string.login_error_role)
                    LoginUiState.Kind.CONNECTION ->
                        Snackbar.make(b.root, st.message.orEmpty(), Snackbar.LENGTH_INDEFINITE)
                            .setAction(R.string.retry) { submit() }.show()
                }
                vm.consume()
            }
            else -> Unit
        }
    }

    private fun showForgot() {
        if (variant.role == Role.PATIENT) { (requireActivity() as ScreenHost).show(Bn02AuthFragment()); return }
        val body = if (variant.role == Role.PATIENT) R.string.forgot_patient_body else R.string.forgot_staff_body
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.forgot_title).setMessage(body).setPositiveButton(R.string.ok, null).show()
    }

    override fun onDestroyView() { _b = null; super.onDestroyView() }

    companion object {
        private const val ARG_VARIANT = "variant"
        fun newInstance(v: LoginVariant) = LoginFragment().apply {
            arguments = Bundle().apply { putString(ARG_VARIANT, v.name) }
        }
    }
}
