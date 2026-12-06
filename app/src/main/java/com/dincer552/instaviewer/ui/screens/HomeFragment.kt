package com.dincer552.instaviewer.ui.screens

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import androidx.cardview.widget.CardView
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.children
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.dincer552.instaviewer.R
import com.dincer552.instaviewer.platform.adapter.PlatformDetector
import com.dincer552.instaviewer.platform.adapter.PlatformRegistry
import com.dincer552.instaviewer.platform.adapter.VideoSourceResolver
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.dincer552.instaviewer.util.LinkValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class HomeFragment : Fragment() {
    private var rootView: View? = null
    private var linkInput: EditText? = null
    private var analyzeButton: Button? = null
    private var pasteButton: Button? = null
    private var downloadButton: Button? = null
    private var statusText: TextView? = null
    private var previewContainer: CardView? = null
    private var thumbnailView: ImageView? = null
    private var titleText: TextView? = null
    private var platformText: TextView? = null
    private var durationText: TextView? = null
    private var qualityContainer: LinearLayout? = null
    private var progressBar: ProgressBar? = null
    private var selectedDurationSeconds: Long = 0L

    private val detector = PlatformDetector(PlatformRegistry.getAllAdapters())
    private val resolver = VideoSourceResolver(detector)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = inflater.inflate(R.layout.fragment_home, container, false)
        rootView = view
        DiagnosticsLog.add(requireContext(), "HOME_SCREEN_READY", "Ana ekran oluşturuldu; platform adaptörleri yüklendi")

        linkInput = view.findViewById(R.id.link_input)
        analyzeButton = view.findViewById(R.id.analyze_button)
        pasteButton = view.findViewById(R.id.paste_button)
        downloadButton = view.findViewById(R.id.download_button)
        statusText = view.findViewById(R.id.status_text)
        previewContainer = view.findViewById(R.id.preview_container)
        thumbnailView = view.findViewById(R.id.thumbnail_image)
        titleText = view.findViewById(R.id.title_text)
        platformText = view.findViewById(R.id.platform_text)
        durationText = view.findViewById(R.id.duration_text)
        qualityContainer = view.findViewById(R.id.quality_container)
        progressBar = view.findViewById(R.id.analysis_progress)

        analyzeButton?.setOnClickListener {
            DiagnosticsLog.add(requireContext(), "HOME_ANALYZE_BUTTON", "Kullanıcı analiz et butonuna bastı")
            analyzeUrl()
        }
        pasteButton?.setOnClickListener {
            DiagnosticsLog.add(requireContext(), "HOME_PASTE_BUTTON", "Kullanıcı panodan yapıştır butonuna bastı")
            pasteFromClipboard()
        }
        downloadButton?.setOnClickListener {
            DiagnosticsLog.add(requireContext(), "HOME_DOWNLOAD_BUTTON", "Kullanıcı indirme butonuna bastı")
            startDownload()
        }

        return view
    }

    private fun analyzeUrl() {
        val input = linkInput?.text?.toString().orEmpty()
        if (input.isBlank()) {
            showStatus("Bağlantı girin veya yapıştırın")
            return
        }

        val url = LinkValidator.extractUrl(input)
        DiagnosticsLog.logUrlReceived(requireContext(), url ?: input)
        
        if (url == null) {
            showStatus("Geçersiz bağlantı: ${LinkValidator.explainRejection(input)}")
            return
        }

        DiagnosticsLog.logPlatformDetected(requireContext(), url, LinkValidator.detectPlatform(url))
        showProgress(true)
        hidePreview()
        hideQualityOptions()

        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val result = withContext(Dispatchers.IO) { resolver.resolve(url) }
            
            if (!isAdded) return@launch
            
            withContext(Dispatchers.Main) {
                showProgress(false)
                when (result) {
                    is com.dincer552.instaviewer.platform.adapter.ResolveResult.Success -> {
                        showPreview(result.metadata, result.qualities)
                    }
                    is com.dincer552.instaviewer.platform.adapter.ResolveResult.Error -> {
                        showStatus("Analiz başarısız: ${result.message}")
                        DiagnosticsLog.logDownloadFailed(requireContext(), "analysis", url, result.message, result.httpStatus)
                    }
                }
            }
        }
    }

    private fun showPreview(metadata: com.dincer552.instaviewer.platform.adapter.VideoMetadata, qualities: List<com.dincer552.instaviewer.platform.adapter.QualityOption>) {
        previewContainer?.visibility = View.VISIBLE
        
        titleText?.text = metadata.title.ifBlank { "Video" }
        selectedDurationSeconds = metadata.durationSeconds.coerceAtLeast(0L)
        platformText?.text = "Platform: ${metadata.platform.name.replace("_", " ")}"
        durationText?.text = if (metadata.durationSeconds > 0) {
            val min = metadata.durationSeconds / 60
            val sec = metadata.durationSeconds % 60
            "Süre: ${min}:${String.format("%02d", sec)}"
        } else "Süre: Bilinmiyor"

        DiagnosticsLog.logMetadataExtracted(requireContext(), metadata.title, metadata.durationSeconds, metadata.thumbnailUrl)
        
        // Load thumbnail
        metadata.thumbnailUrl?.let { thumbUrl ->
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val bitmap = java.net.URL(thumbUrl).openStream().buffered().use { it.readAllBytes() }
                    if (isAdded) {
                        requireActivity().runOnUiThread {
                            thumbnailView?.setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(bitmap, 0, bitmap.size))
                        }
                    }
                } catch (_: Exception) {
                    // Ignore thumbnail load errors
                }
            }
        }

        showQualityOptions(qualities)
    }

    private fun showQualityOptions(qualities: List<com.dincer552.instaviewer.platform.adapter.QualityOption>) {
        qualityContainer?.removeAllViews()
        qualityContainer?.visibility = View.VISIBLE
        
        DiagnosticsLog.logQualityOptionsLoaded(requireContext(), qualities.map { "${it.label} (${it.mimeType})" })

        qualities.forEach { quality ->
            val context = requireContext()
            val optionView = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                tag = quality.id
                setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp())
                setBackgroundResource(R.drawable.quality_option_background)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 8.dp() }
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectQuality(quality)
                }
            }

            optionView.addView(TextView(context).apply {
                text = quality.label
                textSize = 15f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(android.graphics.Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })

            val infoText = if (quality.isExternalAction) {
                "Resmî YouTube bağlantısı · bu uygulamada indirme yapılmaz"
            } else buildString {
                append("${quality.mimeType}")
                quality.width?.let { append(" • ${it}x${quality.height}") }
                quality.bitrate?.let { append(" • ${it/1000} kbps") }
                quality.fileSize?.let { append(" • ${formatBytes(it)}") }
            }
            optionView.addView(TextView(context).apply {
                text = infoText
                textSize = 12f
                setTextColor(android.graphics.Color.LTGRAY)
            })

            qualityContainer?.addView(optionView)
        }

        // Select first quality by default
        qualities.firstOrNull()?.let { selectQuality(it) }
    }

    private var selectedQuality: com.dincer552.instaviewer.platform.adapter.QualityOption? = null
    private fun selectQuality(quality: com.dincer552.instaviewer.platform.adapter.QualityOption) {
        selectedQuality = quality
        // Update UI to show selection (could add a checkmark or change background)
        qualityContainer?.children?.forEach { child ->
            (child as? LinearLayout)?.setBackgroundResource(
                if (child.tag == quality.id) R.drawable.quality_option_selected
                else R.drawable.quality_option_background
            )
        }
        downloadButton?.isEnabled = true
        downloadButton?.text = if (quality.isExternalAction) "Aç: ${quality.label}" else "İndir: ${quality.label}"
    }

    private fun startDownload() {
        val input = linkInput?.text?.toString().orEmpty()
        val url = LinkValidator.extractUrl(input) ?: input
        
        selectedQuality?.let { quality ->
            if (quality.id == "youtube_ytdlp") {
                try {
                    val bundle = android.os.Bundle().apply {
                        putString("url", url)
                        putBoolean("start_youtube_download", true)
                    }
                    DiagnosticsLog.add(requireContext(), "HOME_YOUTUBE_DOWNLOAD_ROUTE",
                        "YouTube request delegated to yt-dlp quality picker; ${DiagnosticsLog.safeUrl(url)}")
                    findNavController().navigate(R.id.action_navigation_home_to_player, bundle)
                } catch (error: Exception) {
                    DiagnosticsLog.add(requireContext(), "HOME_YOUTUBE_DOWNLOAD_ROUTE_ERROR",
                        "yt-dlp ekranına geçilemedi", error)
                    showStatus("YouTube indirme ekranı açılamadı.")
                }
                return@let
            }

            if (quality.isExternalAction) {
                val target = android.net.Uri.parse(quality.url)
                if (target.scheme != "https" || target.host.isNullOrBlank()) {
                    showStatus("Geçersiz resmî bağlantı")
                    return@let
                }
                try {
                    DiagnosticsLog.add(requireContext(), "HOME_EXTERNAL_ACTION_OPEN",
                        "Resmî bağlantı açılıyor: ${DiagnosticsLog.safeUrl(quality.url)}")
                    startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, target))
                } catch (e: Exception) {
                    DiagnosticsLog.add(requireContext(), "HOME_EXTERNAL_ACTION_ERROR",
                        "Resmî bağlantı açılamadı", e)
                    showStatus("Bağlantı açılamadı. YouTube uygulamasını veya tarayıcıyı kontrol edin.")
                    Toast.makeText(requireContext(), "Bağlantı açılamadı", Toast.LENGTH_SHORT).show()
                }
                return@let
            }

            DiagnosticsLog.logDownloadQueued(requireContext(), "download_${System.currentTimeMillis()}", url)
            
            // Navigate to player fragment with download parameters
            val bundle = android.os.Bundle().apply {
                putString("url", url)
                putString("download_quality_url", quality.url)
                putString("download_file_name", quality.id)
                putString("download_title", titleText?.text.toString() ?: "Video")
                putString("download_platform", platformText?.text.toString() ?: "Unknown")
                // Use the numeric metadata value; UI text may be "Bilinmiyor" or mm:ss.
                putLong("download_duration", selectedDurationSeconds)
            }
            
            try {
                DiagnosticsLog.add(requireContext(), "HOME_DOWNLOAD_START", "İndirme başlatılıyor: ${DiagnosticsLog.safeUrl(quality.url)}")
                findNavController().navigate(R.id.action_navigation_home_to_player, bundle)
            } catch (e: Exception) {
                DiagnosticsLog.add(requireContext(), "HOME_DOWNLOAD_NAV_ERROR", "Navigasyon hatası", e)
                Toast.makeText(requireContext(), "İndirme sayfası açılamadı", Toast.LENGTH_SHORT).show()
            }
        } ?: run {
            showStatus("Lütfen önce bir kalite seçin")
        }
    }

    private fun pasteFromClipboard() {
        val clipboard = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = clipboard.primaryClip
        DiagnosticsLog.add(requireContext(), "CLIPBOARD_READ", "hasClip=${clip != null}; itemCount=${clip?.itemCount ?: 0}")
        if (clip != null && clip.itemCount > 0) {
            val text = clip.getItemAt(0).coerceToText(requireContext()).toString()
            val url = LinkValidator.extractUrl(text)
            DiagnosticsLog.add(requireContext(), "CLIPBOARD_VALIDATE",
                "accepted=${url != null}; ${url?.let(DiagnosticsLog::safeUrl) ?: LinkValidator.explainRejection(text)}")
            if (url != null) {
                linkInput?.setText(url)
                analyzeUrl()
            } else {
                Toast.makeText(requireContext(), "Panoda geçerli bağlantı yok: ${LinkValidator.explainRejection(text)}", Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(requireContext(), "Pano boş.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showProgress(show: Boolean) {
        progressBar?.visibility = if (show) View.VISIBLE else View.GONE
        analyzeButton?.isEnabled = !show
    }

    private fun showPreview(show: Boolean = true) {
        previewContainer?.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun hidePreview() {
        previewContainer?.visibility = View.GONE
    }

    private fun showQualityOptions(show: Boolean = true) {
        qualityContainer?.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun hideQualityOptions() {
        qualityContainer?.visibility = View.GONE
    }

    private fun showStatus(message: String) {
        statusText?.text = message
        statusText?.visibility = View.VISIBLE
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> "${bytes / 1024} KB"
            else -> String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0))
        }
    }

    private fun Int.dp(): Int = (this * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        rootView = null
        linkInput = null
        analyzeButton = null
        pasteButton = null
        downloadButton = null
        statusText = null
        previewContainer = null
        thumbnailView = null
        titleText = null
        platformText = null
        durationText = null
        qualityContainer = null
        progressBar = null
        super.onDestroyView()
    }
}