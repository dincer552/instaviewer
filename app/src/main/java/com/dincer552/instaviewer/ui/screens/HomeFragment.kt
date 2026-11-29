package com.dincer552.instaviewer.ui.screens

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.navigation.fragment.findNavController
import com.dincer552.instaviewer.R
import com.dincer552.instaviewer.util.LinkValidator
import com.dincer552.instaviewer.util.DiagnosticsLog

class HomeFragment : Fragment() {
    private var rootView: View? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = inflater.inflate(R.layout.fragment_home, container, false)
        rootView = view
        DiagnosticsLog.add(requireContext(), "HOME_SCREEN_READY", "Ana ekran oluşturuldu; open/paste/direct-download kontrolleri bağlandı")
        view.findViewById<Button>(R.id.open_button)?.setOnClickListener {
            DiagnosticsLog.add(requireContext(), "HOME_OPEN_BUTTON", "Kullanıcı bağlantıyı aç butonuna bastı")
            navigateFromInput()
        }
        view.findViewById<Button>(R.id.paste_button)?.setOnClickListener {
            DiagnosticsLog.add(requireContext(), "HOME_PASTE_BUTTON", "Kullanıcı panodan yapıştır butonuna bastı")
            pasteFromClipboard()
        }
        view.findViewById<Button>(R.id.direct_download_button)?.setOnClickListener {
            DiagnosticsLog.add(requireContext(), "HOME_DOWNLOAD_BUTTON", "Kullanıcı indirme butonuna bastı")
            navigateFromInput()
        }
        return view
    }

    private fun navigateFromInput() {
        val input = rootView?.findViewById<EditText>(R.id.link_input)?.text?.toString().orEmpty()
        val url = LinkValidator.normalizeUrl(input)
        DiagnosticsLog.add(requireContext(), "HOME_LINK_VALIDATE",
            "source=manual; accepted=${url != null}; ${url?.let(DiagnosticsLog::safeUrl) ?: LinkValidator.explainRejection(input)}")
        if (url != null) navigateToPlayer(url)
        else Toast.makeText(requireContext(), "Bağlantı açılamadı: " + LinkValidator.explainRejection(input), Toast.LENGTH_LONG).show()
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
            if (url != null) rootView?.findViewById<EditText>(R.id.link_input)?.setText(url)
            else Toast.makeText(requireContext(), "Panoda geçerli bağlantı yok: " + LinkValidator.explainRejection(text), Toast.LENGTH_LONG).show()
        } else Toast.makeText(requireContext(), "Pano boş.", Toast.LENGTH_SHORT).show()
    }

    private fun navigateToPlayer(url: String) {
        val normalizedUrl = LinkValidator.normalizeUrl(url)
        if (normalizedUrl == null) {
            DiagnosticsLog.add(requireContext(), "HOME_NAVIGATION_REJECTED", LinkValidator.explainRejection(url))
            return
        }
        try {
            DiagnosticsLog.add(requireContext(), "HOME_NAVIGATION_START", "Hedef medya ekranı; ${DiagnosticsLog.safeUrl(normalizedUrl)}")
            findNavController().navigate(R.id.action_navigation_home_to_player, Bundle().apply { putString("url", normalizedUrl) })
            DiagnosticsLog.add(requireContext(), "HOME_NAVIGATION_SUCCESS", "Medya ekranına geçiş komutu verildi")
        } catch (error: Exception) {
            DiagnosticsLog.add(requireContext(), "HOME_NAVIGATION_ERROR", "Medya ekranına geçiş başarısız", error)
            Toast.makeText(requireContext(), "Ekran açılamadı. Sistem loglarını kontrol et.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroyView() {
        rootView = null
        super.onDestroyView()
    }
}