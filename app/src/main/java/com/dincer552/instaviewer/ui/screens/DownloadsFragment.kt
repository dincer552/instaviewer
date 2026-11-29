package com.dincer552.instaviewer.ui.screens

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Environment
import android.provider.DocumentsContract
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.dincer552.instaviewer.R
import com.dincer552.instaviewer.util.DiagnosticsLog
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DownloadsFragment : Fragment() {
    private var list: LinearLayout? = null
    private var empty: TextView? = null
    private var sortSpinner: Spinner? = null
    private var sortMode = 0
    private val refreshHandler = Handler(Looper.getMainLooper())
    private val refreshRunnable = object : Runnable {
        override fun run() {
            if (!isAdded || !isResumed) return
            refreshDownloads()
            refreshHandler.postDelayed(this, 700L)
        }
    }
    private val density get() = resources.displayMetrics.density
    private fun Int.dp(): Int = (this * density).toInt()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.fragment_downloads, container, false)
        list = root.findViewById(R.id.downloads_list)
        empty = root.findViewById(R.id.downloads_empty)
        sortSpinner = root.findViewById(R.id.downloads_sort)
        val labels = listOf("Tarih · Yeni", "Tarih · Eski", "İsim · A–Z", "İsim · Z–A", "Boyut · Büyük", "Boyut · Küçük")
        sortSpinner?.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels)
        sortSpinner?.setSelection(sortMode, false)
        sortSpinner?.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                sortMode = position
                refreshDownloads()
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        root.findViewById<TextView>(R.id.downloads_refresh).setOnClickListener { refreshDownloads() }
        return root
    }

    override fun onResume() {
        super.onResume()
        refreshHandler.removeCallbacks(refreshRunnable)
        refreshHandler.post(refreshRunnable)
    }

    override fun onPause() {
        refreshHandler.removeCallbacks(refreshRunnable)
        super.onPause()
    }

    private data class DownloadRow(
        val id: Long, val title: String, val description: String, val status: Int,
        val reason: Int, val downloaded: Long, val total: Long, val localUri: Uri?, val modifiedAt: Long
    ) {
        val sizeForSort: Long get() = if (total > 0) total else downloaded
    }

    private fun refreshDownloads() {
        val context = context ?: return
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val rows = mutableListOf<DownloadRow>()
        try {
            manager.query(DownloadManager.Query())?.use { cursor ->
                val idCol = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleCol = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val descCol = cursor.getColumnIndex(DownloadManager.COLUMN_DESCRIPTION)
                val statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val reasonCol = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
                val downloadedCol = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalCol = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val uriCol = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                val dateCol = cursor.getColumnIndex(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
                while (cursor.moveToNext()) {
                    val title = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else "Video"
                    val description = if (descCol >= 0) cursor.getString(descCol).orEmpty() else ""
                    if (!description.contains("LinkViewer", true) && !title.startsWith("Instagram_", true)) continue
                    rows.add(
                        DownloadRow(
                            if (idCol >= 0) cursor.getLong(idCol) else -1L,
                            title, description,
                            if (statusCol >= 0) cursor.getInt(statusCol) else DownloadManager.STATUS_FAILED,
                            if (reasonCol >= 0) cursor.getInt(reasonCol) else 0,
                            if (downloadedCol >= 0) cursor.getLong(downloadedCol) else 0L,
                            if (totalCol >= 0) cursor.getLong(totalCol) else -1L,
                            if (uriCol >= 0) cursor.getString(uriCol)?.let(Uri::parse) else null,
                            if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                        )
                    )
                }
            }
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOADS_QUERY_ERROR", "DownloadManager kayıtları okunamadı", e)
            Toast.makeText(context, "İndirme listesi okunamadı.", Toast.LENGTH_SHORT).show()
        }

        val sorted = when (sortMode) {
            1 -> rows.sortedWith(compareBy<DownloadRow> { it.modifiedAt }.thenBy { it.id })
            2 -> rows.sortedWith(compareBy<DownloadRow, String>(String.CASE_INSENSITIVE_ORDER) { it.title })
            3 -> rows.sortedWith(compareByDescending<DownloadRow, String>(String.CASE_INSENSITIVE_ORDER) { it.title })
            4 -> rows.sortedWith(compareByDescending<DownloadRow> { it.sizeForSort }.thenByDescending { it.modifiedAt })
            5 -> rows.sortedWith(compareBy<DownloadRow> { it.sizeForSort }.thenByDescending { it.modifiedAt })
            else -> rows.sortedWith(compareByDescending<DownloadRow> { it.modifiedAt }.thenByDescending { it.id })
        }
        list?.removeAllViews()
        empty?.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
        sorted.forEach { list?.addView(createDownloadRow(it)) }
        DiagnosticsLog.add(context, "DOWNLOADS_REFRESH", "LinkViewer indirme kaydı: " + sorted.size + "; sort=" + sortMode)
    }

    private fun createDownloadRow(row: DownloadRow): View {
        val context = requireContext()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(), 13.dp(), 14.dp(), 12.dp())
            background = GradientDrawable().apply {
                setColor(Color.rgb(32, 35, 42))
                cornerRadius = 14.dp().toFloat()
                setStroke(1.dp(), Color.rgb(54, 58, 68))
            }
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = 12.dp()
            }
        }
        val titleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        titleRow.addView(TextView(context).apply {
            text = row.title
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        titleRow.addView(TextView(context).apply {
            text = statusLabel(row.status)
            textSize = 11f
            setTextColor(statusColor(row.status))
            setPadding(8.dp(), 5.dp(), 8.dp(), 5.dp())
            background = GradientDrawable().apply {
                val tint = statusColor(row.status)
                setColor(Color.argb(35, Color.red(tint), Color.green(tint), Color.blue(tint)))
                cornerRadius = 30.dp().toFloat()
            }
        })
        card.addView(titleRow)
        card.addView(TextView(context).apply {
            text = formatDate(row.modifiedAt) + "   ·   " + formatBytes(row.sizeForSort)
            textSize = 12f
            setTextColor(Color.LTGRAY)
            setPadding(0, 7.dp(), 0, 5.dp())
        })

        if (row.status == DownloadManager.STATUS_RUNNING || row.status == DownloadManager.STATUS_PENDING ||
            row.status == DownloadManager.STATUS_PAUSED) {
            card.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                isIndeterminate = row.total <= 0
                progress = if (row.total > 0) ((row.downloaded * 100) / row.total).toInt().coerceIn(0, 100) else 0
                progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(70, 205, 125))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 6.dp()))
            val progressLabel = if (row.total > 0) {
                formatBytes(row.downloaded) + " / " + formatBytes(row.total) + "  ·  " +
                    ((row.downloaded * 100) / row.total).toInt().coerceIn(0, 100) + "%"
            } else formatBytes(row.downloaded) + " indirildi"
            card.addView(TextView(context).apply {
                text = progressLabel
                textSize = 11f
                setTextColor(Color.LTGRAY)
                setPadding(0, 5.dp(), 0, 2.dp())
            })
        } else if (row.status == DownloadManager.STATUS_FAILED) {
            card.addView(TextView(context).apply {
                text = failureReason(row.reason)
                textSize = 11f
                setTextColor(Color.rgb(255, 150, 150))
                setPadding(0, 3.dp(), 0, 2.dp())
            })
        }

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
            setPadding(0, 10.dp(), 0, 0)
        }
        actions.addView(actionText("Oynat", row.status == DownloadManager.STATUS_SUCCESSFUL) {
            if (row.status == DownloadManager.STATUS_SUCCESSFUL) openDownloadedFile(row)
        })
        actions.addView(actionText("Klasörde göster", true) { showDownloadsFolder() })
        actions.addView(actionText("Sil", true, Color.rgb(255, 125, 125)) { confirmDelete(row) })
        card.addView(actions)
        return card
    }

    private fun actionText(label: String, enabled: Boolean, color: Int = Color.rgb(130, 190, 255), onClick: () -> Unit): TextView {
        return TextView(requireContext()).apply {
            text = label
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (enabled) color else Color.DKGRAY)
            setPadding(9.dp(), 8.dp(), 7.dp(), 8.dp())
            isClickable = enabled
            isFocusable = enabled
            if (enabled) setOnClickListener { onClick() }
        }
    }

    private fun statusLabel(status: Int): String = when (status) {
        DownloadManager.STATUS_PENDING -> "Sırada"
        DownloadManager.STATUS_RUNNING -> "İndiriliyor"
        DownloadManager.STATUS_PAUSED -> "Duraklatıldı"
        DownloadManager.STATUS_SUCCESSFUL -> "Tamamlandı"
        DownloadManager.STATUS_FAILED -> "Başarısız"
        else -> "Bilinmiyor"
    }

    private fun statusColor(status: Int): Int = when (status) {
        DownloadManager.STATUS_SUCCESSFUL -> Color.rgb(105, 210, 145)
        DownloadManager.STATUS_RUNNING -> Color.rgb(105, 180, 255)
        DownloadManager.STATUS_PENDING -> Color.rgb(245, 195, 90)
        DownloadManager.STATUS_PAUSED -> Color.rgb(245, 175, 85)
        DownloadManager.STATUS_FAILED -> Color.rgb(255, 125, 125)
        else -> Color.LTGRAY
    }

    private fun failureReason(reason: Int): String = when (reason) {
        DownloadManager.PAUSED_WAITING_TO_RETRY -> "Bağlantı yeniden denenecek."
        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Ağ bağlantısı bekleniyor."
        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Wi-Fi bağlantısı bekleniyor."
        DownloadManager.ERROR_CANNOT_RESUME -> "İndirme devam ettirilemiyor."
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Depolama alanı bulunamadı."
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "Dosya zaten mevcut."
        DownloadManager.ERROR_FILE_ERROR -> "Dosya yazma hatası."
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "Ağ aktarım hatası."
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Yetersiz depolama alanı."
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Çok fazla yönlendirme."
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Sunucunun HTTP yanıtı desteklenmiyor."
        DownloadManager.ERROR_UNKNOWN -> "Bilinmeyen indirme hatası."
        else -> "İndirme durumu: " + reason
    }

    private fun formatDate(timestamp: Long): String {
        if (timestamp <= 0L) return "Tarih yok"
        return runCatching {
            SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR")).format(Date(timestamp))
        }.getOrDefault("Tarih yok")
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "Boyut bilinmiyor"
        if (bytes < 1024) return "$bytes B"
        val symbols = java.text.DecimalFormatSymbols(Locale("tr", "TR"))
        val kb = bytes / 1024.0
        if (kb < 1024) return DecimalFormat("0.0", symbols).format(kb) + " KB"
        return DecimalFormat("0.00", symbols).format(kb / 1024.0) + " MB"
    }

    private fun openDownloadedFile(row: DownloadRow) {
        val context = context ?: return
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        try {
            val uri = manager.getUriForDownloadedFile(row.id) ?: row.localUri
            if (uri == null) {
                Toast.makeText(context, "Dosya konumu bulunamadı.", Toast.LENGTH_SHORT).show()
                return
            }
            val mime = context.contentResolver.getType(uri) ?: "video/*"
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_OPEN_ERROR", "İndirilen dosya açılamadı", e)
            Toast.makeText(context, "Dosyayı açacak uygulama bulunamadı.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showDownloadsFolder() {
        val context = context ?: return
        val folderUri = runCatching {
            DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                "primary:" + Environment.DIRECTORY_DOWNLOADS
            )
        }.getOrNull()
        try {
            if (folderUri == null) throw IllegalStateException("Downloads folder URI unavailable")
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(folderUri, "vnd.android.document/directory")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_FOLDER_OPEN_FALLBACK", "Klasör görünümü açılamadı; belge seçici deneniyor", e)
            try {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && folderUri != null) {
                        putExtra(DocumentsContract.EXTRA_INITIAL_URI, folderUri)
                    }
                }
                startActivity(Intent.createChooser(intent, "İndirilenler klasöründeki dosyayı seç"))
            } catch (fallback: Exception) {
                DiagnosticsLog.add(context, "DOWNLOAD_FOLDER_OPEN_ERROR", "İndirilenler klasörü açılamadı", fallback)
                Toast.makeText(context, "Dosyalar uygulamasından İndirilenler klasörünü aç.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmDelete(row: DownloadRow) {
        AlertDialog.Builder(requireContext())
            .setTitle("İndirme silinsin mi?")
            .setMessage(row.title + "\n\nBu işlem indirme kaydını ve DownloadManager tarafından tutulan dosyayı kaldırır.")
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Sil") { _, _ ->
                try {
                    val manager = requireContext().getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                    val removed = manager.remove(row.id)
                    DiagnosticsLog.add(requireContext(), "DOWNLOAD_REMOVED", "id=" + row.id + "; removed=" + removed)
                    refreshDownloads()
                    Toast.makeText(requireContext(), if (removed > 0) "İndirme silindi." else "İndirme kaydı kaldırılamadı.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    DiagnosticsLog.add(requireContext(), "DOWNLOAD_REMOVE_ERROR", "İndirme silinemedi", e)
                    Toast.makeText(requireContext(), "İndirme silinemedi.", Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    override fun onDestroyView() {
        list = null
        empty = null
        sortSpinner = null
        super.onDestroyView()
    }
}