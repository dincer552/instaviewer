package com.dincer552.instaviewer.ui.screens

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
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

class FavoritesFragment : Fragment() {
    private var list: LinearLayout? = null
    private var empty: TextView? = null
    private var sortSpinner: Spinner? = null
    private var currentItems: List<MediaContent> = emptyList()
    private var sortMode = 0
    private val density get() = resources.displayMetrics.density
    private fun Int.dp() = (this * density).toInt()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        DiagnosticsLog.add(context, "FAVORITES_SCREEN_OPEN", "Favoriler ekranı açıldı")
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16.dp(), 12.dp(), 16.dp(), 12.dp())
            setBackgroundColor(ContextCompat.getColor(context, R.color.colorBackground))
        }
        root.addView(TextView(context).apply {
            text = "Favoriler"
            textSize = 22f
            setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD), Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
        })
        val sortRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(10.dp(), 4.dp(), 8.dp(), 4.dp())
            background = rounded(ContextCompat.getColor(context, R.color.amoledPanel))
        }
        sortRow.addView(TextView(context).apply {
            text = "Sırala:"
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
        })
        sortSpinner = Spinner(context).also { spinner ->
            spinner.adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item,
                listOf("Tarih · Yeni", "Tarih · Eski", "İsim · A–Z", "İsim · Z–A", "Boyut · Büyük", "Boyut · Küçük", "Platform · A–Z", "Platform · Z–A"))
            spinner.setSelection(sortMode, false)
            spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (sortMode != position) DiagnosticsLog.add(requireContext(), "FAVORITES_SORT_CHANGED", "sortMode=$position")
                    sortMode = position
                    render()
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
            }
        }
        sortRow.addView(sortSpinner, LinearLayout.LayoutParams(0, 46.dp(), 1f))
        root.addView(sortRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 10.dp() })
        val scroll = ScrollView(context)
        val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        empty = TextView(context).apply {
            text = "Henüz favori yok. Medya ekranındaki ♡ butonuna dokunarak içerik ekleyebilirsin."
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
            setCompoundDrawablesWithIntrinsicBounds(null, ContextCompat.getDrawable(context, R.drawable.iv_empty_favorites), null, null)
            compoundDrawablePadding = 12.dp()
            setPadding(16.dp(), 48.dp(), 16.dp(), 48.dp())
        }
        content.addView(empty)
        list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(list)
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 10.dp() })
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewLifecycleOwner.lifecycleScope.launch {
            DatabaseProvider.getDatabase(requireContext()).mediaContentDao().getFavorites().collectLatest {
                currentItems = it
                render()
            }
        }
    }

    private fun render() {
        val target = list ?: return
        val sorted = when (sortMode) {
            1 -> currentItems.sortedBy { it.timestamp }
            2 -> currentItems.sortedBy { (it.title ?: it.url).lowercase(Locale.ROOT) }
            3 -> currentItems.sortedByDescending { (it.title ?: it.url).lowercase(Locale.ROOT) }
            4 -> currentItems.sortedByDescending { it.fileSize }
            5 -> currentItems.sortedBy { it.fileSize }
            6 -> currentItems.sortedBy { it.platform.lowercase(Locale.ROOT) }
            7 -> currentItems.sortedByDescending { it.platform.lowercase(Locale.ROOT) }
            else -> currentItems.sortedByDescending { it.timestamp }
        }
        target.removeAllViews()
        empty?.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
        sorted.forEach { item -> target.addView(createRow(item)) }
    }

    private fun createRow(item: MediaContent): View {
        val context = requireContext()
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(), 12.dp(), 14.dp(), 10.dp())
            background = rounded(ContextCompat.getColor(context, R.color.amoledPanel), ContextCompat.getColor(context, R.color.divider))
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = 10.dp() }
        }
        card.addView(TextView(context).apply {
            text = item.title?.takeIf { it.isNotBlank() } ?: item.url
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(context, R.color.textPrimary))
            maxLines = 2
        })
        val date = runCatching { SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR")).format(Date(item.timestamp)) }.getOrDefault("Tarih yok")
        val size = if (item.fileSize > 0) formatBytes(item.fileSize) else "Boyut henüz bilinmiyor"
        card.addView(TextView(context).apply {
            text = "${item.platform}  ·  $date  ·  $size" + (item.author?.takeIf { it.isNotBlank() }?.let { "  ·  $it" } ?: "")
            textSize = 11f
            setTextColor(ContextCompat.getColor(context, R.color.textSecondary))
            setPadding(0, 7.dp(), 0, 4.dp())
            maxLines = 2
        })
        val actions = LinearLayout(context).apply { gravity = Gravity.END }
        actions.addView(action("Aç") {
            DiagnosticsLog.add(context, "FAVORITE_OPEN_REQUEST", "id=${item.id}; platform=${item.platform}; ${DiagnosticsLog.safeUrl(item.url)}")
            runCatching {
                findNavController().navigate(R.id.player_fragment, Bundle().apply { putString("url", item.url) })
                DiagnosticsLog.add(context, "FAVORITE_OPEN_SUCCESS", "id=${item.id}")
            }.onFailure {
                DiagnosticsLog.add(context, "FAVORITE_OPEN_ERROR", "id=${item.id}; favori açılamadı", it)
                Toast.makeText(context, "Bağlantı açılamadı.", Toast.LENGTH_SHORT).show()
            }
        })
        actions.addView(action("Favoriden çıkar", ContextCompat.getColor(context, R.color.colorError)) {
            DiagnosticsLog.add(context, "FAVORITE_REMOVE_REQUEST", "id=${item.id}; platform=${item.platform}")
            viewLifecycleOwner.lifecycleScope.launch(Dispatchers.IO) {
                runCatching { DatabaseProvider.getDatabase(context).mediaContentDao().setFavorite(item.id, false) }
                    .onSuccess { DiagnosticsLog.add(context, "FAVORITE_REMOVE_SUCCESS", "id=${item.id}") }
                    .onFailure { DiagnosticsLog.add(context, "FAVORITE_REMOVE_ERROR", "id=${item.id}", it) }
            }
        })
        card.addView(actions)
        return card
    }

    private fun action(label: String, color: Int = ContextCompat.getColor(requireContext(), R.color.colorSecondary), click: () -> Unit) =
        TextView(requireContext()).apply {
            text = label
            textSize = 11f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(color)
            setPadding(9.dp(), 9.dp(), 7.dp(), 6.dp())
            setOnClickListener { click() }
        }

    private fun rounded(color: Int, stroke: Int = color) = GradientDrawable().apply {
        setColor(color); cornerRadius = 14.dp().toFloat(); setStroke(1.dp(), stroke)
    }

    private fun formatBytes(bytes: Long): String = if (bytes < 1024) "$bytes B"
        else String.format(Locale("tr", "TR"), "%.1f MB", bytes / 1048576.0)

    override fun onDestroyView() {
        list = null; empty = null; sortSpinner = null
        super.onDestroyView()
    }
}