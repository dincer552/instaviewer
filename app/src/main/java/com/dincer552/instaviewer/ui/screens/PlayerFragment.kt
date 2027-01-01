package com.dincer552.instaviewer.ui.screens

import android.app.DownloadManager
import android.app.PictureInPictureParams
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkInfo
import androidx.work.workDataOf
import com.dincer552.instaviewer.downloader.InstagramDownloadWorker
import com.dincer552.instaviewer.downloader.YtDlnisDownloadWorker
import com.dincer552.instaviewer.downloader.YtDlnisEngine
import com.dincer552.instaviewer.R
import com.dincer552.instaviewer.BuildConfig
import com.dincer552.instaviewer.util.LinkValidator
import com.dincer552.instaviewer.data.DatabaseProvider
import com.dincer552.instaviewer.downloader.DownloadErrors
import com.dincer552.instaviewer.downloader.FormatRepository
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class PlayerFragment : Fragment() {
    private data class InstagramPlayback(val streamUrl: String, val durationSeconds: Double)
    private var exoPlayer: ExoPlayer? = null
    private var mediaWebView: WebView? = null
    private var youtubePlayerView: YouTubePlayerView? = null
    private var currentUrl: String? = null
    private var currentPlatform: String = "Unknown"
    private var playerView: PlayerView? = null
    private var pipButton: ImageButton? = null
    private var statusText: TextView? = null
    private var optionsButton: Button? = null
    private var rootContainer: ViewGroup? = null
    private var favoriteButton: Button? = null
    private var isFavorite = false
    private var youtubeFallbackButton: Button? = null
    private var metadataText: TextView? = null
    private var statusDetailText: TextView? = null
    private var statusProgress: ProgressBar? = null
    private var downloadOptionsSection: View? = null
    private var downloadChoicesContainer: LinearLayout? = null
    private var videoTabButton: Button? = null
    private var audioTabButton: Button? = null
    private var folderButton: Button? = null
    private var retryOptionsButton: Button? = null
    private var youtubeOptions: YtDlnisEngine.VideoOptions? = null
    private var showingAudioChoices = false
    private var activeYouTubeWorkId: java.util.UUID? = null
    private var pendingYouTubeChoiceLabel: String? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val root = inflater.inflate(R.layout.fragment_player, container, false)
        rootContainer = root.findViewById(R.id.media_player_container)
        playerView = root.findViewById(R.id.player_view)
        pipButton = root.findViewById(R.id.pip_button)
        statusText = root.findViewById(R.id.player_status)
        metadataText = root.findViewById(R.id.media_metadata)
        statusDetailText = root.findViewById(R.id.player_status_detail)
        statusProgress = root.findViewById(R.id.download_progress)
        downloadOptionsSection = root.findViewById(R.id.download_options_section)
        downloadChoicesContainer = root.findViewById(R.id.download_choices_container)
        videoTabButton = root.findViewById(R.id.download_video_tab)
        audioTabButton = root.findViewById(R.id.download_audio_tab)
        folderButton = root.findViewById(R.id.download_folder_button)
        retryOptionsButton = root.findViewById(R.id.download_retry_button)
        optionsButton = root.findViewById(R.id.options_button)
        currentUrl = LinkValidator.normalizeUrl(arguments?.getString("url").orEmpty())
        val url = currentUrl
        if (url == null) {
            DiagnosticsLog.add(requireContext(), "PLAYER_URL_REJECTED",
                "Gelen URL geçersiz. ${LinkValidator.explainRejection(arguments?.getString("url").orEmpty())}")
            showStatus("Geçerli bir bağlantı bulunamadı.")
            return root
        }
        currentPlatform = LinkValidator.detectPlatform(url)
        recordMediaHistory(url, currentPlatform)
        val settings = requireContext().getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        DiagnosticsLog.add(requireContext(), "PLAYER_START",
            "Platform=$currentPlatform; ${DiagnosticsLog.safeUrl(url)}; autoPlay=${settings.getBoolean("auto_play", true)}; controls=${settings.getBoolean("show_controls", true)}; quality=${settings.getString("download_quality", "Otomatik")}; wifiOnly=${settings.getBoolean("wifi_only", false)}; roaming=${settings.getBoolean("allow_roaming", false)}; notifications=${settings.getBoolean("download_notifications", true)}")
        optionsButton?.setOnClickListener { showDownloadOptions() }
        videoTabButton?.setOnClickListener { showingAudioChoices = false; renderYouTubeChoices() }
        audioTabButton?.setOnClickListener { showingAudioChoices = true; renderYouTubeChoices() }
        folderButton?.setOnClickListener { openDownloadFolder() }
        retryOptionsButton?.setOnClickListener { currentUrl?.let { showYouTubeDownloadOptions(it) } }
        favoriteButton = Button(requireContext()).apply {
            text = "♡"
            textSize = 18f
            contentDescription = "Favorilere ekle"
            setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.colorSecondary))
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.amoledPanel))
                setStroke((1.5f * resources.displayMetrics.density).toInt(), androidx.core.content.ContextCompat.getColor(requireContext(), R.color.colorSecondary))
                cornerRadius = 24f
            }
            setOnClickListener { toggleFavorite() }
        }
        rootContainer?.addView(favoriteButton, android.widget.FrameLayout.LayoutParams(
            (44 * resources.displayMetrics.density).toInt(),
            (44 * resources.displayMetrics.density).toInt(),
            android.view.Gravity.TOP or android.view.Gravity.END
        ).apply {
            topMargin = (10 * resources.displayMetrics.density).toInt()
            marginEnd = (10 * resources.displayMetrics.density).toInt()
        })
        loadFavoriteState()
        when (currentPlatform) {
            "Direct Media" -> startDirectMedia(url)
            "Instagram" -> showInstagram(url)
            "YouTube" -> showYouTube(url)
            "Twitch" -> showTwitch(url)
            "X / Twitter" -> showX(url)
            else -> showPlatformPage(url)
        }
        root.post {
            loadPlatformMetadata(url)
            if (currentPlatform == "YouTube") {
                // Build the inline choices automatically; no download button overlays the video.
                showYouTubeDownloadOptions(url)
                observeYouTubeDownloads(url)
            } else {
                optionsButton?.visibility = View.VISIBLE
            }
        }
        return root
    }


    private fun loadPlatformMetadata(url: String) {
        val requestUrl = com.dincer552.instaviewer.media.PlatformMetadataResolver.buildRequestUrl(url)
        if (requestUrl == null) {
            DiagnosticsLog.add(requireContext(), "METADATA_RESOLVER_UNAVAILABLE",
                "platform=$currentPlatform; no configured public oEmbed endpoint")
            return
        }
        DiagnosticsLog.add(requireContext(), "METADATA_REQUEST_START",
            "platform=$currentPlatform; endpoint=${DiagnosticsLog.safeUrl(requestUrl)}; source=${DiagnosticsLog.safeUrl(url)}")
        viewLifecycleOwner.lifecycleScope.launch {
            val metadata = withContext(Dispatchers.IO) {
                com.dincer552.instaviewer.media.PlatformMetadataResolver.resolve(url)
            }
            if (!isAdded) return@launch
            if (metadata == null) {
                DiagnosticsLog.add(requireContext(), "METADATA_REQUEST_EMPTY",
                    "platform=$currentPlatform; public metadata endpoint returned no usable response")
                return@launch
            }
            val title = metadata.title?.take(140)
            val credit = listOfNotNull(metadata.author, metadata.provider).distinct().joinToString(" · ").take(100)
            if (!title.isNullOrBlank() || credit.isNotBlank()) {
                metadataText?.text = listOfNotNull(title, credit.takeIf { it.isNotBlank() }).joinToString("\n")
                metadataText?.visibility = View.VISIBLE
            }
            DiagnosticsLog.add(requireContext(), "METADATA_EXTRACTED",
                "platform=$currentPlatform; titleFound=${!title.isNullOrBlank()}; authorFound=${!metadata.author.isNullOrBlank()}; thumbnailFound=${!metadata.thumbnailUrl.isNullOrBlank()}; width=${metadata.width}; height=${metadata.height}")
        }
    }
    private fun loadFavoriteState() {
        val url = currentUrl ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val item = com.dincer552.instaviewer.data.DatabaseProvider.getDatabase(requireContext())
                .mediaContentDao().findByUrl(url)
            isFavorite = item?.isFavorite == true
            withContext(Dispatchers.Main) { updateFavoriteButton() }
        }
    }

    private fun toggleFavorite() {
        val context = context ?: return
        val url = currentUrl ?: return
        val database = com.dincer552.instaviewer.data.DatabaseProvider.getDatabase(context)
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            val dao = database.mediaContentDao()
            val existing = dao.findByUrl(url)
            val next = !(existing?.isFavorite ?: false)
            if (existing == null) {
                dao.insert(com.dincer552.instaviewer.data.MediaContent(
                    url = url,
                    platform = currentPlatform,
                    title = currentPlatform + " içeriği",
                    mediaType = if (LinkValidator.isDirectMediaUrl(url)) "video" else "link",
                    isFavorite = true
                ))
            } else {
                dao.setFavorite(existing.id, next)
            }
            isFavorite = next
            withContext(Dispatchers.Main) {
                updateFavoriteButton()
                Toast.makeText(context, if (next) "Favorilere eklendi." else "Favorilerden çıkarıldı.", Toast.LENGTH_SHORT).show()
            }
            DiagnosticsLog.add(context, "FAVORITE_TOGGLED", "platform=$currentPlatform; favorite=$next")
        }
    }

    private fun updateFavoriteButton() {
        favoriteButton?.text = if (isFavorite) "♥" else "♡"
        favoriteButton?.contentDescription = if (isFavorite) "Favorilerden çıkar" else "Favorilere ekle"
        favoriteButton?.setTextColor(if (isFavorite) androidx.core.content.ContextCompat.getColor(requireContext(), R.color.colorError) else androidx.core.content.ContextCompat.getColor(requireContext(), R.color.textPrimary))
    }

    private fun startDirectMedia(url: String) {
        optionsButton?.text = "Videoyu indir"
        startNativeVideo(url, "DIRECT_MEDIA")
    }

    private fun startNativeVideo(mediaUrl: String, source: String) {
        mediaWebView?.apply {
            stopLoading()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        mediaWebView = null

        val appContext = requireContext().applicationContext
        playerView?.visibility = View.VISIBLE
        val playbackPrefs = requireContext().getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        playerView?.useController = playbackPrefs.getBoolean("show_controls", true)
        DiagnosticsLog.add(appContext, "PLAYER_SETTINGS_APPLIED",
            "source=$source; showControls=${playbackPrefs.getBoolean("show_controls", true)}; autoPlay=${playbackPrefs.getBoolean("auto_play", true)}")
        playerView?.controllerAutoShow = true
        playerView?.controllerShowTimeoutMs = 5000
        pipButton?.visibility = View.VISIBLE

        try {
            val exo = ExoPlayer.Builder(requireContext()).build()
            exoPlayer = exo
            playerView?.player = exo
            exo.addListener(object : androidx.media3.common.Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    DiagnosticsLog.add(appContext, "NATIVE_PLAYER_STATE",
                        "$source state=$playbackState; positionMs=${exo.currentPosition}; durationMs=${exo.duration}; seekable=${exo.isCurrentMediaItemSeekable}")
                    if (playbackState == androidx.media3.common.Player.STATE_READY) {
                        if (exo.isCurrentMediaItemSeekable && exo.duration > 0) {
                            statusText?.visibility = View.GONE
                            playerView?.showController()
                            DiagnosticsLog.add(appContext, "NATIVE_PLAYER_SEEK_READY",
                                "$source timeline enabled; durationMs=${exo.duration}")
                        } else {
                            showStatus("Video oynatılıyor ancak kaynak zaman atlatmayı desteklemiyor.")
                            DiagnosticsLog.add(appContext, "NATIVE_PLAYER_NOT_SEEKABLE",
                                "$source seekable=${exo.isCurrentMediaItemSeekable}; durationMs=${exo.duration}")
                        }
                    }
                }

                override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                    DiagnosticsLog.add(appContext, "NATIVE_PLAYER_ERROR", "$source code=${error.errorCodeName}", error)
                    showStatus("Video oynatılamadı: ${error.errorCodeName}. Logları kontrol et.")
                }

                override fun onPositionDiscontinuity(
                    oldPosition: androidx.media3.common.Player.PositionInfo,
                    newPosition: androidx.media3.common.Player.PositionInfo,
                    reason: Int
                ) {
                    if (reason == androidx.media3.common.Player.DISCONTINUITY_REASON_SEEK) {
                        DiagnosticsLog.add(appContext, "NATIVE_PLAYER_SEEK",
                            "$source positionMs=${newPosition.positionMs}")
                    }
                }
            })
            exo.setMediaItem(MediaItem.fromUri(mediaUrl))
            showStatus("Video akışı hazırlanıyor…")
            exo.prepare()
            exo.playWhenReady = playbackPrefs.getBoolean("auto_play", true)
            pipButton?.setOnClickListener {
                activity?.enterPictureInPictureMode(PictureInPictureParams.Builder().build())
            }
        } catch (e: Exception) {
            DiagnosticsLog.add(appContext, "NATIVE_PLAYER_INIT_ERROR", "$source player init failed", e)
            showStatus("Oynatıcı başlatılamadı: ${e.message}")
        }
    }

    private fun showInstagram(url: String) {
        optionsButton?.text = "İndirme seçenekleri"
        showStatus("Instagram Reel için kaydırılabilir video akışı aranıyor…")
        DiagnosticsLog.add(requireContext(), "INSTAGRAM_NATIVE_RESOLVE_START",
            "Anonim public Reel resolver isteği başlıyor; ${DiagnosticsLog.networkSnapshot(requireContext())}")

        viewLifecycleOwner.lifecycleScope.launch {
            val playback = withContext(Dispatchers.IO) { resolveInstagramStream(url) }
            if (!isAdded) {
                DiagnosticsLog.add(requireContext(), "INSTAGRAM_RESOLVE_CANCELLED_UI", "Ekran bağlantısı kesildi; arka plan indirmesi etkilenmez")
                return@launch
            }
            if (playback != null) {
                DiagnosticsLog.add(requireContext(), "INSTAGRAM_NATIVE_RESOLVE_SUCCESS",
                    "Range destekli akış alındı; durationSeconds=${playback.durationSeconds}")
                startNativeVideo(playback.streamUrl, "INSTAGRAM_REEL")
                return@launch
            }

            DiagnosticsLog.add(requireContext(), "INSTAGRAM_NATIVE_RESOLVE_FALLBACK",
                "Bağımsız video akışı alınamadı; resmi embed oynatıcısına dönülüyor")
            showStatus("Bu Reel için bağımsız akış alınamadı. Instagram'ın resmi oynatıcısı deneniyor…")
            val responseHtml = withContext(Dispatchers.IO) { fetchInstagramOEmbed(url) }
            if (!isAdded) return@launch

            val web = createWebView()
            val embed = responseHtml ?: instagramFallbackEmbed(url)
            web.loadDataWithBaseURL("https://www.instagram.com/",
                htmlDocument(embed, "Instagram içeriği"), "text/html", "UTF-8", null)
            DiagnosticsLog.add(requireContext(),
                if (responseHtml != null) "INSTAGRAM_OEMBED_SUCCESS" else "INSTAGRAM_OEMBED_FALLBACK",
                if (responseHtml != null) "Resmi oEmbed HTML alındı" else "embed.js fallback kullanılıyor")
            showStatus("Not: Instagram gömme oynatıcısında zaman çubuğu Instagram tarafından sunulmuyor.")
        }
    }

    private fun resolveInstagramStream(url: String, preferredQuality: String? = null): InstagramPlayback? {
        var connection: HttpURLConnection? = null
        val appContext = requireContext().applicationContext
        return try {
            val normalized = LinkValidator.normalizeUrl(url) ?: return null
            val baseUrl = BuildConfig.MEDIA_RESOLVER_BASE_URL.trimEnd('/')
            connection = (URL("$baseUrl/v1/instagram/resolve").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12_000
                readTimeout = 35_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "LinkViewer-Android")
            }
            val requestJson = JSONObject().put("url", normalized)
            if (!preferredQuality.isNullOrBlank()) requestJson.put("quality", preferredQuality.lowercase(java.util.Locale.ROOT))
            val body = requestJson.toString().toByteArray(Charsets.UTF_8)
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            DiagnosticsLog.add(appContext, "INSTAGRAM_RESOLVER_HTTP", "HTTP $status; requestUrl=${DiagnosticsLog.safeUrl("$baseUrl/v1/instagram/resolve")}; ${DiagnosticsLog.networkSnapshot(appContext)}")
            if (status !in 200..299) {
                val detail = runCatching { JSONObject(responseText).optString("error") }
                    .getOrDefault("Resolver yanıt vermedi")
                DiagnosticsLog.add(appContext, "INSTAGRAM_RESOLVER_REJECTED", detail.take(300))
                return null
            }

            val json = JSONObject(responseText)
            val streamPath = json.optString("stream_url")
            if (!streamPath.startsWith("/v1/instagram/stream/")) {
                DiagnosticsLog.add(appContext, "INSTAGRAM_RESOLVER_INVALID_RESPONSE", "stream_url formatı geçersiz")
                return null
            }
            val duration = json.optDouble("duration", 0.0)
            val streamUrl = "$baseUrl$streamPath"
            DiagnosticsLog.add(appContext, "INSTAGRAM_RESOLVER_STREAM_READY",
                "seekSupported=${json.optBoolean("seek_supported")}; durationSeconds=$duration")
            InstagramPlayback(streamUrl, duration)
        } catch (e: Exception) {
            DiagnosticsLog.add(appContext, "INSTAGRAM_RESOLVER_EXCEPTION", "Resolver bağlantısı kurulamadı", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun showTwitch(url: String) {
        val embedUrl = com.dincer552.instaviewer.media.TwitchEmbedResolver.buildEmbedUrl(url)
        if (embedUrl == null) {
            DiagnosticsLog.add(requireContext(), "TWITCH_EMBED_UNRESOLVED",
                "Twitch URL türü tanınmadı; platform sayfasına dönülüyor")
            showPlatformPage(url)
            return
        }
        optionsButton?.text = "İndirme seçenekleri"
        showStatus("Twitch resmi oynatıcısı hazırlanıyor…")
        val web = createWebView()
        val embed = "<iframe class=\"video-frame\" src=\"${htmlEscape(embedUrl)}\" " +
            "style=\"display:block;width:100%;min-width:400px;height:65vh;min-height:300px;max-height:720px;border:0;\" " +
            "allowfullscreen allow=\"autoplay; fullscreen\"></iframe>"
        web.loadDataWithBaseURL("https://localhost/", htmlDocument(embed, "Twitch video"),
            "text/html", "UTF-8", null)
        DiagnosticsLog.add(requireContext(), "TWITCH_EMBED_LOADED",
            "official Twitch iframe; parent=localhost; source=${DiagnosticsLog.safeUrl(url)}")
    }
    private fun showYouTube(url: String) {
        val videoId = LinkValidator.youtubeVideoId(url)
        optionsButton?.text = "İndirme seçenekleri"

        if (videoId == null) {
            DiagnosticsLog.add(requireContext(), "YOUTUBE_VIDEO_ID_INVALID",
                "YouTube bağlantısından geçerli video kimliği alınamadı; ${DiagnosticsLog.safeUrl(url)}")
            showYouTubeFallback("INVALID_VIDEO_ID")
            return
        }

        mediaWebView?.apply {
            stopLoading()
            (parent as? ViewGroup)?.removeView(this)
            destroy()
        }
        mediaWebView = null

        youtubePlayerView?.let { old ->
            viewLifecycleOwner.lifecycle.removeObserver(old)
            old.release()
            (old.parent as? ViewGroup)?.removeView(old)
        }

        playerView?.visibility = View.GONE
        pipButton?.visibility = View.GONE
        youtubeFallbackButton?.let { (it.parent as? ViewGroup)?.removeView(it) }
        youtubeFallbackButton = null
        showStatus("YouTube oynatıcısı hazırlanıyor…")

        val preferences = requireContext().getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        val autoPlay = preferences.getBoolean("auto_play", true)
        val youtubeView = YouTubePlayerView(requireContext()).apply {
            id = View.generateViewId()
            setBackgroundColor(Color.BLACK)
            enableAutomaticInitialization = false
        }
        youtubePlayerView = youtubeView

        val params = android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.Gravity.TOP
        )
        rootContainer?.addView(youtubeView, 0, params)
        viewLifecycleOwner.lifecycle.addObserver(youtubeView)

        // Library 13.1.0 supplies the Android package identity as the player origin/Referer.
        // Privacy-enhanced mode is YouTube's supported youtube-nocookie embed domain.
        val playerOptions = IFramePlayerOptions.Builder(requireContext())
            .controls(1)
            .rel(0)
            .fullscreen(1)
            .privacyEnhancedMode(true)
            .build()

        DiagnosticsLog.add(requireContext(), "YOUTUBE_PLAYER_INIT",
            "library=13.1.0; videoId=$videoId; autoPlay=$autoPlay; privacyEnhancedMode=true; lifecycleObserver=true; appId=${requireContext().packageName}")

        youtubeView.initialize(object : AbstractYouTubePlayerListener() {
            override fun onReady(youTubePlayer: YouTubePlayer) {
                DiagnosticsLog.add(requireContext(), "YOUTUBE_PLAYER_READY",
                    "Library player initialized; videoId=$videoId; autoPlay=$autoPlay")
                if (currentPlatform != "YouTube") statusText?.visibility = View.GONE
                if (autoPlay) {
                    youTubePlayer.loadVideo(videoId, 0f)
                } else {
                    youTubePlayer.cueVideo(videoId, 0f)
                }
            }

            override fun onStateChange(
                youTubePlayer: YouTubePlayer,
                state: PlayerConstants.PlayerState
            ) {
                DiagnosticsLog.add(requireContext(), "YOUTUBE_PLAYER_STATE",
                    "videoId=$videoId; state=$state")
            }

            override fun onError(
                youTubePlayer: YouTubePlayer,
                error: PlayerConstants.PlayerError
            ) {
                DiagnosticsLog.add(requireContext(), "YOUTUBE_PLAYER_ERROR",
                    "libraryError=$error; videoId=$videoId; source=${DiagnosticsLog.safeUrl(url)}")
                showYouTubeFallback(error.name)
            }
        }, true, playerOptions, null)
    }

    private fun openYouTubeExternally(url: String) {
        val context = context ?: return
        val uri = Uri.parse(url)
        val appIntent = Intent(Intent.ACTION_VIEW, uri)
            .setPackage("com.google.android.youtube")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            // Try launching the official app directly. This avoids package-visibility query issues.
            startActivity(appIntent)
            DiagnosticsLog.add(context, "YOUTUBE_OPEN_APP",
                "YouTube uygulamasına Shorts yönlendirmesi yapıldı; ${DiagnosticsLog.safeUrl(url)}")
        } catch (appError: Exception) {
            DiagnosticsLog.add(context, "YOUTUBE_APP_NOT_AVAILABLE",
                "YouTube uygulaması açılamadı; tarayıcıya geçiliyor", appError)
            try {
                val browserIntent = Intent(Intent.ACTION_VIEW, uri)
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                startActivity(browserIntent)
                DiagnosticsLog.add(context, "YOUTUBE_OPEN_BROWSER",
                    "Varsayılan tarayıcıya Shorts yönlendirmesi yapıldı")
            } catch (browserError: Exception) {
                DiagnosticsLog.add(context, "YOUTUBE_EXTERNAL_OPEN_ERROR",
                    "YouTube uygulaması veya tarayıcı açılamadı", browserError)
                Toast.makeText(context,
                    "YouTube bağlantısı açılamadı. YouTube uygulamasını yükle veya güncelle.",
                    Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showYouTubeFallback(errorCode: Int) =
        showYouTubeFallback(errorCode.toString())

    private fun showYouTubeFallback(errorCode: String) {
        val message = when (errorCode) {
            "INVALID_VIDEO_ID", "INVALID_PARAMETER_IN_REQUEST" ->
                "YouTube bağlantısı geçerli bir video içermiyor."
            "HTML_5_PLAYER" ->
                "YouTube HTML5 oynatıcısı bu videoyu oynatamadı."
            "VIDEO_NOT_FOUND" ->
                "Video bulunamadı, kaldırılmış veya özel olarak ayarlanmış olabilir."
            "VIDEO_NOT_PLAYABLE_IN_EMBEDDED_PLAYER" ->
                "Video sahibi bu videonun başka uygulamalarda oynatılmasına izin vermiyor."
            "REQUEST_MISSING_HTTP_REFERER" ->
                "YouTube uygulama kimliğini doğrulayamadı. YouTube uygulamasında açmayı dene."
            else ->
                "YouTube oynatıcısı bu videoyu uygulama içinde oynatamadı ($errorCode)."
        }
        showStatus(message)
        if (youtubeFallbackButton?.parent != null) return

        val button = Button(requireContext()).apply {
            text = "YouTube'da izle"
            setOnClickListener {
                DiagnosticsLog.add(requireContext(), "YOUTUBE_EXTERNAL_FALLBACK",
                    "Kullanıcı YouTube uygulamasına/tarayıcıya yönlendirildi; error=$errorCode")
                currentUrl?.let { openYouTubeExternally(it) }
            }
        }
        youtubeFallbackButton = button
        val params = android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL
        ).apply { topMargin = (112 * resources.displayMetrics.density).toInt() }
        rootContainer?.addView(button, params)
    }

    private fun recordMediaHistory(url: String, platform: String) {
        val context = context ?: return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                com.dincer552.instaviewer.data.DatabaseProvider.getDatabase(context)
                    .mediaContentDao().recordHistory(
                        com.dincer552.instaviewer.data.MediaContent(
                            url = url,
                            platform = platform,
                            title = "$platform bağlantısı",
                            mediaType = if (LinkValidator.isDirectMediaUrl(url)) "video" else "link"
                        )
                    )
            }.onSuccess {
                DiagnosticsLog.add(context, "MEDIA_HISTORY_SAVED",
                    "platform=$platform; url=${DiagnosticsLog.safeUrl(url)}")
            }.onFailure {
                DiagnosticsLog.add(context, "MEDIA_HISTORY_SAVE_ERROR", "Medya geçmişine eklenemedi", it)
            }
        }
    }

    private fun showX(url: String) {
        val web = createWebView()
        optionsButton?.text = "İndirme seçenekleri"
        showStatus("X gönderisinin resmi embed oynatıcısı yükleniyor…")
        val safeUrl = htmlEscape(url)
        val embed = """
            <blockquote class="twitter-tweet"><a href="$safeUrl">Gönderiyi X üzerinde görüntüle</a></blockquote>
            <script async src="https://platform.x.com/widgets.js" charset="utf-8"></script>
        """.trimIndent()
        web.loadDataWithBaseURL("https://x.com/", htmlDocument(embed, "X gönderisi"), "text/html", "UTF-8", null)
    }

    private fun showPlatformPage(url: String) {
        val web = createWebView()
        optionsButton?.text = "İndirme seçenekleri"
        showStatus("$currentPlatform içeriği yükleniyor…")
        web.loadUrl(url)
    }

    private fun createWebView(): WebView {
        playerView?.visibility = View.GONE
        pipButton?.visibility = View.GONE
        mediaWebView?.let { old ->
            (old.parent as? ViewGroup)?.removeView(old)
            old.destroy()
        }
        val web = WebView(requireContext()).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadsImagesAutomatically = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mediaPlaybackRequiresUserGesture = !requireContext().getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE).getBoolean("auto_play", true)
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            DiagnosticsLog.add(requireContext(), "WEBVIEW_SETTINGS_APPLIED",
                "javascript=true; domStorage=true; images=true; mixedContent=NEVER_ALLOW; mediaGestureRequired=${settings.mediaPlaybackRequiresUserGesture}")
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                    DiagnosticsLog.add(requireContext(), "WEB_CONSOLE", "${message.messageLevel()}: ${message.message()} (${message.sourceId()}:${message.lineNumber()})")
                    return true
                }
                override fun onProgressChanged(view: WebView?, progress: Int) {
                    if (progress == 100) DiagnosticsLog.add(requireContext(), "WEB_PROGRESS", "page progress=100")
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    DiagnosticsLog.add(requireContext(), "WEB_PAGE_STARTED", url?.let(DiagnosticsLog::safeUrl) ?: "url=null")
                }
                override fun onPageFinished(view: WebView?, url: String?) {
                    DiagnosticsLog.add(requireContext(), "WEB_PAGE_FINISHED", url?.let(DiagnosticsLog::safeUrl) ?: "url=null")
                    statusText?.visibility = View.GONE
                }
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    DiagnosticsLog.add(requireContext(), "WEB_NAVIGATION_REQUEST",
                        "mainFrame=${request?.isForMainFrame}; ${request?.url?.toString()?.let(DiagnosticsLog::safeUrl) ?: "url=null"}")
                    return false
                }
                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    response: android.webkit.WebResourceResponse?
                ) {
                    DiagnosticsLog.add(requireContext(), "WEB_HTTP_ERROR",
                        "mainFrame=${request?.isForMainFrame}; status=${response?.statusCode}; reason=${response?.reasonPhrase}; ${request?.url?.toString()?.let(DiagnosticsLog::safeUrl)}")
                }
                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    DiagnosticsLog.add(requireContext(), "WEB_RESOURCE_ERROR", "mainFrame=${request?.isForMainFrame}; code=${error?.errorCode}; ${error?.description}; ${request?.url?.toString()?.let(DiagnosticsLog::safeUrl)}")
                    if (request?.isForMainFrame == true) {
                        if (currentPlatform == "YouTube") showYouTubeFallback(error?.errorCode ?: 0)
                        else showStatus("İçerik yüklenemedi. Loglar bölümünden hata ayrıntısını görebilirsin.")
                    }
                }
            }
        }
        DiagnosticsLog.add(requireContext(), "WEBVIEW_CREATE", "WebView hazırlanıyor")
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        rootContainer?.addView(web, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        mediaWebView = web
        DiagnosticsLog.add(requireContext(), "WEBVIEW_ATTACHED", "WebView root içine eklendi")
        return web
    }

    private fun fetchInstagramOEmbed(url: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(url, "UTF-8")
            val endpoint = URL("https://graph.facebook.com/v27.0/instagram_oembed?url=$encoded&maxwidth=658")
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 18_000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "LinkViewer-Android")
            }
            val responseCode = connection.responseCode
            DiagnosticsLog.add(requireContext(), "INSTAGRAM_OEMBED_HTTP", "HTTP $responseCode")
            if (responseCode !in 200..299) {
                val detail = runCatching { connection.errorStream?.bufferedReader()?.use { it.readText() }?.take(400) }.getOrNull().orEmpty()
                DiagnosticsLog.add(requireContext(), "INSTAGRAM_OEMBED_HTTP_ERROR", detail)
                return null
            }
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                .optString("html").takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            DiagnosticsLog.add(requireContext(), "INSTAGRAM_OEMBED_EXCEPTION", "oEmbed isteği başarısız", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun instagramFallbackEmbed(url: String): String {
        val safe = htmlEscape(url)
        return """
            <blockquote class="instagram-media" data-instgrm-permalink="$safe" data-instgrm-version="14"
              style="background:#fff;border:0;margin:1px auto;max-width:658px;width:calc(100% - 2px);">
              <a href="$safe">Bu gönderiyi Instagram'da görüntüle</a>
            </blockquote>
            <script async src="https://www.instagram.com/embed.js"></script>
        """.trimIndent()
    }

    private fun htmlDocument(body: String, title: String): String {
        val safeTitle = htmlEscape(title)
        return """
            <!doctype html><html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            <meta charset="utf-8"><title>$safeTitle</title>
            <style>
              html,body{margin:0;padding:0;min-height:100%;background:#101116;color:#fff}
              body{display:flex;justify-content:center;align-items:flex-start;font-family:Arial,sans-serif}
              .video-frame{display:block;width:100%;height:56.25vw;max-height:80vh;min-height:220px;background:#000}
              iframe.video-frame{width:100%;height:56.25vw;max-height:80vh;min-height:220px;border:0}
              .instagram-media{max-width:658px!important;min-width:0!important;width:calc(100% - 2px)!important;margin:1px auto!important}
              .twitter-tweet{margin:8px auto!important}
            </style></head><body><main style="width:100%;max-width:760px;">$body</main></body></html>
        """.trimIndent()
    }

    private fun htmlEscape(value: String): String = value.replace("&", "&amp;").replace("\"", "&quot;")
        .replace("<", "&lt;").replace(">", "&gt;").replace("'", "&#39;")

    private fun showDownloadOptions() {
        val url = currentUrl ?: return
        DiagnosticsLog.add(requireContext(), "DOWNLOAD_OPTIONS_OPEN", "Platform=$currentPlatform")
        val downloadPrefs = requireContext().getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        when (currentPlatform) {
            "Direct Media" -> downloadDirectMedia(url)
            "Instagram" -> {
                AlertDialog.Builder(requireContext())
                    .setTitle("Instagram video indirme")
                    .setMessage("Herkese açık ve indirilebilir Reel videosunu LinkViewer üzerinden telefonunun İndirilenler klasörüne kaydedebilirsin. Yalnızca indirme hakkın olan içerikleri kaydet.")
                    .setPositiveButton("Videoyu indir") { _, _ -> downloadInstagramVideo(url) }
                    .setNeutralButton("Instagram'da aç") { _, _ -> openInAppOrBrowser(url, "com.instagram.android") }
                    .setNegativeButton("Kapat", null)
                    .show()
            }
            "YouTube" -> showYouTubeDownloadOptions(url)
            "X / Twitter" -> AlertDialog.Builder(requireContext())
                .setTitle("X video indirme seçenekleri")
                .setMessage("X, uygun ücretli abonelere yalnızca gönderi sahibi indirmeye izin verdiyse belirli videolar için indirme seçeneği sunar. X uygulamasında gönderinin üç nokta menüsünden 'Videoyu indir' seçeneğini kontrol et. İzin kapalıysa LinkViewer indirmeyi zorlamaz.")
                .setPositiveButton("X'te aç") { _, _ -> openInAppOrBrowser(url, "com.twitter.android") }
                .setNeutralButton("Resmi indirme yardımı") { _, _ -> openInBrowser("https://help.x.com/en/using-x/x-videos") }
                .setNegativeButton("Kapat", null).show()
            else -> probeAndOfferDownload(url)
        }
    }

    private fun showYouTubeDownloadOptions(url: String) {
        val appContext = requireContext().applicationContext
        downloadOptionsSection?.visibility = View.VISIBLE
        retryOptionsButton?.visibility = View.GONE
        folderButton?.visibility = View.GONE
        optionsButton?.visibility = View.GONE
        youtubeOptions = null
        downloadChoicesContainer?.removeAllViews()
        renderStatus("Video seçenekleri aranıyor", "Bağlantı analiz ediliyor, uygun video ve ses kaliteleri alınıyor…")
        DiagnosticsLog.add(appContext, "YOUTUBE_FORMATS_REQUEST", "yt-dlp inspect başladı; " + DiagnosticsLog.safeUrl(url))
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val video = YtDlnisEngine.inspect(appContext, url)
                if (!isAdded) return@launch
                youtubeOptions = video
                showingAudioChoices = false
                renderYouTubeChoices()
                renderStatus("İndirme seçenekleri hazır", "Video veya ses kalitesine dokunarak indirmeyi başlat.")
                retryOptionsButton?.visibility = View.GONE
                DiagnosticsLog.add(appContext, "YOUTUBE_FORMATS_READY",
                    "titleFound=${video.title.isNotBlank()}; formats=${video.choices.size}; uploaderFound=${video.uploader != null}")
            } catch (error: Exception) {
                DiagnosticsLog.add(appContext, "YOUTUBE_FORMATS_FAILED", "yt-dlp format analizi başarısız", error)
                if (isAdded) {
                    renderStatus("Seçenekler alınamadı", error.message?.take(220) ?: "yt-dlp video bilgilerini alamadı.", isError = true)
                    retryOptionsButton?.visibility = View.VISIBLE
                    downloadChoicesContainer?.removeAllViews()
                }
            }
        }
    }

    private fun renderYouTubeChoices() {
        val options = youtubeOptions ?: return
        val container = downloadChoicesContainer ?: return
        val videoChoices = options.choices.filterNot { it.audioOnly }
        val audioChoices = options.choices.filter { it.audioOnly }
        videoTabButton?.text = "Video (${videoChoices.size})"
        audioTabButton?.text = "Ses (${audioChoices.size})"
        audioTabButton?.visibility = if (audioChoices.isEmpty()) View.GONE else View.VISIBLE
        styleFormatTab(videoTabButton, !showingAudioChoices)
        styleFormatTab(audioTabButton, showingAudioChoices)
        val choices = if (showingAudioChoices) audioChoices else videoChoices
        container.removeAllViews()
        if (choices.isEmpty()) {
            container.addView(TextView(requireContext()).apply {
                text = "Bu bağlantı için bu türde seçenek bulunamadı."
                textSize = 11f
                setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.textSecondary))
                setPadding(10.dp, 12.dp, 10.dp, 12.dp)
            })
            return
        }
        choices.forEach { choice ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(10.dp, 7.dp, 8.dp, 7.dp)
                background = GradientDrawable().apply {
                    setColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.amoledPanel))
                    setStroke(1.dp, androidx.core.content.ContextCompat.getColor(requireContext(), R.color.divider))
                    cornerRadius = 13.dp.toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 6.dp }
                isClickable = true
                isFocusable = true
                setOnClickListener { enqueueYouTubeDownload(currentUrl ?: return@setOnClickListener, options.title, choice) }
            }
            val labels = LinearLayout(requireContext()).apply { orientation = LinearLayout.VERTICAL }
            labels.addView(TextView(requireContext()).apply {
                text = choice.label
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.textPrimary))
            })
            labels.addView(TextView(requireContext()).apply {
                text = buildString {
                    append(if (choice.audioOnly) "MP3 · Ses" else "MP4 · Video")
                    if (choice.details.isNotBlank()) append(" · ").append(choice.details)
                    append(" · ").append(choiceSizeText(choice))
                }
                textSize = 10f
                setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(), R.color.textSecondary))
                setPadding(0, 2.dp, 0, 0)
            })
            row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
            val action = Button(requireContext()).apply {
                text = "İndir"
                textSize = 11f
                minHeight = 38.dp
                minWidth = 66.dp
                setOnClickListener { enqueueYouTubeDownload(currentUrl ?: return@setOnClickListener, options.title, choice) }
            }
            row.addView(action)
            container.addView(row)
        }
    }

    private fun styleFormatTab(button: Button?, selected: Boolean) {
        button ?: return
        button.setTextColor(if (selected) androidx.core.content.ContextCompat.getColor(requireContext(), R.color.textInverse) else androidx.core.content.ContextCompat.getColor(requireContext(), R.color.textPrimary))
        button.background = GradientDrawable().apply {
            setColor(if (selected) androidx.core.content.ContextCompat.getColor(requireContext(), R.color.colorSecondary) else androidx.core.content.ContextCompat.getColor(requireContext(), R.color.amoledPanel))
            cornerRadius = 20.dp.toFloat()
        }
    }

    private fun renderStatus(title: String, detail: String, progress: Int? = null, isError: Boolean = false) {
        statusText?.text = title
        statusText?.setTextColor(if (isError) androidx.core.content.ContextCompat.getColor(requireContext(), R.color.colorError) else androidx.core.content.ContextCompat.getColor(requireContext(), R.color.textPrimary))
        statusDetailText?.text = detail.take(260)
        statusDetailText?.setTextColor(if (isError) androidx.core.content.ContextCompat.getColor(requireContext(), R.color.colorError) else androidx.core.content.ContextCompat.getColor(requireContext(), R.color.textSecondary))
        statusProgress?.apply {
            if (progress == null) visibility = View.GONE
            else { visibility = View.VISIBLE; this.progress = progress.coerceIn(0, 100) }
        }
    }

    private fun observeYouTubeDownloads(url: String) {
        val manager = WorkManager.getInstance(requireContext())
        val videoTag = "youtube-download-${LinkValidator.youtubeVideoId(url) ?: url.hashCode()}"
        manager.getWorkInfosByTagLiveData(videoTag).observe(viewLifecycleOwner) { matching ->
            val info = activeYouTubeWorkId?.let { id -> matching.firstOrNull { it.id == id } }
                ?: matching.firstOrNull { it.state == WorkInfo.State.RUNNING }
                ?: matching.firstOrNull { it.state == WorkInfo.State.ENQUEUED }
                ?: matching.lastOrNull()
                ?: return@observe
            val choice = info.progress.getString(YtDlnisDownloadWorker.KEY_CHOICE_LABEL)
                ?: pendingYouTubeChoiceLabel ?: "Seçilen kalite"
            when (info.state) {
                WorkInfo.State.ENQUEUED -> {
                    folderButton?.visibility = View.GONE
                    val stage = info.progress.getString(YtDlnisDownloadWorker.KEY_STAGE)
                    val detail = info.progress.getString(YtDlnisDownloadWorker.KEY_DETAIL)
                    if (!stage.isNullOrBlank() && !detail.isNullOrBlank()) {
                        renderStatus(stage, detail)
                    } else {
                        renderStatus("İndirme sıraya alındı", "$choice · İndirme görevi başlatılması bekleniyor…")
                    }
                }
                WorkInfo.State.RUNNING -> {
                    val stage = info.progress.getString(YtDlnisDownloadWorker.KEY_STAGE) ?: "İndiriliyor"
                    val detail = info.progress.getString(YtDlnisDownloadWorker.KEY_DETAIL) ?: "$choice indiriliyor…"
                    val percent = info.progress.getInt(YtDlnisDownloadWorker.KEY_PROGRESS, 0)
                    val eta = info.progress.getLong(YtDlnisDownloadWorker.KEY_ETA_SECONDS, -1L)
                    val secondLine = buildString {
                        append(detail.take(150))
                        if (percent > 0) append(" · %").append(percent)
                        if (eta >= 0) append(" · Kalan ").append(eta).append(" sn")
                    }
                    folderButton?.visibility = View.GONE
                    renderStatus("$stage · $choice", secondLine, percent)
                }
                WorkInfo.State.SUCCEEDED -> {
                    folderButton?.visibility = View.VISIBLE
                    renderStatus("İndirme tamamlandı", "Dosya İndirilenler/InstaViewer klasörüne kaydedildi.", 100)
                }
                WorkInfo.State.FAILED -> {
                    folderButton?.visibility = View.GONE
                    val error = info.outputData.getString(YtDlnisDownloadWorker.KEY_ERROR)
                        ?: "İşlem başarısız oldu; hata ayrıntısı alınamadı."
                    val errorCode = info.outputData.getString(YtDlnisDownloadWorker.KEY_ERROR_CODE)
                    val userMessage = info.outputData.getString(YtDlnisDownloadWorker.KEY_ERROR_MESSAGE)
                    renderStatus(
                        "İndirme başarısız${if (errorCode.isNullOrBlank()) "" else " · $errorCode"}",
                        userMessage ?: error,
                        isError = true
                    )
                }
                WorkInfo.State.CANCELLED -> {
                    folderButton?.visibility = View.GONE
                    renderStatus("İndirme iptal edildi", "İndirme işlemi durduruldu.")
                }
                WorkInfo.State.BLOCKED -> renderStatus("İndirme bekliyor", "Önceki görev tamamlandığında başlayacak…")
            }
        }
    }

    private fun openDownloadFolder() {
        val context = context ?: return
        val folderUri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents", "primary:Download/InstaViewer"
        )
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(folderUri, "vnd.android.document/directory")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (error: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_FOLDER_OPEN_FALLBACK", "Dosya yöneticisi klasör URI'sini açamadı", error)
            try {
                startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))
            } catch (fallback: Exception) {
                DiagnosticsLog.add(context, "DOWNLOAD_FOLDER_OPEN_ERROR", "İndirilenler klasörü açılamadı", fallback)
                Toast.makeText(context, "Dosya yöneticisi açılamadı. İndirilenler/InstaViewer klasörünü kontrol et.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun buildYouTubeInputData(
        url: String,
        title: String,
        choice: YtDlnisEngine.Choice
    ): androidx.work.Data {
        val builder = androidx.work.Data.Builder()
            .putString(YtDlnisDownloadWorker.KEY_URL, url)
            .putString(YtDlnisDownloadWorker.KEY_FORMAT, choice.formatSelector)
            .putBoolean(YtDlnisDownloadWorker.KEY_AUDIO_ONLY, choice.audioOnly)
            .putString(YtDlnisDownloadWorker.KEY_TITLE, title)
            .putString(YtDlnisDownloadWorker.KEY_CHOICE_LABEL, choice.label)
        if (choice.approxSizeBytes > 0) {
            builder.putLong(YtDlnisDownloadWorker.KEY_TOTAL_BYTES, choice.approxSizeBytes)
        }
        return builder.build()
    }









    private val Int.dp: Int get() = (this * resources.displayMetrics.density).toInt()

    /**
     * Quality row size text. Reported sizes are shown as-is; bitrate-based
     * estimates are clearly marked with "~" and "(tahmini)".
     */
    private fun choiceSizeText(choice: YtDlnisEngine.Choice): String = when {
        choice.approxSizeBytes > 0 && !choice.sizeIsEstimate ->
            FormatRepository.formatSize(choice.approxSizeBytes)
        choice.approxSizeBytes > 0 ->
            "~${FormatRepository.formatSize(choice.approxSizeBytes)} (tahmini)"
        else -> "boyut bilinmiyor"
    }

    private fun enqueueYouTubeDownload(
        url: String,
        title: String,
        choice: YtDlnisEngine.Choice
    ) {
        val context = requireContext()
        viewLifecycleOwner.lifecycleScope.launch {
            val activeCount = try {
                withContext(Dispatchers.IO) {
                    DatabaseProvider.getDatabase(context).downloadDao().countActiveByUrl(url)
                }
            } catch (error: Exception) {
                DiagnosticsLog.add(context, "DOWNLOAD_DB_ERROR",
                    "duplicate-check; ${error.javaClass.simpleName}: ${error.message}", error)
                0
            }
            if (activeCount > 0) {
                Toast.makeText(context, "Bu bağlantının indirilmesi zaten kuyrukta.", Toast.LENGTH_SHORT).show()
                return@launch
            }
            enqueueYouTubeDownloadInternal(url, title, choice)
        }
    }







    private fun enqueueYouTubeDownloadInternal(
        url: String,
        title: String,
        choice: YtDlnisEngine.Choice
    ) {
        val context = requireContext()
        val prefs = context.getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        val wifiOnly = prefs.getBoolean("wifi_only", false)
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<YtDlnisDownloadWorker>()
            .setInputData(buildYouTubeInputData(url, title, choice))
            .setConstraints(constraints)
            // User taps download while the player screen is visible. Expedited work
            // lets WorkManager promote the download immediately from this foreground
            // interaction instead of delaying a foreground-service start until the
            // app has moved to the background. Fall back to regular work if quota ends.
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .addTag("youtube-download")
            .addTag("youtube-download-${LinkValidator.youtubeVideoId(url) ?: url.hashCode()}")
            .build()

        try {
            val uniqueName = "youtube-download-${LinkValidator.youtubeVideoId(url) ?: request.id}-${System.currentTimeMillis()}"
            activeYouTubeWorkId = request.id
            pendingYouTubeChoiceLabel = choice.label
            folderButton?.visibility = View.GONE
            renderStatus("İndirme sıraya alındı", "${choice.label} hazırlanıyor…")
            WorkManager.getInstance(context).enqueueUniqueWork(uniqueName, ExistingWorkPolicy.KEEP, request)
            DiagnosticsLog.add(context, "YOUTUBE_DOWNLOAD_QUEUED",
                "workId=${request.id}; choice=${choice.label}; wifiOnly=$wifiOnly; title=${title.take(120)}")
            observeYouTubeDownloads(url)
        } catch (error: Exception) {
            DiagnosticsLog.add(context, "YOUTUBE_DOWNLOAD_QUEUE_ERROR", "WorkManager kuyruğuna eklenemedi", error)
            Toast.makeText(context, "YouTube indirmesi başlatılamadı.", Toast.LENGTH_LONG).show()
        }
    }













    private fun downloadInstagramVideo(permalink: String) {
        val context = requireContext().applicationContext
        val downloadPrefs = requireContext().getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        val quality = when (downloadPrefs.getString("download_quality", "Otomatik")) {
            "Yüksek" -> "high"
            "Standart" -> "standard"
            else -> "auto"
        }
        val shortcode = Regex("/(?:reel|reels)/([A-Za-z0-9_-]+)")
            .find(Uri.parse(permalink).path.orEmpty())?.groupValues?.getOrNull(1) ?: "video"
        val fileName = "Instagram_$shortcode.mp4"
        val wifiOnly = downloadPrefs.getBoolean("wifi_only", false)
        val allowRoaming = downloadPrefs.getBoolean("allow_roaming", false)
        val notifications = downloadPrefs.getBoolean("download_notifications", true)
        DiagnosticsLog.add(context, "INSTAGRAM_DOWNLOAD_SETTINGS",
            "quality=$quality; wifiOnly=$wifiOnly; allowRoaming=$allowRoaming; notifications=$notifications; file=$fileName")
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<InstagramDownloadWorker>()
            .setInputData(workDataOf(
                InstagramDownloadWorker.KEY_URL to permalink,
                InstagramDownloadWorker.KEY_QUALITY to quality,
                InstagramDownloadWorker.KEY_FILE_NAME to fileName,
                InstagramDownloadWorker.KEY_WIFI_ONLY to wifiOnly,
                InstagramDownloadWorker.KEY_ALLOW_ROAMING to allowRoaming,
                InstagramDownloadWorker.KEY_NOTIFICATIONS to notifications
            ))
            .setConstraints(constraints)
            .build()
        try {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "instagram-download-$shortcode-${System.currentTimeMillis()}",
                ExistingWorkPolicy.KEEP,
                request
            )
            DiagnosticsLog.add(context, "INSTAGRAM_DOWNLOAD_WORK_QUEUED",
                "WorkManager id=${request.id}; file=$fileName; quality=$quality; wifiOnly=$wifiOnly; roaming=$allowRoaming; notifications=$notifications")
            Toast.makeText(requireContext(), "İndirme kuyruğa alındı. Menü değiştirsen de devam edecek.", Toast.LENGTH_LONG).show()
        } catch (error: Exception) {
            DiagnosticsLog.add(context, "INSTAGRAM_DOWNLOAD_QUEUE_ERROR", "WorkManager kuyruğuna eklenemedi", error)
            Toast.makeText(requireContext(), "İndirme kuyruğa eklenemedi. Sistem loglarını kontrol et.", Toast.LENGTH_LONG).show()
        }
    }

    private fun probeAndOfferDownload(url: String) {
        showStatus("Bağlantı doğrudan video dosyası içeriyor mu kontrol ediliyor…")
        viewLifecycleOwner.lifecycleScope.launch {
            val media = withContext(Dispatchers.IO) {
                com.dincer552.instaviewer.media.DirectMediaProbe.resolve(url)
            }
            if (!isAdded) return@launch
            if (media != null) {
                DiagnosticsLog.add(requireContext(), "DIRECT_MEDIA_PROBE_SUCCESS",
                    "mime=${media.mimeType}; size=${media.contentLength}; file=${media.fileName}; source=${DiagnosticsLog.safeUrl(url)}")
                AlertDialog.Builder(requireContext())
                    .setTitle("Video dosyası bulundu")
                    .setMessage("Tür: ${media.mimeType}\nBoyut: ${if (media.contentLength > 0) media.contentLength.toString() + " bayt" else "Bilinmiyor"}\nDosya: ${media.fileName}")
                    .setPositiveButton("İndir") { _, _ -> downloadDirectMedia(url, media) }
                    .setNegativeButton("Kapat", null)
                    .show()
            } else {
                DiagnosticsLog.add(requireContext(), "DIRECT_MEDIA_PROBE_EMPTY",
                    "Bu sayfa doğrudan video MIME türü sunmadı; ${DiagnosticsLog.safeUrl(url)}")
                AlertDialog.Builder(requireContext()).setTitle("Doğrudan video bulunamadı")
                    .setMessage("Bu bağlantıdan indirilebilir bir video dosyası algılanmadı. Kaynak sayfayı açabilirsin.")
                    .setPositiveButton("Bağlantıyı aç") { _, _ -> openInBrowser(url) }
                    .setNegativeButton("Kapat", null).show()
            }
        }
    }
    private fun downloadDirectMedia(url: String, probedMedia: com.dincer552.instaviewer.media.DirectMediaInfo? = null) {
        val context = requireContext()
        val downloadPrefs = context.getSharedPreferences("instaviewer_settings", Context.MODE_PRIVATE)
        val wifiOnly = downloadPrefs.getBoolean("wifi_only", false)
        val allowRoaming = downloadPrefs.getBoolean("allow_roaming", false)
        val notifications = downloadPrefs.getBoolean("download_notifications", true)
        if (!LinkValidator.isDirectMediaUrl(url) && probedMedia == null) {
            DiagnosticsLog.add(context, "DIRECT_DOWNLOAD_REJECTED",
                "URL doğrudan video uzantısı taşımıyor ve MIME doğrulaması yapılmadı: ${DiagnosticsLog.safeUrl(url)}")
            Toast.makeText(context, "Bu bağlantı doğrulanmış doğrudan video dosyası değil.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val uri = Uri.parse(url)
            val rawName = uri.lastPathSegment?.substringBefore('?').orEmpty()
            var fileName = (probedMedia?.fileName ?: rawName).replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                .takeIf { it.isNotBlank() } ?: ("InstaViewer_" + System.currentTimeMillis())
            if (!fileName.contains(".") && probedMedia != null) {
                fileName += com.dincer552.instaviewer.media.DirectMediaProbe.extensionForMimeType(probedMedia.mimeType)
            }
            val request = DownloadManager.Request(uri)
                .setTitle(fileName)
                .setDescription("LinkViewer|url=" + Uri.encode(url))
                .setNotificationVisibility(
                    if (notifications) DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                    else DownloadManager.Request.VISIBILITY_HIDDEN
                )
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                .setAllowedOverMetered(!wifiOnly)
                .setAllowedOverRoaming(allowRoaming)
            when {
                probedMedia != null -> request.setMimeType(probedMedia.mimeType)
                fileName.endsWith(".mp4", true) || fileName.endsWith(".m4v", true) -> request.setMimeType("video/mp4")
                fileName.endsWith(".webm", true) -> request.setMimeType("video/webm")
                fileName.endsWith(".mov", true) -> request.setMimeType("video/quicktime")
            }
            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            DiagnosticsLog.add(context, "DIRECT_DOWNLOAD_REQUEST",
                "url=${DiagnosticsLog.safeUrl(url)}; file=$fileName; wifiOnly=$wifiOnly; allowRoaming=$allowRoaming; notifications=$notifications")
            val downloadId = manager.enqueue(request)
            DiagnosticsLog.add(context, "DOWNLOAD_QUEUED", "DownloadManager id=$downloadId; file=$fileName; platform=Direct Media")
            Toast.makeText(context, "İndirme başlatıldı. Bildirimlerden takip edebilirsin.", Toast.LENGTH_LONG).show()
        } catch (error: Exception) {
            DiagnosticsLog.add(context, "DOWNLOAD_ERROR", "DownloadManager başlatılamadı", error)
            Toast.makeText(context, "İndirme başlatılamadı. Logları kontrol et.", Toast.LENGTH_LONG).show()
        }
    }

    private fun openInAppOrBrowser(url: String, packageName: String) {
        try {
            DiagnosticsLog.add(requireContext(), "OPEN_EXTERNAL_APP", "package=$packageName; ${DiagnosticsLog.safeUrl(url)}")
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(packageName))
            DiagnosticsLog.add(requireContext(), "OPEN_EXTERNAL_APP_OK", "Intent gönderildi; package=$packageName")
        } catch (error: Exception) {
            DiagnosticsLog.add(requireContext(), "OPEN_EXTERNAL_APP_ERROR", "package=$packageName açılamadı; tarayıcıya dönülüyor", error)
            openInBrowser(url)
        }
    }

    private fun openInBrowser(url: String) {
        try {
            DiagnosticsLog.add(requireContext(), "OPEN_BROWSER", DiagnosticsLog.safeUrl(url))
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.android.chrome"))
            DiagnosticsLog.add(requireContext(), "OPEN_BROWSER_OK", "Chrome intent gönderildi")
        } catch (error: Exception) {
            DiagnosticsLog.add(requireContext(), "OPEN_BROWSER_ERROR", "Chrome açılamadı", error)
            Toast.makeText(requireContext(), "Bağlantıyı açmak için ilgili uygulamayı veya Chrome'u yükle.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showStatus(message: String) {
        DiagnosticsLog.add(context ?: return, "PLAYER_STATUS", message)
        val lower = message.lowercase(java.util.Locale.ROOT)
        when {
            lower.contains("alınamadı") || lower.contains("başarısız") || lower.contains("hata") || lower.contains("geçerli bir bağlantı") ->
                renderStatus("İşlem başarısız", message, isError = true)
            lower.contains("analiz") || lower.contains("format") || lower.contains("seçenek") ->
                renderStatus("Video seçenekleri aranıyor", message)
            lower.contains("dönüştür") || lower.contains("ffmpeg") ->
                renderStatus("Video dönüştürülüyor", message)
            lower.contains("indir") -> renderStatus("İndirme hazırlanıyor", message)
            else -> renderStatus("Medya durumu", message)
        }
        statusText?.visibility = View.VISIBLE
    }

    override fun onPause() {
        context?.let { DiagnosticsLog.add(it, "PLAYER_PAUSE", "Medya ekranı arka plana alındı") }
        mediaWebView?.onPause()
        exoPlayer?.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        context?.let { DiagnosticsLog.add(it, "PLAYER_RESUME", "Medya ekranı yeniden görünür oldu") }
        mediaWebView?.onResume()
        exoPlayer?.play()
    }

    override fun onDestroyView() {
        context?.let { DiagnosticsLog.add(it, "PLAYER_DESTROY_VIEW", "Oynatıcı ve WebView kaynakları serbest bırakılıyor") }
        exoPlayer?.release()
        exoPlayer = null
        playerView?.player = null
        mediaWebView?.apply { stopLoading(); loadUrl("about:blank"); removeAllViews(); destroy() }
        mediaWebView = null
        youtubePlayerView?.let {
            viewLifecycleOwner.lifecycle.removeObserver(it)
            it.release()
            (it.parent as? ViewGroup)?.removeView(it)
        }
        youtubePlayerView = null
        rootContainer = null
        playerView = null
        pipButton = null
        statusText = null
        statusDetailText = null
        statusProgress = null
        downloadOptionsSection = null
        downloadChoicesContainer = null
        videoTabButton = null
        audioTabButton = null
        folderButton = null
        retryOptionsButton = null
        youtubeOptions = null
        activeYouTubeWorkId = null
        pendingYouTubeChoiceLabel = null
        optionsButton = null
        favoriteButton = null
        youtubeFallbackButton = null
        metadataText = null
        super.onDestroyView()
    }
}