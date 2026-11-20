package com.example.app_thongtinyte.feature.admin

import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import com.example.app_thongtinyte.core.ui.ChoiceItem
import com.example.app_thongtinyte.core.ui.FormField
import com.example.app_thongtinyte.core.ui.chooseSheet
import com.example.app_thongtinyte.core.ui.formDialog
import androidx.lifecycle.lifecycleScope
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.db.DbException
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.FeedbackBanner
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.data.repository.ChangeResult
import com.example.app_thongtinyte.data.repository.MauPhanHoiRepository
import com.example.app_thongtinyte.data.repository.ReplyTemplate
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

/** QTV10 · Mẫu phản hồi: quản trị thêm / sửa / bật tắt mẫu hành chính cho lễ tân (LT12). */
class Qtv10TemplatesFragment : PageFragment<List<ReplyTemplate>>() {
    override val titleRes = R.string.qtv10_title
    override val reloadOnResume = true
    override fun subtitle(data: List<ReplyTemplate>?) = getString(R.string.qtv10_subtitle)

    override fun loader(): suspend (Context, Bundle) -> List<ReplyTemplate> = { _, _ -> MauPhanHoiRepository().all() }

    override fun render(data: List<ReplyTemplate>, p: PageScope) {
        p.hero(getString(R.string.qtv10_hero_label), getString(R.string.qtv10_hero_title), getString(R.string.qtv10_hero_sub), icon = R.drawable.ic_chat)
        if (data.isEmpty()) p.row(getString(R.string.qtv10_none_title), getString(R.string.qtv10_none_sub), R.drawable.ic_chat)
        data.forEach { t ->
            p.row(t.name + if (t.active) "" else " (" + getString(R.string.qtv10_off) + ")", t.group + " · " + t.content.take(80), R.drawable.ic_chat, warn = !t.active) { actions(t) }
        }
        p.button(1, R.string.qtv10_new) { edit(null) }
    }

    private fun actions(t: ReplyTemplate) {
        chooseSheet(t.name, listOf(
            ChoiceItem(getString(R.string.qtv10_edit), getString(R.string.qtv10_edit_sub), R.drawable.ic_file),
            ChoiceItem(getString(if (t.active) R.string.qtv10_disable else R.string.qtv10_enable), getString(if (t.active) R.string.qtv10_off_sub else R.string.qtv10_on_sub), R.drawable.ic_settings, warn = t.active),
        ), subtitle = t.group, icon = R.drawable.ic_chat) { i ->
            if (i == 0) edit(t) else act { a -> MauPhanHoiRepository().setActive(a, t.id, !t.active) }
        }
    }

    private fun edit(t: ReplyTemplate?) {
        formDialog(if (t == null) R.string.qtv10_new else R.string.qtv10_edit, listOf(
            FormField(R.string.qtv10_f_name, t?.name.orEmpty()), FormField(R.string.qtv10_f_group, t?.group.orEmpty()), FormField(R.string.qtv10_f_content, t?.content.orEmpty(), FormField.Kind.MULTILINE),
        ), R.string.qtv10_save, message = getString(R.string.qtv10_form_note), icon = R.drawable.ic_chat) { v ->
            act { a -> MauPhanHoiRepository().save(a, t?.id, v[0], v[1], v[2]) }
        }
    }

    private fun act(block: suspend (String) -> ChangeResult) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                when (val r = block(SessionManager.get(requireContext()).requireUserId())) {
                    ChangeResult.Success -> { b.banner.show(FeedbackBanner.Type.SUCCESS, getString(R.string.qtv10_saved)); reload() }
                    is ChangeResult.NotAllowed -> b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), r.message)
                }
            } catch (e: DbException) { b.banner.show(FeedbackBanner.Type.ERROR, getString(R.string.state_error_title), e.userMessage) }
        }
    }
}
