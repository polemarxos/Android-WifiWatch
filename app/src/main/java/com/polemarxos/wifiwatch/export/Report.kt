package com.polemarxos.wifiwatch.export

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.polemarxos.wifiwatch.R
import com.polemarxos.wifiwatch.core.Csv
import com.polemarxos.wifiwatch.core.NetworkProfile
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** CSV and PDF files of a network's devices, written to cache/export for sharing. */
object Report {
    private fun dir(context: Context) = File(context.cacheDir, "export").apply { mkdirs(); listFiles()?.forEach { it.delete() } }

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())

    fun csv(context: Context, n: NetworkProfile): File {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val f = File(dir(context), "WifiWatch_${stamp()}.csv")
        f.writeText("\uFEFF" + Csv.devices(n.shownName, n.devices) { if (it > 0) fmt.format(Date(it)) else "" })
        return f
    }

    fun pdf(context: Context, n: NetworkProfile, typeName: (com.polemarxos.wifiwatch.core.DeviceType) -> String): File {
        val f = File(dir(context), "WifiWatch_${stamp()}.pdf")
        val doc = PdfDocument()
        val w = 595
        val h = 842
        val margin = 40f
        val title = Paint().apply { textSize = 18f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val head = Paint().apply { textSize = 9f; typeface = Typeface.DEFAULT_BOLD; isAntiAlias = true }
        val body = Paint().apply { textSize = 9f; isAntiAlias = true }
        val grey = Paint().apply { textSize = 9f; color = 0xFF666666.toInt(); isAntiAlias = true }
        val line = Paint().apply { color = 0xFFDDDDDD.toInt(); strokeWidth = 0.7f }
        val cols = floatArrayOf(margin, 190f, 270f, 345f, 450f)
        val heads = listOf(
            context.getString(R.string.col_name), "IP", context.getString(R.string.col_type),
            context.getString(R.string.col_maker), context.getString(R.string.col_status),
        )
        val df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        var pageNo = 0
        var page: PdfDocument.Page? = null
        var y = 0f
        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, pageNo).create())
            val c = page!!.canvas
            y = margin + 10
            if (pageNo == 1) {
                c.drawText("WifiWatch · ${n.shownName}", margin, y, title); y += 18
                c.drawText("${context.getString(R.string.report_date)}: ${df.format(Date())} · ${n.gatewayIp}/${n.prefix} · " +
                    context.getString(R.string.report_count, n.devices.size), margin, y, grey)
                y += 22
            }
            heads.forEachIndexed { i, t -> c.drawText(t, cols[i], y, head) }
            y += 5
            c.drawLine(margin, y, w - margin, y, line)
            y += 13
        }
        fun fit(s: String, width: Float): String {
            var t = s
            while (t.length > 1 && body.measureText(t) > width) t = t.dropLast(2) + "…"
            return t
        }
        newPage()
        for (d in n.devices) {
            if (y > h - margin) newPage()
            val c = page!!.canvas
            val status = buildList {
                if (d.trusted) add(context.getString(R.string.trusted))
                add(context.getString(if (d.online) R.string.online else R.string.offline))
                if (d.openPorts.isNotEmpty()) add(context.getString(R.string.report_ports, d.openPorts.joinToString(",")))
            }.joinToString(" · ")
            c.drawText(fit(d.shownName, cols[1] - cols[0] - 6), cols[0], y, body)
            c.drawText(d.ip, cols[1], y, body)
            c.drawText(fit(typeName(d.shownType), cols[3] - cols[2] - 6), cols[2], y, body)
            c.drawText(fit(d.vendor ?: d.model ?: "", cols[4] - cols[3] - 6), cols[3], y, body)
            c.drawText(fit(status, w - margin - cols[4]), cols[4], y, body)
            y += 15
        }
        page?.let { doc.finishPage(it) }
        f.outputStream().use { doc.writeTo(it) }
        doc.close()
        return f
    }
}
