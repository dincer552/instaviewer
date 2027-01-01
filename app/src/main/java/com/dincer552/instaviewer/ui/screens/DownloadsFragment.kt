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
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.dincer552.instaviewer.downloader.InstagramDownloadWorker
import org.json.JSONArray
import org.json.JSONObject
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.core.content.ContextCompat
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
    private val lastTelemetry = mutableMapOf<Long, String>()
    private var lastObservedCount = -1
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
                if (sortMode != position) {
                    DiagnosticsLog.add(requireContext(), "DOWNLOAD_SORT_CHANGED", "sortMode=$position; label=${labels[position]}")
                }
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
        val reason: Int, val downloaded: Long, val total: Long, val localUri: Uri?, val modifiedAt: Long,
        val sourceUrl: String? = null, val stopped: Boolean = false, val isMediaStore: Boolean = false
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
                            if (dateCol >= 0) cursor.getLong(dateCol) else 0L,
                            description.substringAfter("url=", "").takeIf { it.isNotBlank() }?.let(Uri::decode)
                        )
                    )
                }
            }
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOADS_QUERY_ERROR", "DownloadManager kayıtları okunamadı", e)
            Toast.makeText(context, "İndirme listesi okunamadı.", Toast.LENGTH_SHORT).show()
        }

        addYtDlpMediaStoreRows(context, rows)
        rows.addAll(readStoppedDownloads())
        rows.forEach { row ->
            val percent = if (row.total > 0L) ((row.downloaded * 100L) / row.total).toInt().coerceIn(0, 100) else -1
            val signature = "${row.status}: ${if (row.status == DownloadManager.STATUS_RUNNING) (percent / 10) * 10 else percent}: reason=${row.reason}"
            val previous = lastTelemetry.put(row.id, signature)
            if (previous != signature) {
                DiagnosticsLog.add(context, "DOWNLOAD_STATE_CHANGED",
                    "id=${row.id}; title=${row.title}; status=${statusLabel(row.status)}; progress=${if (percent >= 0) "$percent%" else "unknown"}; downloaded=${row.downloaded}; total=${row.total}; reason=${row.reason}; failure=${if (row.status == DownloadManager.STATUS_FAILED) failureReason(row.reason) else "none"}")
            }
        }
        val liveIds = rows.map { it.id }.toSet()
        lastTelemetry.keys.retainAll(liveIds)
        if (lastObservedCount != rows.size) {
            DiagnosticsLog.add(context, "DOWNLOAD_LIST_COUNT", "count=${rows.size}")
            lastObservedCount = rows.size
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
    }

    private fun addYtDlpMediaStoreRows(context: Context, rows: MutableList<DownloadRow>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val collection = android.provider.MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            android.provider.MediaStore.MediaColumns._ID,
            android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
            android.provider.MediaStore.MediaColumns.SIZE,
            android.provider.MediaStore.MediaColumns.DATE_MODIFIED,
            android.provider.MediaStore.MediaColumns.MIME_TYPE
        )
        val selection = "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH}=? AND " +
            "(${android.provider.MediaStore.MediaColumns.MIME_TYPE} LIKE 'video/%' OR " +
            "${android.provider.MediaStore.MediaColumns.MIME_TYPE} LIKE 'audio/%')"
        try {
            context.contentResolver.query(
                collection, projection, selection,
                arrayOf(Environment.DIRECTORY_DOWNLOADS + "/InstaViewer/"),
                "${android.provider.MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.SIZE)
                val dateColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.MediaColumns.MIME_TYPE)
                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn).orEmpty()
                    val size = cursor.getLong(sizeColumn)
                    val date = cursor.getLong(dateColumn) * 1000L
                    val mime = cursor.getString(mimeColumn).orEmpty()
                    val uri = android.content.ContentUris.withAppendedId(collection, mediaId)
                    rows.add(DownloadRow(
                        id = -mediaId - 1L,
                        title = name,
                        description = "LinkViewer · YouTube",
                        status = DownloadManager.STATUS_SUCCESSFUL,
                        reason = 0,
                        downloaded = size,
                        total = size,
                        localUri = uri,
                        modifiedAt = date,
                        isMediaStore = true
                    ))
                }
            }
        } catch (error: Exception) {
            DiagnosticsLog.add(context, "YOUTUBE_MEDIASTORE_QUERY_ERROR", "yt-dlp dosyaları MediaStore üzerinden okunamadı", error)
        }
    }
    private fun createDownloadRow(row: DownloadRow): View {
        val context = requireContext()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(), 13.dp(), 14.dp(), 12.dp())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.amoledPanel))
                cornerRadius = 16.dp().toFloat()
                setStroke(1.dp(), ContextCompat.getColor(context, R.color.divider))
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
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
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
            setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
            setPadding(0, 7.dp(), 0, 5.dp())
        })

        if (row.status == DownloadManager.STATUS_RUNNING || row.status == DownloadManager.STATUS_PENDING ||
            row.status == DownloadManager.STATUS_PAUSED) {
            card.addView(ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                isIndeterminate = row.total <= 0
                progress = if (row.total > 0) ((row.downloaded * 100) / row.total).toInt().coerceIn(0, 100) else 0
                progressTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, R.color.colorSecondary))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 6.dp()))
            val progressLabel = if (row.total > 0) {
                formatBytes(row.downloaded) + " / " + formatBytes(row.total) + "  ·  " +
                    ((row.downloaded * 100) / row.total).toInt().coerceIn(0, 100) + "%"
            } else formatBytes(row.downloaded) + " indirildi"
            card.addView(TextView(context).apply {
                text = progressLabel
                textSize = 11f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.textSecondary))
                setPadding(0, 5.dp(), 0, 2.dp())
            })
        } else if (row.status == DownloadManager.STATUS_FAILED) {
            card.addView(TextView(context).apply {
                text = failureReason(row.reason)
                textSize = 11f
                setTextColor(ContextCompat.getColor(context, R.color.colorError))
                setPadding(0, 3.dp(), 0, 2.dp())
            })
        }

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.END or android.view.Gravity.CENTER_VERTICAL
            setPadding(0, 10.dp(), 0, 0)
        }
        if (row.stopped) {
            actions.addView(actionText("Devam Et", true, ContextCompat.getColor(context, R.color.colorSecondary)) { resumeDownload(row) })
        } else if (row.status == DownloadManager.STATUS_RUNNING || row.status == DownloadManager.STATUS_PENDING ||
            row.status == DownloadManager.STATUS_PAUSED) {
            actions.addView(actionText("Durdur", true, ContextCompat.getColor(context, R.color.colorPrimary)) { stopDownload(row) })
        }
        actions.addView(actionText("Oynat", row.status == DownloadManager.STATUS_SUCCESSFUL) {
            if (row.status == DownloadManager.STATUS_SUCCESSFUL) openDownloadedFile(row)
        })
        actions.addView(actionText("Klasörde göster", true) { showDownloadsFolder() })
        actions.addView(actionText("Sil", true, ContextCompat.getColor(context, R.color.colorError)) { confirmDelete(row) })
        card.addView(actions)
        return card
    }

    private fun actionText(label: String, enabled: Boolean, color: Int = ContextCompat.getColor(requireContext(), R.color.colorSecondary), onClick: () -> Unit): TextView {
        return TextView(requireContext()).apply {
            text = label
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (enabled) color else ContextCompat.getColor(requireContext(), R.color.textHint))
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
        DownloadManager.STATUS_SUCCESSFUL -> ContextCompat.getColor(requireContext(), R.color.colorSuccess)
        DownloadManager.STATUS_RUNNING -> ContextCompat.getColor(requireContext(), R.color.colorInfo)
        DownloadManager.STATUS_PENDING -> ContextCompat.getColor(requireContext(), R.color.colorWarning)
        DownloadManager.STATUS_PAUSED -> ContextCompat.getColor(requireContext(), R.color.colorWarning)
        DownloadManager.STATUS_FAILED -> ContextCompat.getColor(requireContext(), R.color.colorError)
        else -> ContextCompat.getColor(requireContext(), R.color.textSecondary)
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
            DiagnosticsLog.add(context, "DOWNLOAD_OPEN_REQUEST", "id=${row.id}; title=${row.title}")
            val uri = if (row.isMediaStore) row.localUri else manager.getUriForDownloadedFile(row.id) ?: row.localUri
            if (uri == null) {
                DiagnosticsLog.add(context, "DOWNLOAD_OPEN_MISSING_URI", "İndirilen dosya URI'si bulunamadı; id=${row.id}")
                Toast.makeText(context, "Dosya konumu bulunamadı.", Toast.LENGTH_SHORT).show()
                return
            }
            val mime = context.contentResolver.getType(uri) ?: "video/*"
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            DiagnosticsLog.add(context, "DOWNLOAD_OPEN_SUCCESS", "id=${row.id}; mime=$mime")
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
            DiagnosticsLog.add(context, "DOWNLOAD_FOLDER_OPEN", "Downloads klasör intenti gönderildi")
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

    private fun stoppedPrefs() = requireContext().getSharedPreferences("instaviewer_stopped_downloads", Context.MODE_PRIVATE)

    private fun readStoppedDownloads(): List<DownloadRow> {
        val array = runCatching { JSONArray(stoppedPrefs().getString("items", "[]")) }.getOrDefault(JSONArray())
        val result = mutableListOf<DownloadRow>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val url = item.optString("url").takeIf { it.isNotBlank() } ?: continue
            result.add(DownloadRow(
                id = -1L - i, title = item.optString("title", "Instagram_video.mp4"),
                description = "LinkViewer · Durduruldu", status = DownloadManager.STATUS_PAUSED,
                reason = 0, downloaded = 0L, total = -1L, localUri = null,
                modifiedAt = item.optLong("modifiedAt", System.currentTimeMillis()),
                sourceUrl = url, stopped = true
            ))
        }
        return result
    }

    private fun saveStoppedDownload(row: DownloadRow) {
        val url = row.sourceUrl ?: return
        val prefs = stoppedPrefs()
        val array = runCatching { JSONArray(prefs.getString("items", "[]")) }.getOrDefault(JSONArray())
        val item = JSONObject().put("url", url).put("title", row.title)
            .put("modifiedAt", System.currentTimeMillis())
        array.put(item)
        prefs.edit().putString("items", array.toString()).apply()
    }

    private fun removeStoppedDownload(row: DownloadRow) {
        val url = row.sourceUrl ?: return
        val old = runCatching { JSONArray(stoppedPrefs().getString("items", "[]")) }.getOrDefault(JSONArray())
        val next = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optString("url") != url) next.put(item)
        }
        stoppedPrefs().edit().putString("items", next.toString()).apply()
    }

    private fun stopDownload(row: DownloadRow) {
        val context = context ?: return
        val url = row.sourceUrl
        if (url.isNullOrBlank()) {
            DiagnosticsLog.add(context, "DOWNLOAD_STOP_REJECTED", "Kaynak bağlantısı kayıtlı olmadığı için durdur/devam kaydı oluşturulamadı; id=${row.id}")
            Toast.makeText(context, "Bu indirme için yeniden başlatma bağlantısı kayıtlı değil.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            saveStoppedDownload(row)
            val removed = manager.remove(row.id)
            DiagnosticsLog.add(context, "DOWNLOAD_STOPPED", "id=${row.id}; file=${row.title}; managerRemoved=$removed; partial file discarded")
            Toast.makeText(context, "İndirme durduruldu. Devam Et seçeneği yeniden başlatır.", Toast.LENGTH_SHORT).show()
            refreshDownloads()
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_STOP_ERROR", "İndirme durdurulamadı", e)
            Toast.makeText(context, "İndirme durdurulamadı.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resumeDownload(row: DownloadRow) {
        val context = context ?: return
        val url = row.sourceUrl ?: run {
            DiagnosticsLog.add(context, "DOWNLOAD_RESUME_REJECTED", "Kaynak bağlantısı bulunamadı; title=${row.title}")
            return
        }
        try {
            DiagnosticsLog.add(context, "DOWNLOAD_RESUME_START", "title=${row.title}; source=${DiagnosticsLog.safeUrl(url)}")
            val prefs = context.getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
            val wifiOnly = prefs.getBoolean("wifi_only", false)
            val allowRoaming = prefs.getBoolean("allow_roaming", false)
            val notifications = prefs.getBoolean("download_notifications", true)
            if (url.contains("instagram.com", true)) {
                val shortcode = Regex("/(?:reel|reels|p)/([A-Za-z0-9_-]+)")
                    .find(Uri.parse(url).path.orEmpty())?.groupValues?.getOrNull(1) ?: System.currentTimeMillis().toString()
                val quality = when (prefs.getString("download_quality", "Otomatik")) {
                    "Yüksek" -> "high"
                    "Standart" -> "standard"
                    else -> "auto"
                }
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build()
                val request = OneTimeWorkRequestBuilder<InstagramDownloadWorker>()
                    .setInputData(workDataOf(
                        InstagramDownloadWorker.KEY_URL to url,
                        InstagramDownloadWorker.KEY_QUALITY to quality,
                        InstagramDownloadWorker.KEY_FILE_NAME to row.title,
                        InstagramDownloadWorker.KEY_WIFI_ONLY to wifiOnly,
                        InstagramDownloadWorker.KEY_ALLOW_ROAMING to allowRoaming,
                        InstagramDownloadWorker.KEY_NOTIFICATIONS to notifications
                    )).setConstraints(constraints).build()
                WorkManager.getInstance(context).enqueueUniqueWork(
                    "instagram-download-resume-$shortcode-${System.currentTimeMillis()}",
                    ExistingWorkPolicy.KEEP, request
                )
            } else {
                val request = DownloadManager.Request(Uri.parse(url))
                    .setTitle(row.title)
                    .setDescription("LinkViewer|url=" + Uri.encode(url))
                    .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, row.title)
                    .setAllowedOverMetered(!wifiOnly).setAllowedOverRoaming(allowRoaming)
                    .setNotificationVisibility(if (notifications) DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED else DownloadManager.Request.VISIBILITY_HIDDEN)
                (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            }
            removeStoppedDownload(row)
            DiagnosticsLog.add(context, "DOWNLOAD_RESUMED", "file=${row.title}; url=${DiagnosticsLog.safeUrl(url)}; platform=${if (url.contains("instagram.com", true)) "Instagram" else "Direct"}; restartedFromBeginning=true; wifiOnly=$wifiOnly; roaming=$allowRoaming; notifications=$notifications")
            Toast.makeText(context, "İndirme yeniden başlatıldı.", Toast.LENGTH_SHORT).show()
            refreshDownloads()
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_RESUME_ERROR", "İndirme yeniden başlatılamadı", e)
            Toast.makeText(context, "İndirme yeniden başlatılamadı.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun confirmDelete(row: DownloadRow) {
        AlertDialog.Builder(requireContext())
            .setTitle("İndirme silinsin mi?")
            .setMessage(row.title + "\n\nBu işlem indirme kaydını ve DownloadManager tarafından tutulan dosyayı kaldırır.")
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Sil") { _, _ ->
                try {
                    if (row.stopped) {
                        removeStoppedDownload(row)
                        refreshDownloads()
                        Toast.makeText(requireContext(), "Durdurulmuş kayıt silindi.", Toast.LENGTH_SHORT).show()
                        return@setPositiveButton
                    }
                    if (row.isMediaStore) {
                        val uri = row.localUri ?: throw IllegalStateException("MediaStore URI bulunamadı")
                        val removed = requireContext().contentResolver.delete(uri, null, null)
                        DiagnosticsLog.add(requireContext(), "DOWNLOAD_REMOVED", "mediaStoreUri=$uri; title=${row.title}; removed=$removed")
                        refreshDownloads()
                        Toast.makeText(requireContext(), if (removed > 0) "İndirme silindi." else "Dosya silinemedi.", Toast.LENGTH_SHORT).show()
                    } else {
                        val manager = requireContext().getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                        val removed = manager.remove(row.id)
                        DiagnosticsLog.add(requireContext(), "DOWNLOAD_REMOVED", "id=" + row.id + "; title=" + row.title + "; removed=" + removed)
                        refreshDownloads()
                        Toast.makeText(requireContext(), if (removed > 0) "İndirme silindi." else "İndirme kaydı kaldırılamadı.", Toast.LENGTH_SHORT).show()
                    }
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