package com.dincer552.instaviewer

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.app.DownloadManager
import android.content.Context
import android.animation.ValueAnimator
import android.view.animation.LinearInterpolator
import android.view.Menu
import android.view.MenuItem
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.AppBarConfiguration
import androidx.navigation.ui.setupActionBarWithNavController
import androidx.navigation.ui.setupWithNavController
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.dincer552.instaviewer.util.LinkValidator
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {
    private lateinit var navController: NavController
    private lateinit var toolbar: Toolbar
    private lateinit var bottomNavigation: BottomNavigationView
    private val downloadStatusHandler = Handler(Looper.getMainLooper())
    private var downloadArrow: DownloadArrowDrawable? = null
    private val downloadStatusRunnable = object : Runnable {
        override fun run() {
            if (!lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
            updateDownloadNavigationIndicator()
            downloadStatusHandler.postDelayed(this, 850L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        DiagnosticsLog.installCrashHandler(this)
        DiagnosticsLog.add(this, "APP_START",
            "LinkViewer başlatıldı; appVersion=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}); Android ${android.os.Build.VERSION.RELEASE}; SDK ${android.os.Build.VERSION.SDK_INT}; ${DiagnosticsLog.networkSnapshot(this)}; ${DiagnosticsLog.permissionSnapshot(this)}")

        val navHost = supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHost.navController
        try {
            if (navController.currentDestination == null) navController.setGraph(R.navigation.nav_graph)
        } catch (e: Exception) {
            DiagnosticsLog.add(this, "NAV_GRAPH_ERROR", "Navigation graph kurulamadı", e)
            navController.setGraph(R.navigation.nav_graph)
        }

        val appBar = AppBarConfiguration(setOf(R.id.home_fragment, R.id.media_fragment, R.id.downloads_fragment, R.id.favorites_fragment, R.id.settings_fragment))
        toolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
        setupActionBarWithNavController(navController, appBar)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == MENU_DIAGNOSTICS) { showDiagnostics(); true } else false
        }
        toolbar.menu.add(Menu.NONE, MENU_DIAGNOSTICS, Menu.NONE, "Loglar")
            .setIcon(android.R.drawable.ic_menu_info_details)
            .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)

        bottomNavigation = findViewById(R.id.bottom_navigation)
        bottomNavigation.setupWithNavController(navController)
        downloadStatusHandler.post(downloadStatusRunnable)
        navController.addOnDestinationChangedListener { _, destination, _ ->
            DiagnosticsLog.add(this, "NAVIGATION", "Ekran: ${resources.getResourceEntryName(destination.id)}")
        }
        handleIntent(intent)
    }

    private fun updateDownloadNavigationIndicator() {
        val manager = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        var hasActiveDownload = false
        try {
            manager.query(DownloadManager.Query())?.use { cursor ->
                val titleCol = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val descCol = cursor.getColumnIndex(DownloadManager.COLUMN_DESCRIPTION)
                val statusCol = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                while (cursor.moveToNext()) {
                    val title = if (titleCol >= 0) cursor.getString(titleCol).orEmpty() else ""
                    val description = if (descCol >= 0) cursor.getString(descCol).orEmpty() else ""
                    val status = if (statusCol >= 0) cursor.getInt(statusCol) else DownloadManager.STATUS_FAILED
                    val isOurDownload = description.contains("LinkViewer", true) || title.startsWith("Instagram_", true)
                    if (isOurDownload && (status == DownloadManager.STATUS_PENDING ||
                                status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PAUSED)) {
                        hasActiveDownload = true
                        break
                    }
                }
            }
        } catch (e: Exception) {
            DiagnosticsLog.add(this, "DOWNLOAD_INDICATOR_ERROR", "İndirme durumu okunamadı", e)
        }

        val item = bottomNavigation.menu.findItem(R.id.downloads_fragment)
        if (hasActiveDownload) {
            if (downloadArrow == null) downloadArrow = DownloadArrowDrawable()
            item.icon = downloadArrow
            downloadArrow?.start()
        } else {
            downloadArrow?.stop()
            downloadArrow = null
            item.setIcon(R.drawable.ic_nav_downloads)
        }
    }

    override fun onResume() {
        super.onResume()
        downloadStatusHandler.removeCallbacks(downloadStatusRunnable)
        downloadStatusHandler.post(downloadStatusRunnable)
    }

    override fun onPause() {
        downloadStatusHandler.removeCallbacks(downloadStatusRunnable)
        downloadArrow?.stop()
        super.onPause()
    }

    override fun onDestroy() {
        downloadStatusHandler.removeCallbacks(downloadStatusRunnable)
        downloadArrow?.stop()
        downloadArrow = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        DiagnosticsLog.add(this, "NEW_INTENT", "Uygulamaya yeni bağlantı geldi; action=${intent.action}")
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val action = intent.action
        val data = intent.dataString
        when {
            action == Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val url = if (!text.isNullOrBlank()) LinkValidator.extractUrl(text) else null
                DiagnosticsLog.add(this, "SHARE_INTENT", "Paylaşım alındı; valid=${url != null}; ${url?.let(DiagnosticsLog::safeUrl) ?: text?.let(LinkValidator::explainRejection) ?: "Paylaşım metni boş"}")
                if (url != null) navigateToPlayer(url)
                else DiagnosticsLog.add(this, "SHARE_INTENT_REJECTED", text?.let(LinkValidator::explainRejection) ?: "EXTRA_TEXT bulunamadı")
            }
            action == Intent.ACTION_VIEW && data != null -> {
                val valid = LinkValidator.isValidLink(data)
                DiagnosticsLog.add(this, "VIEW_INTENT", "VIEW alındı; valid=$valid; ${if (valid) DiagnosticsLog.safeUrl(data) else LinkValidator.explainRejection(data)}")
                if (valid) navigateToPlayer(data)
                else DiagnosticsLog.add(this, "VIEW_INTENT_REJECTED", LinkValidator.explainRejection(data))
            }
            else -> DiagnosticsLog.add(this, "INTENT_IGNORED", "action=$action; dataPresent=${data != null}")
        }
    }

    private fun navigateToPlayer(url: String) {
        DiagnosticsLog.add(this, "NAVIGATE_PLAYER", "Medya ekranına geçiş: ${DiagnosticsLog.safeUrl(url)}")
        val bundle = Bundle().apply { putString("url", url) }
        val options = NavOptions.Builder().setLaunchSingleTop(true).setEnterAnim(android.R.anim.fade_in).setExitAnim(android.R.anim.fade_out).build()
        if (navController.currentDestination == null) navController.setGraph(R.navigation.nav_graph)
        try {
            if (navController.currentDestination?.id == R.id.home_fragment) navController.navigate(R.id.action_navigation_home_to_player, bundle, options)
            else navController.navigate(R.id.player_fragment, bundle, options)
            DiagnosticsLog.add(this, "NAVIGATE_PLAYER_OK", "Medya ekranına geçiş komutu verildi")
        } catch (e: Exception) {
            DiagnosticsLog.add(this, "NAVIGATE_PLAYER_ERROR", "Medya ekranına geçiş başarısız", e)
            try {
                navController.navigate(R.id.home_fragment)
                navController.navigate(R.id.player_fragment, bundle, options)
            } catch (fallback: Exception) {
                DiagnosticsLog.add(this, "NAVIGATE_FALLBACK_ERROR", "Yedek geçiş de başarısız", fallback)
            }
        }
    }

    private fun showDiagnostics() {
        DiagnosticsLog.add(this, "DIAGNOSTICS_VIEW_OPEN", "Toolbar log ekranı açıldı")
        val text = TextView(this).apply {
            this.text = DiagnosticsLog.read(this@MainActivity)
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(20, 12, 20, 12)
        }
        val scroll = ScrollView(this).apply { addView(text) }
        AlertDialog.Builder(this).setTitle("Tanılama kayıtları").setView(scroll)
            .setPositiveButton("Paylaş / gönder") { _, _ ->
                DiagnosticsLog.add(this, "LOG_EXPORT", "Toolbar üzerinden log paylaşımı başlatıldı")
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "LinkViewer tanılama logları")
                    putExtra(Intent.EXTRA_TEXT, DiagnosticsLog.read(this@MainActivity))
                }
                startActivity(Intent.createChooser(send, "Logları gönder"))
            }
            .setNeutralButton("Temizle") { _, _ ->
                DiagnosticsLog.clear(this)
            }
            .setNegativeButton("Kapat", null).show()
    }

    override fun onSupportNavigateUp(): Boolean = navController.navigateUp() || super.onSupportNavigateUp()

    companion object { private const val MENU_DIAGNOSTICS = 9001 }
}

private class DownloadArrowDrawable : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(65, 220, 125)
        style = Paint.Style.STROKE
        strokeWidth = 3.2f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var offset = 0f
    private var animator: ValueAnimator? = null

    override fun draw(canvas: Canvas) {
        val b = bounds
        val cx = b.exactCenterX()
        val cy = b.exactCenterY() + offset
        val scale = minOf(b.width(), b.height()).coerceAtMost(28).toFloat() / 28f
        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)
        val shaft = Path().apply { moveTo(0f, -10f); lineTo(0f, 8f) }
        val head = Path().apply { moveTo(-7f, 1f); lineTo(0f, 9f); lineTo(7f, 1f) }
        canvas.drawPath(shaft, paint)
        canvas.drawPath(head, paint)
        canvas.restore()
    }

    fun start() {
        if (animator?.isRunning == true) return
        animator = ValueAnimator.ofFloat(-3.5f, 3.5f).apply {
            duration = 430L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = LinearInterpolator()
            addUpdateListener {
                offset = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    fun stop() {
        animator?.cancel()
        animator = null
        offset = 0f
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) { paint.colorFilter = colorFilter; invalidateSelf() }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
