package com.example.app_thongtinyte.feature.doctor

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.core.os.bundleOf
import com.example.app_thongtinyte.R
import com.example.app_thongtinyte.core.session.SessionManager
import com.example.app_thongtinyte.core.ui.PageFragment
import com.example.app_thongtinyte.core.ui.PageScope
import com.example.app_thongtinyte.core.util.DateUtil
import com.example.app_thongtinyte.core.util.TimeUtil
import com.example.app_thongtinyte.data.model.BenhAn
import com.example.app_thongtinyte.data.model.Prescription
import com.example.app_thongtinyte.data.repository.BenhAnRepository
import com.example.app_thongtinyte.data.repository.DonThuocRepository

/**
 * BS13 · Lịch sử & phiên bản: các phiên bản bệnh án và đơn thuốc của một ca (nháp / đã xác nhận / bản cũ bị thay), kèm lý do điều chỉnh.
 * Chỉ đọc; bản đã xác nhận không bao giờ bị sửa tại chỗ.
 */
class Bs13HistoryFragment : PageFragment<Pair<List<BenhAn>, List<Prescription>>>() {
    override val titleRes = R.string.bs13_title
    override fun subtitle(data: Pair<List<BenhAn>, List<Prescription>>?) = getString(R.string.bs13_subtitle)

    override fun loader(): suspend (Context, Bundle) -> Pair<List<BenhAn>, List<Prescription>> = { ctx, args ->
        val me = SessionManager.get(ctx).requireUserId(); val id = args.getString("appointmentId")!!
        BenhAnRepository().versions(me, id) to DonThuocRepository().versions(me, id)
    }

    private fun statusText(s: String) = when (s) { "DRAFT" -> getString(R.string.bs13_draft); "SIGNED", "ISSUED" -> getString(R.string.bs13_final); else -> getString(R.string.bs13_replaced) }

    override fun render(data: Pair<List<BenhAn>, List<Prescription>>, p: PageScope) {
        val (records, rxs) = data
        p.hero(getString(R.string.bs13_hero_label), getString(R.string.bs13_hero_title), getString(R.string.bs13_hero_sub), icon = R.drawable.ic_file)
        if (records.isEmpty() && rxs.isEmpty()) p.row(getString(R.string.bs13_none), getString(R.string.bs13_none_sub), R.drawable.ic_file)
        records.sortedByDescending { it.version }.forEach { r ->
            p.row(getString(R.string.bs13_record, r.version, statusText(r.status)), (r.signedUtc?.let { TimeUtil.formatDateTime(it) } ?: getString(R.string.bs13_not_signed)) + (r.adjustReason?.let { "\n" + getString(R.string.bs13_reason, it) } ?: ""), R.drawable.ic_file, warn = r.status == "DRAFT") {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(getString(R.string.bs13_record, r.version, statusText(r.status)))
                    .setMessage(listOfNotNull(r.symptoms, r.findings, r.conclusion?.let { getString(R.string.bs13_conclusion, it) }, r.advice, r.followUpDay?.let { getString(R.string.bs13_followup, DateUtil.formatDmy(it)) }).joinToString("\n\n"))
                    .setPositiveButton(R.string.action_close, null).show()
            }
        }
        rxs.sortedByDescending { it.version }.forEach { x ->
            p.row(getString(R.string.bs13_rx, x.code, x.version, statusText(x.status)), getString(R.string.bs13_rx_sub, x.items.size) + (x.adjustReason?.let { "\n" + getString(R.string.bs13_reason, it) } ?: ""), R.drawable.ic_pill, warn = x.status == "DRAFT") {
                com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext()).setTitle(x.code).setMessage(x.items.joinToString("\n") { "${it.name} ${it.strength} · ${it.dose} · ${it.instructions}" }.ifEmpty { getString(R.string.bs13_none) })
                    .setPositiveButton(R.string.action_close, null).show()
            }
        }
    }

    companion object { fun newInstance(appointmentId: String) = Bs13HistoryFragment().apply { arguments = bundleOf("appointmentId" to appointmentId) } }
}
