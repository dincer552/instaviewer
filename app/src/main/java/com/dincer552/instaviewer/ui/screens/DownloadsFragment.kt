package com.dincer552.instaviewer.ui.screens

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.dincer552.instaviewer.R
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DownloadsFragment : Fragment() {
    private var list: LinearLayout? = null
    private var empty: TextView? = null
    private var summary: TextView? = null
    private var sortSpinner: Spinner? = null
    private var cachedRows: List<DownloadRow> = emptyList()
    private var ignoreFirstSortCallback = true

    private val density get() = resources.displayMetrics.density
    private fun Int.dp(): Int = (this * density).toInt()

    private enum class SortMode(val label: String) {
        NEWEST("En yeni tarih"),
        OLDEST("En eski tarih"),
        NAME_ASC("İsim: A → Z"),
        NAME_DESC("İsim: Z → A"),
        SIZE_DESC("Boyut: Büyük → küçük"),
        SIZE_ASC("Boyut: Küçük → büyük")
    }

    private data class DownloadRow(
        val id: Long,
        val title: String,
        val description: String,
        val status: Int,
        val reason: Int,
        val downloaded: Long,
        val total: Long,
        val modifiedAt: Long,
        val uri: Uri?
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.fragment_downloads, container, false)
        list = root.findViewById(R.id.downloads_list)
        empty = root.findViewById(R.id.downloads_empty)
        summary = root.findViewById(R.id.downloads_summary)
        sortSpinner = root.findViewById(R.id.downloads_sort)
        setupSort()
        root.findViewById<TextView>(R.id.downloads_refresh).setOnClickListener { refreshDownloads() }
        return root
    }

    override fun onResume() {
        super.onResume()
        refreshDownloads()
    }

    private fun setupSort() {
        val spinner = sortSpinner ?: return
        val adapter = ArrayAdapter(
            requireContext(),
            android.R.layout.simple_spinner_item,
            SortMode.values().map { it.label }
        ).apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spinner.adapter = adapter
        val saved = requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(KEY_SORT_MODE, 0).coerceIn(0, SortMode.values().lastIndex)
        spinner.setSelection(saved, false)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (ignoreFirstSortCallback) {
                    ignoreFirstSortCallback = false
                    return
                }
                requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_SORT_MODE, position).apply()
                renderRows()
            }
        }
        ignoreFirstSortCallback = true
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
                val doneCol = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalCol = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val dateCol = cursor.getColumnIndex(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
                val uriCol = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)

                while (cursor.moveToNext()) {
                    val title = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else "Video"
                    val description = if (descCol >= 0) cursor.getString(descCol).orEmpty() else ""
                    if (!description.contains("LinkViewer", ignoreCase = true) &&
                        !title.startsWith("Instagram_", ignoreCase = true)) continue

                    rows += DownloadRow(
                        id = if (idCol >= 0) cursor.getLong(idCol) else -1L,
                        title = title,
                        description = description,
                        status = if (statusCol >= 0) cursor.getInt(statusCol) else DownloadManager.STATUS_FAILED,
                        reason = if (reasonCol >= 0) cursor.getInt(reasonCol) else 0,
                        downloaded = if (doneCol >= 0) cursor.getLong(doneCol) else 0L,
                        total = if (totalCol >= 0) cursor.getLong(totalCol) else -1L,
                        modifiedAt = if (dateCol >= 0) cursor.getLong(dateCol) else 0L,
                        uri = if (uriCol >= 0) cursor.getString(uriCol)?.let(Uri::parse) else null
                    )
                }
            }
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOADS_QUERY_ERROR", "DownloadManager kayıtları okunamadı", e)
            Toast.makeText(context, "İndirme listesi okunamadı.", Toast.LENGTH_SHORT).show()
        }
        cachedRows = rows
        DiagnosticsLog.add(context, "DOWNLOADS_REFRESH", "LinkViewer indirme kaydı: " + rows.size)
        renderRows()
    }

    private fun renderRows() {
        val rows = cachedRows.toMutableList()
        val index = sortSpinner?.selectedItemPosition?.coerceIn(0, SortMode.values().lastIndex) ?: 0
        when (SortMode.values()[index]) {
            SortMode.NEWEST -> rows.sortByDescending { it.modifiedAt }
            SortMode.OLDEST -> rows.sortBy { it.modifiedAt }
            SortMode.NAME_ASC -> rows.sortBy { it.title.lowercase(Locale.getDefault()) }
            SortMode.NAME_DESC -> rows.sortByDescending { it.title.lowercase(Locale.getDefault()) }
            SortMode.SIZE_DESC -> rows.sortByDescending { effectiveSize(it) }
            SortMode.SIZE_ASC -> rows.sortBy { effectiveSize(it) }
        }

        list?.removeAllViews()
        empty?.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        val completed = rows.count { it.status == DownloadManager.STATUS_SUCCESSFUL }
        val running = rows.count {
            it.status == DownloadManager.STATUS_RUNNING || it.status == DownloadManager.STATUS_PENDING
        }
        summary?.text = rows.size.toString() + " dosya · " + completed + " tamamlandı · " + running + " devam ediyor"
        rows.forEach { row -> list?.addView(createDownloadRow(row)) }
    }

    private fun effectiveSize(row: DownloadRow): Long =
        if (row.total > 0L) row.total else row.downloaded

    private fun createDownloadRow(row: DownloadRow): View {
        val context = requireContext()
        val card = MaterialCardView(context).apply {
            radius = 14.dp().toFloat()
            cardElevation = 0f
            strokeWidth = 1.dp()
            strokeColor = Color.rgb(56, 59, 68)
            setCardBackgroundColor(Color.rgb(31, 34, 42))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 10.dp() }
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(), 13.dp(), 14.dp(), 12.dp())
        }
        content.addView(TextView(context).apply {
            text = row.title
            textSize = 15f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.WHITE)
            maxLines = 2
        })
        content.addView(TextView(context).apply {
            text = metadataText(row)
            textSize = 11.5f
            setTextColor(Color.rgb(173, 177, 188))
            setPadding(0, 5.dp(), 0, 3.dp())
        })
        content.addView(TextView(context).apply {
            text = statusText(row)
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(statusColor(row.status))
            setPadding(0, 3.dp(), 0, 7.dp())
        })

        if (row.status == DownloadManager.STATUS_RUNNING ||
            row.status == DownloadManager.STATUS_PENDING ||
            row.status == DownloadManager.STATUS_PAUSED
        ) {
            val progress = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = if (row.total > 0L) {
                    ((row.downloaded * 100L) / row.total).toInt().coerceIn(0, 100)
                } else 0
                isIndeterminate = row.total <= 0L && row.status != DownloadManager.STATUS_PAUSED
            }
            content.addView(progress, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 5.dp()
            ))
            if (row.total > 0L || row.downloaded > 0L) {
                content.addView(TextView(context).apply {
                    text = formatBytes(row.downloaded) + " / " + formatBytes(row.total)
                    textSize = 11f
                    setTextColor(Color.LTGRAY)
                    setPadding(0, 5.dp(), 0, 0)
                })
            }
        }

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 10.dp(), 0, 0)
        }
        actions.addView(actionButton("Oynat", row.status == DownloadManager.STATUS_SUCCESSFUL) {
            if (row.status == DownloadManager.STATUS_SUCCESSFUL) openDownloadedFile(row)
            else Toast.makeText(context, "Oynatmak için indirmenin tamamlanması gerekiyor.", Toast.LENGTH_SHORT).show()
        }, actionParams())
        actions.addView(actionButton("Klasörde göster", false) {
            showDownloadsFolder(row)
        }, actionParams())
        actions.addView(actionButton("Sil", false, true) {
            confirmDelete(row)
        }, actionParams())

        content.addView(actions)
        card.addView(content)
        return card
    }

    private fun actionParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, 42.dp(), 1f).apply { marginEnd = 4.dp() }

    private fun actionButton(label: String, primary: Boolean, destructive: Boolean = false, onClick: () -> Unit): View {
        return MaterialButton(
            requireContext(),
            null,
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = label
            textSize = 10.5f
            isAllCaps = false
            insetTop = 0
            insetBottom = 0
            cornerRadius = 10.dp()
            minHeight = 40.dp()
            minimumHeight = 40.dp()
            setPadding(3.dp(), 0, 3.dp(), 0)
            if (primary) {
                backgroundTintList = android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(requireContext(), R.color.colorPrimary)
                )
                setTextColor(Color.WHITE)
            } else {
                strokeColor = android.content.res.ColorStateList.valueOf(
                    if (destructive) Color.rgb(190, 75, 75) else Color.rgb(100, 105, 118)
                )
                setTextColor(if (destructive) Color.rgb(255, 145, 145) else Color.WHITE)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun metadataText(row: DownloadRow): String {
        val date = if (row.modifiedAt > 0L) {
            SimpleDateFormat("dd.MM.yyyy · HH:mm", Locale.getDefault()).format(Date(row.modifiedAt))
        } else "Tarih yok"
        val size = when {
            row.status == DownloadManager.STATUS_SUCCESSFUL && row.total > 0L -> formatBytes(row.total)
            row.downloaded > 0L -> formatBytes(row.downloaded) + " indirildi"
            row.total > 0L -> formatBytes(row.total)
            else -> "Boyut bekleniyor"
        }
        return date + "  ·  " + size
    }

    private fun statusText(row: DownloadRow): String = when (row.status) {
        DownloadManager.STATUS_PENDING -> "Sırada bekliyor"
        DownloadManager.STATUS_RUNNING -> "İndiriliyor"
        DownloadManager.STATUS_PAUSED -> when (row.reason) {
            DownloadManager.PAUSED_WAITING_TO_RETRY -> "Duraklatıldı · Yeniden denenecek"
            DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Duraklatıldı · Ağ bekleniyor"
            DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Duraklatıldı · Wi-Fi bekleniyor"
            else -> "Duraklatıldı"
        }
        DownloadManager.STATUS_SUCCESSFUL -> "İndirme tamamlandı"
        DownloadManager.STATUS_FAILED -> "İndirme başarısız · " + failureReason(row.reason)
        else -> "Durum bilinmiyor"
    }

    private fun failureReason(reason: Int): String = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "Depolama alanı yetersiz"
        DownloadManager.ERROR_DEVICE_NOT_FOUND -> "Depolama alanı bulunamadı"
        DownloadManager.ERROR_CANNOT_RESUME -> "Devam ettirilemiyor"
        DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "Dosya zaten var"
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "Sunucu HTTP hatası"
        DownloadManager.ERROR_HTTP_DATA_ERROR -> "Ağ aktarım hatası"
        DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "Çok fazla yönlendirme"
        DownloadManager.ERROR_BLOCKED -> "İndirme engellendi"
        else -> "Kod " + reason
    }

    private fun statusColor(status: Int): Int = when (status) {
        DownloadManager.STATUS_SUCCESSFUL -> Color.rgb(112, 211, 148)
        DownloadManager.STATUS_RUNNING -> Color.rgb(107, 181, 245)
        DownloadManager.STATUS_FAILED -> Color.rgb(255, 133, 133)
        else -> Color.rgb(224, 190, 105)
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "—"
        if (bytes < 1024L) return bytes.toString() + " B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.getDefault(), "%.2f MB", mb)
        return String.format(Locale.getDefault(), "%.2f GB", mb / 1024.0)
    }

    private fun openDownloadedFile(row: DownloadRow) {
        val context = context ?: return
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        try {
            val uri = manager.getUriForDownloadedFile(row.id) ?: row.uri
            if (uri == null) {
                Toast.makeText(context, "Dosya konumu bulunamadı.", Toast.LENGTH_SHORT).show()
                return
            }
            val mime = manager.getMimeTypeForDownloadedFile(row.id)
                ?: context.contentResolver.getType(uri)
                ?: "video/*"
            startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_OPEN_ERROR", "İndirilen dosya açılamadı", e)
            Toast.makeText(context, "Dosyayı açacak uygulama bulunamadı.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showDownloadsFolder(row: DownloadRow) {
        val context = context ?: return
        val folderUri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Download"
        )
        val folderIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(folderUri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(folderIntent)
            DiagnosticsLog.add(context, "DOWNLOAD_FOLDER_OPEN", "Download klasörü açıldı: " + row.title)
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_FOLDER_INTENT_UNAVAILABLE", "Dosya yöneticisi klasör URI'sini açamadı", e)
            try {
                startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
            } catch (fallback: Exception) {
                DiagnosticsLog.add(context, "DOWNLOAD_FOLDER_FALLBACK_ERROR", "Sistem indirme listesi açılamadı", fallback)
                Toast.makeText(context, "İndirme klasörü: Dahili depolama / Download", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmDelete(row: DownloadRow) {
        AlertDialog.Builder(requireContext())
            .setTitle("İndirme silinsin mi?")
            .setMessage(row.title + "\n\nBu işlem indirilen dosyayı ve indirme kaydını telefondan kaldırır.")
            .setPositiveButton("Sil") { _, _ -> deleteDownload(row) }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    private fun deleteDownload(row: DownloadRow) {
        val context = context ?: return
        try {
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val removed = manager.remove(row.id)
            DiagnosticsLog.add(context, "DOWNLOAD_REMOVED", "id=" + row.id + "; removed=" + removed + "; " + row.title)
            refreshDownloads()
            Toast.makeText(
                context,
                if (removed > 0) "İndirme silindi." else "İndirme kaydı bulunamadı.",
                Toast.LENGTH_SHORT
            ).show()
        } catch (e: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_REMOVE_ERROR", "İndirme silinemedi", e)
            Toast.makeText(context, "Dosya silinemedi. Logları kontrol et.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroyView() {
        list = null
        empty = null
        summary = null
        sortSpinner = null
        super.onDestroyView()
    }

    companion object {
        private const val PREFS = "linkviewer_downloads"
        private const val KEY_SORT_MODE = "sort_mode"
    }
}