# InstaViewer Mimari Analizi (Aşama 1)

Analiz tarihi: 2026-12-11 · Ortam: Termux (telefon), repo: `~/instaviewer`, dal: `main`
Durum: Yerel kopya `origin/main` ile senkron + 4 commit edilmemiş dosya (korundu:
`YtDlnisDownloadWorker.kt`, `PlatformAdapters.kt`, `HomeFragment.kt`, `DiagnosticsLog.kt` —
X platform desteği, platform bazlı bildirim kanalları, X durum paneli).

## 1. Sistem haritası

| Sistem | Dosya(lar) | Durum |
|---|---|---|
| PlatformAdapter / Registry | `platform/adapter/PlatformAdapter.kt`, `PlatformAdapters.kt`, `PlatformRegistry.kt` | ÇALIŞIYOR: 11 adaptör (YouTube, Instagram, TikTok, Facebook, X, Vimeo, Dailymotion, Reddit, Twitch, Pinterest, DirectMedia) |
| VideoSourceResolver | `platform/adapter/VideoSourceResolver.kt` | ÇALIŞIYOR: detect + resolve orkestrasyonu |
| yt-dlp motoru | `downloader/YtDlnisEngine.kt` | ÇALIŞIYOR: init, libc++_shared kurulumu, günlük stabil kanal güncellemesi, `inspect()`, `buildRequest()` |
| Arka plan indirme | `downloader/YtDlnisDownloadWorker.kt` | ÇALIŞIYOR: foreground dataSync, progress, iptal (bildirim), MediaStore yayını |
| Eski HTTP motoru | `downloader/DownloadEngine.kt`, `DownloadWorker.kt`, `DownloadManagerImpl.kt` | ÖLÜ KOD: hiçbir ekran/worker tarafından çağrılmıyor (grep doğrulandı) |
| Instagram indirme | `downloader/InstagramDownloadWorker.kt` + uzak resolver servisi | ÇALIŞIYOR (sunucu bağımlı) |
| MediaStore | `YtDlnisDownloadWorker.publishToDownloads()` | ÇALIŞIYOR: Downloads/InstaViewer |
| İndirilenler ekranı | `ui/screens/DownloadsFragment.kt` | ÇALIŞIYOR: DownloadManager + MediaStore + durdurulmuş kayıtlar; sıralama, sil, oynat, klasörde göster |
| Room veri katmanı | `data/AppDatabase.kt` (v3), `DownloadDao`, `DownloadItem`, `DownloadHistoryRepository` | YARIM: Şema mevcut ancak **yt-dlp worker'ı Room'a hiç yazmıyor**; `download_history` tablosu boş kalıyor |
| HomeFragment | `ui/screens/HomeFragment.kt` | ÇALIŞIYOR: analiz, kalite seçimi, X hızlı indirme akışı |
| PlayerFragment | `ui/screens/PlayerFragment.kt` | ÇALIŞIYOR: YouTube yt-dlp kalite seçici (video/ses sekmeleri) |
| Paylaş menüsü | `MainActivity.handleIntent()` + Manifest ACTION_SEND/VIEW | ÇALIŞIYOR: paylaş ve VIEW intent'leri PlayerFragment'a yönleniyor |
| CI/Release | `.github/workflows/build-apk.yml` | ÇALIŞIYOR: test + assembleDebug/Release + uzak imzalama servisi + katalog kontrolü |
| Tanılama | `util/DiagnosticsLog.kt` | ÇALIŞIYOR: döndürülmüş dosya, secret redaction, crash handler |

## 2. Bulgular

### Gerçekten çalışan özellikler
- X/Twitter → yt-dlp hattı (analiz → kalite satırına dokunma → indirme → canlı iki satır durum → MediaStore).
- YouTube → PlayerFragment kalite seçici → yt-dlp WorkManager hattı.
- Instagram → uzak resolver + DownloadManager (sunucu sağlıksa).
- TikTok/Vimeo/Dailymotion/Reddit/Pinterest → doğrudan URL çözümleme.
- Facebook/Twitch → yalnız resmî uygulamaya yönlendirme (bilinçli karar).
- Motor güncellemesi: youtubedl-android üzerinden günlük STABLE kontrolü.

### Yarım kalmış özellikler
1. **Room geçmişi**: `DownloadItem`/`DownloadHistoryItem` şemaları var, DAO/repository hazır; ancak yt-dlp ve Instagram worker'ları hiç kayıt eklemiyor. Geçmiş yalnızca MediaStore sorgusundan mümkün.
2. **Gerçek format analizi**: `YtDlnisEngine.inspect()` yalnızca yükseklik (`it.height`) listeliyor; `filesize`, `filesize_approx`, `fps`, `vcodec/acodec`, `ext` bilgileri atılıyor → kalite seçeneklerinde dosya boyutu gösterilemiyor.
3. **Duplicate kontrol**: aynı URL + format için tekrar kuyruğa alma engellenmiyor.
4. **İptal/yeniden dene**: yt-dlp indirmeleri İndirilenler listesinde "Yeniden Dene" aksiyonuna sahip değil (yalnızca bildirimden iptal).
5. **Sadece UI'da görünen özellik**: `DownloadHistoryDao` (tamamen boş akış), `DownloadDao.getActiveDownloads` (kullanılmıyor).

### Tekrar eden kod
- `mimeTypeFor()` (worker) ↔ `DownloadsFragment.formatBytes` benzeri yardımcılar farklı ekranlarda kopyalanmış (kabul edilebilir düzey; worker ↔ fragment ayrımı korunmalı).
- Platform bazlı bildirim kanalı mantığı worker içinde `when` ile — yeni platform eklendiğinde büyüyecek; PlatformRegistry'den türetilebilir.

### Test eksikleri
- Mevcut unit testler: `LinkValidatorTest`, `PlatformAdapterTest`, `DirectMediaProbeTest`, `PlatformMetadataResolverTest`, `TwitchEmbedResolverTest`.
- **Yok**: format seçim/normalizasyon testleri, Room DAO testleri, worker veri sözleşmesi testleri.
- **Aşama 4 sonrası**: `FormatRepositoryTest` ve `DownloadErrorsTest` eklendi; Room DAO/worker entegrasyon testleri sonraki sprint kapsamında.
## 3. Karar: ikinci sistem kurulmayacak
Kullanıcının kuralı gereği yeni bir "DownloadQueueManager" yazmak yerine:
- `YtDlnisEngine` → gerçek format analizi (P0.1, P0.2)
- `YtDlnisDownloadWorker` → Room geçmişi + hata kodları (P0.7)
- `DownloadDao` + `DownloadHistoryRepository` → duplicate kontrol ve geçmiş (P0.3)
- `MainActivity` → paylaş menüsü zaten var; Home'a ön-doldurma eklenecek (P0.6)
kullanılacak. Eski `DownloadEngine`/`DownloadWorker`/`DownloadManagerImpl` bu değişiklikte silinmedi (kural 5: çalışan/olmayan kod silmeme — ayrı temizlik PR'inde değerlendirilecek).

## 4. Aşama 4 sonrası güncelleme (feature/download-foundation dalı)
- `FormatRepository` (yeni, saf Kotlin): yt-dlp format normalizasyonu, boyut tahmini, `formatSize()`.
- `YtDlnisEngine.inspect()` artık gerçek format analizi yapıyor (height, fps, codec, filesize).
- `DownloadErrors` (yeni, saf Kotlin): hata kodu sınıflandırma + Türkçe mesaj.
- `YtDlnisDownloadWorker` Room kuyruğuna yazıyor (`downloads` + `download_history`).
- `DownloadDao.countActiveByUrl` ile duplicate kontrol (PlayerFragment + HomeFragment).
- PlayerFragment kalite satırlarında çözünürlük + `~45 MB (tahmini)` / `boyut bilinmiyor` gösterimi.
- Room şeması v3 olarak korundu; migration gerekmedi.

