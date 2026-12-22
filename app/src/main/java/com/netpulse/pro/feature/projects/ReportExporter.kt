package com.netpulse.pro.feature.projects

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.netpulse.pro.core.data.local.AuditRecordEntity
import com.netpulse.pro.core.data.local.LanDeviceEntity
import com.netpulse.pro.core.data.local.ProjectSiteEntity
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportExporter {

    private val dateFmt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
    private val fileFmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)

    /**
     * Generates a professional PDF acceptance report (Biên bản nghiệm thu) using Android PdfDocument.
     */
    fun exportPdfReport(
        context: Context,
        site: ProjectSiteEntity?,
        audits: List<AuditRecordEntity>,
        lanDevices: List<LanDeviceEntity>
    ): File {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(dir, "NetPulse_Report_${fileFmt.format(Date())}.pdf")

        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4
        val page = doc.startPage(pageInfo)
        val c = page.canvas

        val bgPaint = Paint().apply { color = Color.WHITE }
        c.drawRect(0f, 0f, 595f, 842f, bgPaint)

        val headerPaint = Paint().apply {
            color = Color.parseColor("#0B0F17")
            isAntiAlias = true
        }
        c.drawRect(0f, 0f, 595f, 76f, headerPaint)

        val titlePaint = Paint().apply {
            color = Color.parseColor("#00E5FF")
            textSize = 20f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val subPaint = Paint().apply {
            color = Color.LTGRAY
            textSize = 11f
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#1E293B")
            textSize = 11f
            isAntiAlias = true
        }
        val sectionPaint = Paint().apply {
            color = Color.parseColor("#0284C7")
            textSize = 13f
            isFakeBoldText = true
            isAntiAlias = true
        }

        c.drawText("NETPULSE PRO — BIÊN BẢN NGHIỆM THU MẠNG", 32f, 36f, titlePaint)
        c.drawText("Ngày xuất: ${dateFmt.format(Date())}", 32f, 56f, subPaint)

        var y = 104f
        c.drawText("1. THÔNG TIN CÔNG TRÌNH", 32f, y, sectionPaint)
        y += 18f
        c.drawText("Công trình: ${site?.name ?: "Chưa gắn hồ sơ"}", 36f, y, bodyPaint); y += 15f
        c.drawText("Khách hàng: ${site?.customer ?: "—"} | Kỹ thuật viên: ${site?.technician ?: "—"}", 36f, y, bodyPaint); y += 15f
        c.drawText("Địa chỉ: ${site?.address ?: "—"}", 36f, y, bodyPaint); y += 22f

        c.drawText("2. KẾT QUẢ AUTO-AUDIT & SPEEDTEST (${audits.size} bản ghi)", 32f, y, sectionPaint)
        y += 18f
        audits.take(10).forEach { a ->
            val line = "${dateFmt.format(Date(a.createdAtMs))} | ${a.ssid} | Điểm: ${a.score}/100 | DL: ${fmt(a.downloadMbps)} UL: ${fmt(a.uploadMbps)} Mbps | Bloat: ${a.bufferbloatGrade}"
            c.drawText(line.take(95), 36f, y, bodyPaint)
            y += 15f
        }
        if (audits.isEmpty()) {
            c.drawText("Chưa có dữ liệu Auto-Audit / Speedtest.", 36f, y, bodyPaint)
            y += 15f
        }
        y += 12f

        c.drawText("3. DANH SÁCH THIẾT BỊ LAN (${lanDevices.size} thiết bị)", 32f, y, sectionPaint)
        y += 18f
        lanDevices.take(20).forEach { d ->
            if (y > 800f) return@forEach
            val trust = if (d.isTrusted) "Tin cậy" else "LẠ"
            val line = "${d.ip} | ${d.mac} | ${d.vendor} | ${d.openPorts.ifBlank { "—" }} | $trust"
            c.drawText(line.take(98), 36f, y, bodyPaint)
            y += 14f
        }

        doc.finishPage(page)
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    fun exportLanCsv(context: Context, lanDevices: List<LanDeviceEntity>): File {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(dir, "NetPulse_LAN_${fileFmt.format(Date())}.csv")
        val sb = StringBuilder("IP,MAC,Hostname,Vendor,OpenPorts,Trusted,Gateway,RTT_ms\n")
        lanDevices.forEach { d ->
            sb.append("${d.ip},${d.mac},\"${d.hostname}\",\"${d.vendor}\",\"${d.openPorts}\",${d.isTrusted},${d.isGateway},${fmt(d.rttMs)}\n")
        }
        file.writeText(sb.toString(), Charsets.UTF_8)
        return file
    }

    fun shareFile(context: Context, file: File, mimeType: String, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    private fun fmt(v: Double): String = String.format(Locale.US, "%.1f", v)
}
