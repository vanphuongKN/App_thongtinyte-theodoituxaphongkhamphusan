package com.example.app_thongtinyte.core.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.databinding.FragmentDoctorPageBinding
import com.example.app_thongtinyte.databinding.ItemMenuRowBinding
import kotlinx.coroutines.launch

/** ViewModel tải một nguồn dữ liệu duy nhất; giữ kết quả qua xoay màn hình. Loader KHÔNG được tham chiếu Fragment. */
class LoaderViewModel<T>(
    private val appContext: Context, private val args: Bundle, private val loader: suspend (Context, Bundle) -> T,
) : ViewModel() {
    private val _state = MutableLiveData<UiState<T>>(UiState.Loading)
    val state: LiveData<UiState<T>> = _state
    private var started = false

    fun ensureLoaded() { if (!started) { started = true; load() } }

    fun load(silent: Boolean = false) {
        viewModelScope.launch {
            if (!silent || _state.value !is UiState.Content) _state.value = UiState.Loading
            _state.value = try { UiState.Content(loader(appContext, args)) }
            catch (e: DbException) { UiState.Error(e.userMessage, offline = e.kind == DbException.Kind.CONNECTION) }
        }
    }
}

/** Công cụ dựng nội dung trang: hero, hàng chuẩn, nút, thông báo. Mỗi lần dữ liệu đổi, [PageFragment.render] dựng lại từ đầu. */
class PageScope(private val f: PageFragment<*>, private val b: FragmentDoctorPageBinding) {
    val context: Context get() = f.requireContext()
    val banner get() = b.banner

    fun hero(label: String, title: String, info: String? = null, pill: String? = null, dark: Boolean = false, @DrawableRes icon: Int? = null, avatar: String? = null) {
        if (f.arguments?.getBoolean("embedded") == true) return   // nhúng trong tab có đầu trang riêng: bỏ thẻ hero
        b.hero.visibility = View.VISIBLE
        b.hero.bind(label, title, info, pill, dark, icon, avatar)
    }

    fun row(title: String, sub: String, @DrawableRes icon: Int = R.drawable.ic_info, warn: Boolean = false, chip: String? = null, onClick: (() -> Unit)? = null) {
        val r = ItemMenuRowBinding.inflate(f.layoutInflater, b.container, false)
        val displayTitle = if (onClick != null && chip == null) title.trimEnd().removeSuffix("›").trimEnd() else title
        bindRow(r, RowItem(title, displayTitle, sub, icon, warn, chip))
        // hàng chỉ để xem: bấm vào hiện bảng thông tin đầy đủ (không để bấm mà không thấy gì)
        val action = onClick ?: { if (sub.isNotBlank()) f.infoSheet(title, sub, icon) }
        r.root.setOnClickListener { action() }
        r.rowChev.visibility = if (onClick != null && chip == null) View.VISIBLE else View.GONE
        b.container.addView(r.root)
    }

    /** Nút số [slot] 1..4 (1 = đậm, 2 và 4 = nhạt, 3 = đậm). */
    fun button(slot: Int, @StringRes text: Int, enabled: Boolean = true, onClick: () -> Unit) {
        val btn = listOf(b.btnPrimary, b.btnSecondary, b.btnThird, b.btnFourth)[slot - 1]
        btn.visibility = View.VISIBLE; btn.setText(text); btn.isEnabled = enabled
        btn.setOnClickListener { b.banner.hide(); onClick() }
    }

    /** Thêm một view tùy ý (ví dụ biểu đồ) vào danh sách nội dung. */
    fun addView(v: View) { b.container.addView(v) }

    fun search(@StringRes hint: Int, onChange: (String) -> Unit) {
        if (b.tilSearch.visibility == View.VISIBLE) return
        b.tilSearch.visibility = View.VISIBLE; b.tilSearch.hint = f.getString(hint)
        b.etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = onChange(s?.toString().orEmpty())
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) = Unit
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) = Unit
        })
    }
}

/**
 * Khung một màn "danh sách / chi tiết" dùng bố cục trang chung: AppBar + hero + hàng + nút.
 * Lớp con chỉ khai báo tiêu đề, cách tải dữ liệu ([loader]) và cách dựng nội dung ([render]).
 */
abstract class PageFragment<T : Any> : Fragment() {
    private var _b: FragmentDoctorPageBinding? = null
    protected val b get() = _b!!
    private val vm: LoaderViewModel<T> by viewModels {
        val app = requireContext().applicationContext
        val args = Bundle(arguments ?: Bundle())
        val l = loader()
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <V : ViewModel> create(modelClass: Class<V>): V = LoaderViewModel(app, args, l) as V
        }
    }
    protected val host get() = requireActivity() as BaseRoleActivity

    @get:StringRes protected abstract val titleRes: Int
    protected open val showBack: Boolean get() = true
    protected open val reloadOnResume: Boolean get() = false
    protected open fun breadcrumb(): String? = null
    protected open fun subtitle(data: T?): String? = null

    /** Trả về lambda KHÔNG tham chiếu `this` (tạo repository bên trong lambda). */
    protected abstract fun loader(): suspend (Context, Bundle) -> T

    protected abstract fun render(data: T, p: PageScope)

    protected fun reload() = vm.load(silent = true)

    /** Thay đầu trang mặc định bằng một view khác (ví dụ AdminHeaderView của tab quản trị). */
    protected fun replaceAppBar(v: View) {
        b.appBar.visibility = View.GONE
        (b.appBar.parent as ViewGroup).addView(v, 0)
    }

    override fun onCreateView(i: LayoutInflater, c: ViewGroup?, s: Bundle?): View {
        _b = FragmentDoctorPageBinding.inflate(i, c, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.appBar.bind(getString(titleRes), breadcrumb(), subtitle(null), if (showBack) ({ parentFragmentManager.popBackStack() }) else null)
        // nhúng trong tab có đầu trang riêng (AdminSegmentedFragment): không hiện đầu trang của màn con
        if (arguments?.getBoolean("embedded") == true) b.appBar.visibility = View.GONE
        vm.state.observe(viewLifecycleOwner) { st ->
            val ok = b.state.render(st, onRetry = { vm.load() })
            b.container.removeAllViews()
            listOf(b.btnPrimary, b.btnSecondary, b.btnThird, b.btnFourth).forEach { it.visibility = View.GONE }
            b.hero.visibility = View.GONE
            if (ok && st is UiState.Content) {
                subtitle(st.data)?.let { b.appBar.setSubtitle(it) }
                render(st.data, PageScope(this, b))
            }
        }
        vm.ensureLoaded()
    }

    override fun onResume() { super.onResume(); if (reloadOnResume) vm.load(silent = true) }

    override fun onDestroyView() { _b = null; super.onDestroyView() }
}
