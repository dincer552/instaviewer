package com.dincer552.instaviewer.ui.screens

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.dincer552.instaviewer.R
import com.dincer552.instaviewer.data.DatabaseProvider
import com.dincer552.instaviewer.data.MediaContent
import com.dincer552.instaviewer.util.DiagnosticsLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MediaFragment : Fragment() {
    private var list: LinearLayout? = null
    private var empty: TextView? = null
    private var count: TextView? = null
    private var items: List<MediaContent> = emptyList()
    private val density get() = resources.displayMetrics.density
    private fun Int.dp() = (this * density).toInt()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        DiagnosticsLog.add(context, "MEDIA_HISTORY_SCREEN_OPEN", "Medya geçmişi ekranı açıldı")
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(), 12.dp(), 14.dp(), 10.dp())
            setBackgroundColor(ContextCompat.getColor(context, R.color.colorBackground))
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val heading = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        heading.addView(TextView(context).apply {
            text = "Medya geçmişi"
            textSize = 19f
            setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD), Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
        })
        count = TextView(context).apply {
            textSize = 10f
            setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
            text = "Açtığın bağlantılar burada tutulur."
        }
        heading.addView(count)
        header.addView(heading, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(Button(context).apply {
            text = "Temizle"
            textSize = 11f
            setOnClickListener { confirmClearHistory() }
        })
        root.addView(header)

        val scroll = ScrollView(context)
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        empty = TextView(context).apply {
            text = "Henüz açılmış bağlantı yok. Ana sayfadan bir YouTube Shorts veya başka medya bağlantısı açtığında burada görünecek."
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
            setCompoundDrawablesWithIntrinsicBounds(null, ContextCompat.getDrawable(context, R.drawable.iv_empty_media), null, null)
            compoundDrawablePadding = 12.dp()
            setPadding(20.dp(), 48.dp(), 20.dp(), 48.dp())
        }
        body.addView(empty)
        list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        body.addView(list)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 8.dp() })
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            DatabaseProvider.getDatabase(requireContext()).mediaContentDao().getAllMedia().collectLatest {
                items = it
                render()
            }
        }
    }

    private fun render() {
        val target = list ?: return
        target.removeAllViews()
        count?.text = "${items.size} kayıt"
        empty?.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        items.sortedByDescending { it.timestamp }.forEach { item ->
            target.addView(createRow(item))
        }
    }

    private fun createRow(item: MediaContent): View {
        val context = requireContext()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12.dp(), 10.dp(), 12.dp(), 9.dp())
            background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(context, R.color.amoledPanel))
            setStroke(1.dp(), ContextCompat.getColor(context, R.color.divider))
                cornerRadius = 12.dp().toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 8.dp() }
        }
        card.addView(TextView(context).apply {
            text = item.title ?: "${item.platform} bağlantısı"
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
            maxLines = 1
        })
        card.addView(TextView(context).apply {
            text = item.url
            textSize = 10f
            setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
            maxLines = 2
            setPadding(0, 3.dp(), 0, 2.dp())
        })
        val date = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(item.timestamp))
        card.addView(TextView(context).apply {
            text = "${item.platform}  ·  $date" + if (item.isFavorite) "  ·  ♥ Favori" else ""
            textSize = 10f
            setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
        })
        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        actions.addView(Button(context).apply {
            text = "Aç"
            textSize = 11f
            setOnClickListener {
                try {
                    DiagnosticsLog.add(context, "MEDIA_HISTORY_OPEN", "id=${item.id}; ${DiagnosticsLog.safeUrl(item.url)}")
                    findNavController().navigate(R.id.player_fragment, Bundle().apply { putString("url", item.url) })
                } catch (error: Exception) {
                    DiagnosticsLog.add(context, "MEDIA_HISTORY_OPEN_ERROR", "id=${item.id}", error)
                    Toast.makeText(context, "Bağlantı açılamadı.", Toast.LENGTH_SHORT).show()
                }
            }
        })
        actions.addView(Button(context).apply {
            text = "Sil"
            textSize = 11f
            setOnClickListener { confirmDelete(item) }
        })
        card.addView(actions)
        return card
    }

    private fun confirmDelete(item: MediaContent) {
        val context = requireContext()
        val message = if (item.isFavorite) {
            "Bu kayıt favorilerde de bulunuyor. Silersen favorilerden de kaldırılacak."
        } else "Bu bağlantı medya geçmişinden silinecek."
        AlertDialog.Builder(context)
            .setTitle("Bağlantı silinsin mi?")
            .setMessage(message)
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Sil") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    runCatching { DatabaseProvider.getDatabase(context).mediaContentDao().deleteById(item.id) }
                        .onSuccess { DiagnosticsLog.add(context, "MEDIA_HISTORY_DELETE", "id=${item.id}; favorite=${item.isFavorite}") }
                        .onFailure { DiagnosticsLog.add(context, "MEDIA_HISTORY_DELETE_ERROR", "id=${item.id}", it) }
                }
            }.show()
    }

    private fun confirmClearHistory() {
        val context = requireContext()
        if (items.isEmpty()) {
            Toast.makeText(context, "Temizlenecek bağlantı yok.", Toast.LENGTH_SHORT).show()
            return
        }
        val historyCount = items.count { !it.isFavorite }
        AlertDialog.Builder(context)
            .setTitle("Medya geçmişi temizlensin mi?")
            .setMessage("$historyCount geçmiş kaydı silinecek. Favorilere eklediğin bağlantılar korunacak.")
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Geçmişi temizle") { _, _ ->
                viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                    runCatching {
                        DatabaseProvider.getDatabase(context).mediaContentDao().clearHistoryPreservingFavorites()
                    }.onSuccess { deleted ->
                        DiagnosticsLog.add(context, "MEDIA_HISTORY_CLEARED", "deleted=$deleted; favoritesPreserved=true")
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, "$deleted bağlantı temizlendi.", Toast.LENGTH_SHORT).show()
                        }
                    }.onFailure {
                        DiagnosticsLog.add(context, "MEDIA_HISTORY_CLEAR_ERROR", "Medya geçmişi temizlenemedi", it)
                    }
                }
            }.show()
    }

    override fun onDestroyView() {
        list = null
        empty = null
        count = null
        super.onDestroyView()
    }
}
