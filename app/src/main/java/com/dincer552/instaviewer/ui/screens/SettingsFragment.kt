package com.dincer552.instaviewer.ui.screens

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.dincer552.instaviewer.R
import androidx.fragment.app.Fragment
import com.dincer552.instaviewer.util.DiagnosticsLog
import com.dincer552.instaviewer.util.VmLogSender
import com.dincer552.instaviewer.downloader.YtDlnisEngine

class SettingsFragment : Fragment() {
    private val prefs by lazy { requireContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private val density get() = resources.displayMetrics.density
    private fun Int.dp() = (this * density).toInt()
    private var content: LinearLayout? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val scroll = ScrollView(context).apply { setBackgroundColor(ContextCompat.getColor(context, R.color.colorBackground)) }
        content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp(), 14.dp(), 16.dp(), 28.dp())
        }
        scroll.addView(content)
        content?.addView(TextView(context).apply {
            text = "Ayarlar"; textSize = 20f; setTextColor(ContextCompat.getColor(requireContext(), R.color.textPrimary)); setTypeface(typeface, Typeface.BOLD)
        })
        section("İNDİRME")
        choice("İndirme kalitesi", "download_quality", listOf("Otomatik", "Standart", "Yüksek"),
            "Kaynak destekliyorsa tercih edilen kalite kullanılır.")
        toggle("Yalnızca Wi-Fi", "wifi_only", false, "Mobil veri kullanıldığında indirmeleri engeller.")
        toggle("Dolaşımda indirme", "allow_roaming", false, "Yurt dışı veya operatör dolaşımında indirmeye izin ver.")
        section("GÖRÜNÜM")
        choice("Tema", "theme", listOf("Sistem", "Koyu", "Açık"), "Tema tercihi uygulama yeniden açıldığında da korunur.")
        section("OYNATMA")
        toggle("Otomatik oynatma", "auto_play", true, "Medya açıldığında oynatmayı otomatik başlat.")
        toggle("Oynatma kontrollerini göster", "show_controls", true, "Video kontrollerini görünür tut.")
        section("GENEL")
        toggle("İndirme bildirimleri", "download_notifications", true, "İndirme tamamlandığında Android bildirimi göster.")
        row("yt-dlp sürümünü güncelle", "YouTube indirme motorunun kararlı sürümünü denetle ve güncelle.") {
            val appContext = requireContext()
            Toast.makeText(appContext, "yt-dlp güncelleniyor…", Toast.LENGTH_SHORT).show()
            viewLifecycleOwner.lifecycleScope.launch {
                runCatching {
                    YtDlnisEngine.updateNow(appContext)
                }.onSuccess { result ->
                    if (isAdded) Toast.makeText(appContext, result, Toast.LENGTH_LONG).show()
                }.onFailure { error ->
                    DiagnosticsLog.add(appContext, "YOUTUBE_YTDLP_MANUAL_UPDATE_FAILED", "Manuel güncelleme başarısız", error)
                    if (isAdded) Toast.makeText(appContext, "Güncelleme başarısız: ${error.message ?: "bilinmeyen hata"}", Toast.LENGTH_LONG).show()
                }
            }
        }
        diagnosticsSection()
        licenseSection()
        row("Ayarları sıfırla", "Tüm tercihler varsayılan değerlere döner.") {
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("Ayarları sıfırlansın mı?")
                .setMessage("Tema, kalite ve ağ tercihleri varsayılan değerlere döner.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Sıfırla") { _, _ ->
                    prefs.edit().clear().apply()
                    DiagnosticsLog.add(requireContext(), "SETTINGS_RESET", "Tüm uygulama tercihleri varsayılan değerlere döndürüldü")
                    applyTheme("Sistem")
                    content?.removeAllViews()
                    rebuild()
                }.show()
        }
        return scroll
    }

    private fun rebuild() {
        val parent = content ?: return
        parent.addView(TextView(requireContext()).apply {
            text = "Ayarlar"; textSize = 20f; setTextColor(ContextCompat.getColor(requireContext(), R.color.textPrimary)); setTypeface(typeface, Typeface.BOLD)
        })
        section("İNDİRME")
        choice("İndirme kalitesi", "download_quality", listOf("Otomatik", "Standart", "Yüksek"), "Kaynak destekliyorsa tercih edilen kalite kullanılır.")
        toggle("Yalnızca Wi-Fi", "wifi_only", false, "Mobil veri kullanıldığında indirmeleri engeller.")
        toggle("Dolaşımda indirme", "allow_roaming", false, "Dolaşımda indirmeye izin ver.")
        section("GÖRÜNÜM")
        choice("Tema", "theme", listOf("Sistem", "Koyu", "Açık"), "Tema tercihi kalıcıdır.")
        section("OYNATMA")
        toggle("Otomatik oynatma", "auto_play", true, "Medya açıldığında oynatmayı otomatik başlat.")
        toggle("Oynatma kontrollerini göster", "show_controls", true, "Video kontrollerini görünür tut.")
        section("GENEL")
        toggle("İndirme bildirimleri", "download_notifications", true, "İndirme tamamlandığında bildirim göster.")
        diagnosticsSection()
        licenseSection()
        row("Ayarları sıfırla", "Tercihleri varsayılana döndür.") {
            prefs.edit().clear().apply()
            DiagnosticsLog.add(requireContext(), "SETTINGS_RESET", "Tüm uygulama tercihleri varsayılan değerlere döndürüldü")
            applyTheme("Sistem"); parent.removeAllViews(); rebuild()
        }
    }

    private fun section(title: String) {
        content?.addView(TextView(requireContext()).apply {
            text = title; textSize = 11f; setTextColor(ContextCompat.getColor(requireContext(), R.color.colorSecondary))
            setTypeface(typeface, Typeface.BOLD); setPadding(2.dp(), 20.dp(), 2.dp(), 7.dp())
        })
    }

    private fun choice(title: String, key: String, options: List<String>, subtitle: String) {
        val current = prefs.getString(key, options.first()) ?: options.first()
        row(title, "$subtitle\nSeçili: $current") {
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(title).setSingleChoiceItems(options.toTypedArray(), options.indexOf(current).coerceAtLeast(0)) { dialog, which ->
                    val selected = options[which]
                    prefs.edit().putString(key, selected).apply()
                    DiagnosticsLog.add(requireContext(), "SETTING_CHANGED", "$key=$selected")
                    dialog.dismiss()
                    if (key == "theme") applyTheme(selected)
                    content?.removeAllViews(); rebuild()
                }.setNegativeButton("Kapat", null).show()
        }
    }

    private fun toggle(title: String, key: String, default: Boolean, subtitle: String) {
        val context = requireContext()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(13.dp(), 10.dp(), 10.dp(), 10.dp())
            background = GradientDrawable().apply { setColor(ContextCompat.getColor(requireContext(), R.color.amoledPanel)); setStroke(1.dp(), ContextCompat.getColor(requireContext(), R.color.divider)); cornerRadius = 16.dp().toFloat() }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8.dp() }
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply { text = title; textSize = 13f; setTextColor(ContextCompat.getColor(requireContext(), R.color.textPrimary)); setTypeface(typeface, Typeface.BOLD) })
        texts.addView(TextView(context).apply { text = subtitle; textSize = 11f; setTextColor(ContextCompat.getColor(requireContext(), R.color.textSecondary)); setPadding(0, 3.dp(), 0, 0) })
        card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(Switch(context).apply {
            isChecked = prefs.getBoolean(key, default)
            setOnCheckedChangeListener { _, checked ->
                val previous = !checked
                prefs.edit().putBoolean(key, checked).apply()
                DiagnosticsLog.add(context, "SETTING_CHANGED", "$key=$checked (previous=$previous)")
            }
        })
        content?.addView(card)
    }

    private fun row(title: String, subtitle: String, action: () -> Unit) {
        val card = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL; setPadding(13.dp(), 11.dp(), 13.dp(), 11.dp())
            background = GradientDrawable().apply { setColor(ContextCompat.getColor(requireContext(), R.color.amoledPanel)); setStroke(1.dp(), ContextCompat.getColor(requireContext(), R.color.divider)); cornerRadius = 16.dp().toFloat() }
            isClickable = true; isFocusable = true
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8.dp() }
            setOnClickListener { action() }
        }
        card.addView(TextView(requireContext()).apply { text = title; textSize = 13f; setTextColor(ContextCompat.getColor(requireContext(), R.color.textPrimary)); setTypeface(typeface, Typeface.BOLD) })
        card.addView(TextView(requireContext()).apply { text = subtitle; textSize = 11f; setTextColor(ContextCompat.getColor(requireContext(), R.color.textSecondary)); setPadding(0, 3.dp(), 0, 0) })
        content?.addView(card)
    }

    private fun licenseSection() {
        section("LİSANSLAR")
        row("GPL-3.0 lisansı", "Açık kaynak lisansının tam metnini ve garanti bildirimini görüntüle.") {
            val text = runCatching {
                requireContext().assets.open("licenses/GPL-3.0.txt").bufferedReader().use { it.readText() }
            }.getOrElse { "GPL-3.0 lisans metni okunamadı: ${it.message}" }
            val licenseText = TextView(requireContext()).apply {
                this.text = "InstaViewer GPL-3.0-only lisansı altında dağıtılır. Bu yazılım herhangi bir garanti olmaksızın sunulur. Lisans koşulları ve haklarınız aşağıdadır.\n\n" + text
                textSize = 11f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.textPrimary))
                setTextIsSelectable(true)
                setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
            }
            val scroll = ScrollView(requireContext()).apply { addView(licenseText) }
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("GNU GPL v3.0")
                .setView(scroll)
                .setPositiveButton("Kapat", null)
                .show()
            DiagnosticsLog.add(requireContext(), "GPL_LICENSE_VIEWED", "GPL-3.0 tam lisans metni görüntülendi")
        }
        row("Üçüncü taraf bileşenler", "yt-dlp, youtubedl-android ve FFmpeg lisans ve kaynak bilgileri.") {
            val message = "yt-dlp Android wrapper 0.18.1 ve FFmpeg runtime\nGPL-3.0\n\nKaynak: https://github.com/yausername/youtubedl-android\nYTDLnis referansı: https://github.com/deniscerri/ytdlnis\n\nTam bildirimler: GitHub deposundaki THIRD_PARTY_NOTICES.md"
            androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("Açık kaynak bileşenleri")
                .setMessage(message)
                .setPositiveButton("Kapat", null)
                .show()
        }
    }
    private fun diagnosticsSection() {
        section("SİSTEM TANILAMA")
        val context = requireContext()
        val enabled = DiagnosticsLog.isEnabled(context)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(13.dp(), 10.dp(), 10.dp(), 10.dp())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(requireContext(), R.color.amoledPanel)); setStroke(1.dp(), ContextCompat.getColor(requireContext(), R.color.divider)); cornerRadius = 16.dp().toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8.dp() }
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply {
            text = "Ayrıntılı sistem loglarını kaydet"
            textSize = 13f; setTextColor(ContextCompat.getColor(requireContext(), R.color.textPrimary)); setTypeface(typeface, Typeface.BOLD)
        })
        texts.addView(TextView(context).apply {
            text = "Link açma, ağ, oynatma, indirme, izin ve ayar hatalarını kaydeder."
            textSize = 11f; setTextColor(ContextCompat.getColor(requireContext(), R.color.textSecondary)); setPadding(0, 3.dp(), 0, 0)
        })
        card.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(Switch(context).apply {
            isChecked = enabled
            setOnCheckedChangeListener { _, checked ->
                DiagnosticsLog.setEnabled(context, checked)
                if (checked) DiagnosticsLog.add(context, "DIAGNOSTICS", "Ayrıntılı log kaydı açıldı")
                Toast.makeText(context, if (checked) "Sistem logları kaydedilecek." else "Sistem log kaydı kapatıldı.", Toast.LENGTH_SHORT).show()
            }
        })
        content?.addView(card)
        row("Sistem loglarını görüntüle", "Olayları, hata nedenlerini ve teknik ayrıntıları incele.") {
            DiagnosticsLog.add(context, "LOG_VIEW_OPEN", "Ayarlar içinden sistem log görüntüleyicisi açıldı")
            val logText = TextView(context).apply {
                text = DiagnosticsLog.read(context); textSize = 11f
                setTextIsSelectable(true); setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
            }
            val scroll = ScrollView(context).apply { addView(logText) }
            androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle("Sistem logları").setView(scroll)
                .setPositiveButton("Paylaş") { _, _ -> shareDiagnostics() }
                .setNeutralButton("Temizle") { _, _ ->
                    DiagnosticsLog.clear(context)
                    Toast.makeText(context, "Sistem logları temizlendi.", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Kapat", null).show()
        }
        row("VM'ye log gönder", "Sistem kayıtlarını doğrudan merkezi VM'ye yükle.") {
            DiagnosticsLog.add(context, "LOG_SEND_START", "Kullanıcı VM'ye log gönderme işlemini başlattı")
            Toast.makeText(context, "Loglar VM'ye gönderiliyor…", Toast.LENGTH_SHORT).show()
            VmLogSender.send(context, "instaviewer", DiagnosticsLog.read(context)) { result ->
                result.onSuccess { count ->
                    DiagnosticsLog.add(context, "LOG_SEND_SUCCESS", "VM'ye $count olay gönderildi")
                    Toast.makeText(context, "Loglar VM'ye gönderildi ($count olay).", Toast.LENGTH_LONG).show()
                }.onFailure { error ->
                    DiagnosticsLog.add(context, "LOG_SEND_ERROR", "VM'ye log gönderilemedi", error)
                    Toast.makeText(context, "Log gönderilemedi: ${error.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
        row("Logları dışa aktar", "Log dosyasını e-posta veya dosya paylaşımıyla gönder.") { shareDiagnostics() }
        row("Logları temizle", "Uygulama içindeki eski tanılama kayıtlarını sil.") {
            androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle("Loglar temizlensin mi?")
                .setMessage("Tanılama geçmişi silinecek. Bu işlem geri alınamaz.")
                .setNegativeButton("Vazgeç", null)
                .setPositiveButton("Temizle") { _, _ ->
                    DiagnosticsLog.clear(context)
                    Toast.makeText(context, "Sistem logları temizlendi.", Toast.LENGTH_SHORT).show()
                }.show()
        }
    }

    private fun shareDiagnostics() {
        val context = requireContext()
        DiagnosticsLog.add(context, "LOG_EXPORT", "Ayarlar içinden tanılama kayıtları paylaşılmak üzere dışa aktarılıyor")
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_SUBJECT, "LinkViewer sistem tanılama logları")
            putExtra(android.content.Intent.EXTRA_TEXT, DiagnosticsLog.read(context))
        }
        startActivity(android.content.Intent.createChooser(send, "Sistem loglarını paylaş"))
    }

    private fun applyTheme(theme: String) {
        val mode = when (theme) {
            "Açık" -> AppCompatDelegate.MODE_NIGHT_NO
            "Koyu" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
        DiagnosticsLog.add(requireContext(), "THEME_CHANGED", "theme=$theme")
    }

    override fun onResume() {
        super.onResume()
        if (isAdded) {
            val theme = prefs.getString("theme", "Sistem") ?: "Sistem"
            applyTheme(theme)
            DiagnosticsLog.add(requireContext(), "SETTINGS_SNAPSHOT",
                "theme=$theme; quality=${prefs.getString("download_quality", "Otomatik")}; wifiOnly=${prefs.getBoolean("wifi_only", false)}; allowRoaming=${prefs.getBoolean("allow_roaming", false)}; autoPlay=${prefs.getBoolean("auto_play", true)}; showControls=${prefs.getBoolean("show_controls", true)}; downloadNotifications=${prefs.getBoolean("download_notifications", true)}; diagnostics=${DiagnosticsLog.isEnabled(requireContext())}; ${DiagnosticsLog.networkSnapshot(requireContext())}; ${DiagnosticsLog.permissionSnapshot(requireContext())}")
        }
    }

    companion object { const val PREFS = "instaviewer_settings" }
}