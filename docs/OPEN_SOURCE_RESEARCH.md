# InstaViewer - Açık Kaynak Araştırma Raporu

**Tarih:** 11 Aralık 2026  
**Proje:** https://github.com/dincer552/instaviewer  
**Branch:** main  
**Platform:** Android / Kotlin  

---

## 1. İncelenen Projeler ve Lisanslar

| Proje | URL | Lisans | Ana Kullanım Alanı |
|-------|-----|--------|-------------------|
| **Seal** | https://github.com/JunkFood02/Seal | GPL-3.0 | yt-dlp GUI, format seçimi, indirme kuyruğu, SponsorBlock |
| **All Downloader** | https://github.com/anees-dahot/all-downloader | MIT | Çoklu platform indirici, yt-dlp entegrasyonu |
| **SnapNet** | https://github.com/hoodmoshla/SnapNet | GPL-3.0 | Seal çatalı; yerel-öncelikli yt-dlp indirici, QuickJS JS challenge çözücü |
| **NewPipe** | https://github.com/TeamNewPipe/NewPipe | GPL-3.0 | YouTube istemcisi, extractor mimarisi, playlist yönetimi |
| **graphql-kotlin-ytdlnis** | https://github.com/maromox/graphql-kotlin-ytdlnis | GPL-3.0 (YTDLnis çatalı) | yt-dlp tabanlı Android indirici (deniscerri/ytdlnis fork) |

> **Doğrulama notu (2026-12-11, canlı depo kontrolü):** all-downloader'ın README'si ve GitHub lisans etiketi **MIT**'tir. graphql-kotlin-ytdlnis bir GraphQL sunucusu değil, **deniscerri/ytdlnis (YTDLnis)** projesinin bir çatalıdır ve GPL-3.0 lisanslıdır; InstaViewer'ın `YtDlnisEngine` sınıfı zaten YTDLnis desenini model almıştır. NewPipe'ta SponsorBlock **yoktur** (uzun süredir açık feature request'tir); SponsorBlock desteği YTDLnis/Seal tarafında yt-dlp üzerinden gelmektedir.

---

## 2. Proje Bazlı Detaylı Analiz

### 2.1 Seal (JunkFood02/Seal) - **En Referans Alınacak Proje**

**Kaynak:** https://github.com/JunkFood02/Seal  
**Lisans:** GPL-3.0  
**Kotlin/Compose tabanlı modern yt-dlp GUI**

#### Öne Çıkan Sınıflar ve Mimari:
| Sınıf/Dosya | İşlev | InstaViewer Karşılığı |
|-------------|-------|----------------------|
| `Extractor.kt` | yt-dlp JSON çıktısını parse eden extractor | `YtDlnisEngine.inspect()` - **Geliştirilecek** |
| `FormatSelector.kt` | Format filtreleme, sıralama, best/MP3 mantığı | `YtDlnisEngine.Choice` - **Yeniden yazılacak** |
| `DownloadQueue.kt` | Room + WorkManager kuyruk yönetimi | `DownloadHistoryRepository` - **Eksik** |
| `DownloadWorker.kt` | Foreground worker, progress, resume, cancel | `YtDlnisDownloadWorker` - **Mevcut, geliştirilecek** |
| `SettingsRepository.kt` | DataStore ayarlar, motor kanalları | `SettingsFragment` - **Kısmi** |
| `SponsorBlock.kt` | SponsorBlock API entegrasyonu | **Yok** - P1 özelliği |
| `UpdateChecker.kt` | yt-dlp/FFmpeg güncelleme kanalları (stable/nightly) | `YtDlnisEngine.ensureUpToDate()` - **Mevcut, genişletilecek** |

#### Çalışma Yöntemleri:
1. **Format Analizi:** `yt-dlp -J --flat-playlist` JSON çıktısı → `Format` data class → filtreleme (height, vcodec, acodec, filesize, protocol)
2. **Kalite Seçimi:** Kullanıcı "Best", "1080p", "720p", "Audio Only" seçer → `formatSelector` string'i oluşturulur (`bestvideo[height<=1080]+bestaudio/best[height<=1080]`)
3. **İndirme Kuyruğu:** Room entity (`DownloadEntry`) + WorkManager (`DownloadWorker`) → `FOREGROUND_SERVICE_TYPE_DATA_SYNC`
4. **Resume:** yt-dlp `--continue` parametresi + Range header destekli sunucularda devam ettirme
5. **Motor Güncelleme:** GitHub Releases API → yt-dlp binary indirme → SHA256 doğrulama → `filesDir` altına yazma

#### Lisans ve Atıf:
- GPL-3.0 → InstaViewer zaten GPL-3.0
- Kod kopyalanırsa: "Based on Seal by JunkFood02" notu + kaynak dosya yolları

---

### 2.2 All Downloader (anees-dahot/all-downloader)

**Kaynak:** https://github.com/anees-dahot/all-downloader  
**Lisans:** GPL-3.0  

#### Öne Çıkan Özellikler:
| Özellik | Sınıf | Not |
|---------|-------|-----|
| Çoklu platform extractor | `ExtractorFactory`, `PlatformExtractor` | InstaViewer'da `PlatformAdapter` zaten var |
| Playlist desteği | `PlaylistExtractor` | **Yok** - P1 |
| Batch indirme | `BatchDownloadManager` | **Yok** - P1 |
| Aria2c entegrasyonu | `Aria2cDownloader` | Alternatif indirme motoru |

#### InstaViewer Farkı:
- All Downloader daha çok "tek tık indir" odaklı
- InstaViewer platform adapter mimarisi daha temiz

---

### 2.3 SnapNet (hoodmoshla/SnapNet)

**Kaynak:** https://github.com/hoodmoshla/SnapNet  
**Lisans:** GPL-3.0  

#### Mimari:
```
PlatformDetector → PlatformAdapter → VideoResolver → DownloadManager → WorkManager
```

#### Öne Çıkan Sınıflar:
| Sınıf | İşlev | InstaViewer Karşılığı |
|-------|-------|----------------------|
| `VideoSourceResolver` | Çoklu kaynak deneme (fallback) | `VideoSourceResolver` - **Benzer** |
| `DownloadDatabase` | Room: DownloadEntity, HistoryEntity | `DownloadDao`, `DownloadHistoryDao` - **Mevcut** |
| `DownloadWorker` | Progress, pause, resume, cancel | `YtDlnisDownloadWorker` - **Mevcut** |
| `MediaScanner` | MediaStore entegrasyonu | `YtDlnisDownloadWorker.publishToDownloads()` - **Mevcut** |

#### Eksiklikler (InstaViewer'da de ortak):
- Playlist video seçimi yok
- Altyazı indirme/gömme yok
- SponsorBlock yok

---

### 2.4 NewPipe (TeamNewPipe/NewPipe)

**Kaynak:** https://github.com/TeamNewPipe/NewPipe  
**Lisans:** GPL-3.0  
**En kapsamlı YouTube istemcisi**

#### Extractor Mimarisi (Çok Önemli):
```
Extractor (interface)
  ├── YouTubeExtractor
  ├── SoundCloudExtractor
  ├── BandcampExtractor
  ├── PeerTubeExtractor
  └── ...
```

Her extractor:
- `extractInfo(url)` → `StreamInfo` (format listesi, metadata)
- `extractPlaylist(url)` → `PlaylistInfo`
- `extractChannel(url)` → `ChannelInfo`

#### Format Sınıfı (NewPipe):
```kotlin
data class Format(
    val formatId: String,
    val mimeType: String,
    val quality: String,
    val height: Int?,
    val width: Int?,
    val bitrate: Long?,
    val fileSize: Long?,
    val hasVideo: Boolean,
    val hasAudio: Boolean,
    val codec: String?,
    val isDash: Boolean,
    val url: String?  // Direct stream URL (bazı platformlarda)
)
```

#### InstaViewer İçin Alınacaklar:
1. **Format data class** → `QualityOption` zaten var ama `fileSize`, `bitrate`, `codec` eksik
2. **Extractor interface** → `PlatformAdapter` benzer ama format listesi döndürmüyor
3. **Playlist/Channel extractor** → **Yok** - P1/P2
4. **SponsorBlock** → NewPipe'da **yok** (feature request aşamasında); SponsorBlock desteği YTDLnis ve Seal'de yt-dlp `--sponsorblock-*` bayrakları ile sağlanıyor

---

### 2.5 graphql-kotlin-ytdlnis (maromox/graphql-kotlin-ytdlnis)

**Kaynak:** https://github.com/maromox/graphql-kotlin-ytdlnis  
**Lisans:** GPL-3.0 — bu depo **deniscerri/ytdlnis (YTDLnis)** çatalıdır; GraphQL sunucusu değildir, tam bir Android uygulamasıdır.

#### InstaViewer İçin:
- `Format` data class şablonu olarak kullanılabilir
- GraphQL gerekmiyor ama data class yapısı faydalı

---

## 3. Konu Bazlı Karşılaştırma Tablosu

| Konu | Seal | All Downloader | SnapNet | NewPipe | InstaViewer (Mevcut) | Durum |
|------|------|----------------|---------|---------|---------------------|-------|
| **Extractor Mimarisi** | ✅ Tek `Extractor` sınıfı | ✅ Factory pattern | ✅ Adapter pattern | ✅ Interface + çoklu impl | ✅ `PlatformAdapter` interface | **İyi** |
| **Gerçek Format Analizi** | ✅ yt-dlp JSON parse | ✅ yt-dlp JSON parse | ✅ yt-dlp JSON parse | ✅ Kendi extractor'ları | ❌ Sadece "yt-dlp ile indir" butonu | **Eksik - P0** |
| **Kaliteye Göre Boyut** | ✅ `filesize_approx` | ✅ Varsa gösterir | ✅ Varsa gösterir | ✅ `fileSize` field | ❌ Gösterilmiyor | **Eksik - P0** |
| **İndirme Kuyruğu (Room)** | ✅ DownloadEntry + Flow | ✅ Room entity | ✅ Room entity | ✅ Room entity | ✅ `DownloadItem` + `DownloadDao` | **Mevcut** |
| **WorkManager Worker** | ✅ Foreground + progress | ✅ Foreground worker | ✅ Foreground worker | ✅ Foreground service | ✅ `YtDlnisDownloadWorker` | **Mevcut** |
| **Resume (devam ettirme)** | ✅ `--continue` | ❌ | ❌ | ✅ Partial | ❌ | **Eksik - P0** |
| **Paralel İndirme** | ❌ (sıralı) | ✅ Batch | ❌ | ❌ | ❌ | **Eksik - P1** |
| **Playlist Yönetimi** | ❌ | ✅ PlaylistExtractor | ❌ | ✅ PlaylistExtractor | ❌ | **Eksik - P1** |
| **Altyazı İndirme/Gömme** | ✅ `--write-subs` | ✅ | ❌ | ✅ | ❌ | **Eksik - P1** |
| **Thumbnail/Metadata** | ✅ yt-dlp `--embed-thumbnail` | ✅ | ✅ | ✅ | ❌ | **Eksik - P1** |
| **SponsorBlock** | ✅ API entegrasyonu | ❌ | ❌ | ✅ | ❌ | **Eksik - P1** |
| **Video Kesme/Bölme** | ❌ | ❌ | ❌ | ❌ | ❌ | **Eksik - P1** |
| **Wi-Fi Only Seçeneği** | ✅ Ayarlar | ✅ | ✅ Constraints | ✅ | ✅ `wifi_only` pref + Constraints | **Mevcut** |
| **Eşzamanlı Sınır** | ❌ | ❌ | ❌ | ❌ | ❌ | **Eksik - P1** |
| **Motor Güncelleme (Stable/Nightly)** | ✅ UpdateChecker | ❌ | ❌ | ✅ Auto-update | ✅ `ensureUpToDate()` (sadece stable) | **Kısmi - P2** |
| **Hata Analiz Ekranı** | ✅ Log viewer | ❌ | ❌ | ❌ | ✅ `DiagnosticsLog` + Settings | **İyi** |
| **FFmpeg Dönüştürme** | ✅ `--merge-output-format` | ✅ | ✅ | ✅ | ✅ `YtDlnisEngine.buildRequest()` | **Mevcut** |
| **İndirme Profilleri** | ✅ Format şablonları | ❌ | ❌ | ❌ | ❌ | **Eksik - P2** |
| **Paylaş Menüsü Entegrasyonu** | ✅ `MainActivity` intent-filter | ✅ | ✅ | ✅ | ✅ `MainActivity` + `HomeFragment.pasteFromClipboard()` | **Mevcut** |

---

## 4. InstaViewer Mevcut Durum Analizi

### 4.1 Çalışan Özellikler ✅

| Özellik | Sınıf/Dosya | Not |
|---------|-------------|-----|
| Platform tespiti ve adapter mimarisi | `PlatformAdapter`, `PlatformRegistry`, `PlatformDetector` | 11 platform destekleniyor |
| URL normalize/doğrulama | `LinkValidator` | Tracking parametreleri temizleniyor |
| Instagram Reel oynatma/indirme | `InstagramAdapter`, `InstagramDownloadWorker` | Resolver servisi üzerinden |
| YouTube oynatma (IFrame) | `PlayerFragment` + `YouTubePlayerView` | Privacy-enhanced mode |
| YouTube indirme (yt-dlp) | `YtDlnisEngine`, `YtDlnisDownloadWorker` | WorkManager foreground |
| X/Twitter indirme (yt-dlp) | `XTwitterAdapter` → `YtDlnisDownloadWorker` | HomeFragment'ta inline |
| Direct media indirme | `DirectMediaAdapter` + `DownloadWorker` | DownloadManager kullanıyor |
| İndirme geçmişi (Room) | `DownloadItem`, `DownloadDao`, `DownloadHistoryItem` | MediaStore entegrasyonu |
| İndirilenler ekranı | `DownloadsFragment` | Sıralama, silme, klasörde göster |
| Medya geçmişi | `MediaFragment`, `MediaContent` | Favori, silme |
| Ayarlar | `SettingsFragment` | Tema, kalite, ağ, loglama |
| Tanılama loglama | `DiagnosticsLog` | Dosyaya yazma, paylaşma, VM gönderme |
| yt-dlp güncelleme (stable) | `YtDlnisEngine.ensureUpToDate()` | Günlük kontrol |
| FFmpeg + libc++_shared | `build.gradle.kts` + `YtDlnisEngine.initialize()` | APK içine paketleniyor |
| GitHub Actions CI/CD | `.github/workflows/build-apk.yml` | İmzalı release APK |

### 4.2 Yarım Kalan / Eksik Özellikler ⚠️

| Özellik | Mevcut Durum | Eksiklik |
|---------|--------------|----------|
| **Gerçek format analizi** | Sadece "yt-dlp ile indir" butonu | yt-dlp JSON parse edilmiyor, format listesi yok |
| **Dosya boyutu tahmini** | `QualityOption.fileSize` null | yt-dlp `filesize_approx` kullanılmıyor |
| **Akıllı indirme kuyruğu** | WorkManager tag-based | Duplicate kontrolü, öncelik, sıralama yok |
| **İndirme iptal/retry** | Worker iptal var, retry yok | Exponential backoff, max retry yok |
| **Resume (devam ettirme)** | Yok | Range header / yt-dlp `--continue` kullanılmıyor |
| **Playlist desteği** | Yok | YouTube/Instagram playlist URL'leri parse edilmiyor |
| **Altyazı** | Yok | `--write-subs`, `--embed-subs` kullanılmıyor |
| **Thumbnail/Metadata gömme** | Yok | `--embed-thumbnail`, `--add-metadata` kullanılmıyor |
| **SponsorBlock** | Yok | Segment atlama yok |
| **Motor kanalları** | Sadece stable | Nightly kanalı, manuel sürüm seçimi yok |
| **İndirme profilleri** | Yok | Özel format şablonları yok |
| **Paralel indirme sınırı** | Yok | Aynı anda max N indirme yok |

### 4.3 Sadece UI Üzerinde Var (Backend Yok) 🎭

| UI Öğesi | Backend Durumu |
|----------|----------------|
| Kalite seçenekleri listesi (HomeFragment) | Sadece statik "YouTube · yt-dlp ile indir" - gerçek format yok |
| İndirme progress (PlayerFragment) | Sadece yt-dlp worker progress - DirectMedia/Instagram için DownloadManager progress ayrı |
| "En iyi kalite", "1080p", "MP3" butonları | Hardcoded `YtDlnisEngine.inspect()` - kaynak formatlarına göre filtrelenmiyor |

### 4.4 Tekrar Eden Kod / Birleştirilebilir Alanlar 🔄

| Alan | Mevcut Sınıflar | Birleştirme Önerisi |
|------|-----------------|---------------------|
| **İndirme motoru** | `DownloadEngine` (HTTP), `YtDlnisEngine` (yt-dlp), `InstagramDownloadWorker` (DownloadManager) | **Tek `DownloadRepository` + `DownloadWorker`** |
| **Kuyruk yönetimi** | `DownloadManagerImpl` (WorkManager), `DownloadsFragment` (DownloadManager query) | **Tek `DownloadQueue` (Room + WorkManager)** |
| **Progress bildirimi** | `DownloadEngine.DownloadListener`, `YtDlnisDownloadWorker.setProgress()`, `DownloadWorker` | **Unified `DownloadProgress` data class + Flow** |
| **MediaStore kayıt** | `YtDlnisDownloadWorker.publishToDownloads()`, `InstagramDownloadWorker` (DownloadManager yapıyor) | **Tek `MediaPublisher`** |
| **Hata yönetimi** | Her worker kendi `DiagnosticsLog` çağırıyor | **Tek `Diagnostics` repository + error codes** |

### 4.5 Ortak Motor Üzerinden Uygulanabilir Özellikler 🎯

| Özellik | Mevcut Yol | Ortak Motor İle |
|---------|------------|-----------------|
| YouTube indirme | `YtDlnisEngine` + `YtDlnisDownloadWorker` | `DownloadRepository.enqueue(platform=YOUTUBE, ...)` |
| X/Twitter indirme | `XTwitterAdapter` → `YtDlnisDownloadWorker` | Aynı worker, farklı extractor |
| Instagram indirme | `InstagramDownloadWorker` (DownloadManager) | `DownloadWorker` + `InstagramExtractor` |
| Direct media | `DownloadWorker` (DownloadEngine) | `DownloadWorker` + `DirectMediaExtractor` |
| TikTok, Vimeo, Reddit, vb. | Adapter'lar sadece metadata | Extractor → Format listesi → Tek worker |

### 4.6 Test Eksiklikleri 🧪

| Test Türü | Mevcut | Eksik |
|-----------|--------|-------|
| Unit test | `LinkValidatorTest`, `PlatformAdapterTest` | `YtDlnisEngine` format parse testleri yok |
| Repository test | Yok | `DownloadDao`, `DownloadHistoryDao` testleri yok |
| Worker test | Yok | `YtDlnisDownloadWorker`, `DownloadWorker` testleri yok |
| Extractor test | Yok | Gerçek URL'lerle format analizi testleri yok |
| MediaStore test | Yok | Dosya kaydetme/okuma testleri yok |
| Entegrasyon test | Yok | Uçtan uca indirme akışı testleri yok |

---

## 5. Önerilen Aksiyon Planı (Araştırma Sonucunda)

### Hemen Yapılacak (P0 - Bu Sprint):
1. **Format Analizi Motoru** - `YtDlnisEngine.inspect()` → gerçek yt-dlp JSON parse → `List<Format>` döndür
2. **Format Repository** - `FormatRepository` sınıfı: normalize, filtrele, sırala, "Best" hesapla
3. **Ortak İndirme Worker** - `YtDlnisDownloadWorker` → `UniversalDownloadWorker` (tüm platformlar)
4. **Download Queue (Room)** - `DownloadQueueEntity` + `DownloadQueueDao` + `DownloadQueueRepository`
5. **Resume Desteği** - yt-dlp `--continue` + HTTP Range header

### Kısa Vadede (P1 - 2-3 Sprint):
6. **Playlist Extractor** - YouTube/Instagram playlist → video listesi → seçim UI
7. **Altyazı İndirme/Gömme** - `--write-subs`, `--embed-subs`, `--sub-lang`
8. **Thumbnail/Metadata** - `--embed-thumbnail`, `--add-metadata`
9. **SponsorBlock** - API entegrasyonu, segment atlama
10. **Paralel İndirme Sınırı** - `maxConcurrentDownloads` ayarı + WorkManager constraints

### Uzun Vadede (P2 - Gelecek):
11. **Motor Kanalları** - Stable/Nightly/Auto, sürüm pinning, SHA256 doğrulama
12. **Hata Analiz Ekranı** - Hata kodu, çözüm önerileri, log paylaşım
13. **FFmpeg Profilleri** - Codec, bitrate, preset seçenekleri
14. **İndirme Profilleri** - Kullanıcı tanımlı format şablonları

---

## 6. Lisans ve Atıf Stratejisi

| Kaynak | Lisans | Kullanım Şekli | Atıf Yeri |
|--------|--------|----------------|-----------|
| Seal | GPL-3.0 | FormatSelector, DownloadQueue, UpdateChecker mantığı | `THIRD_PARTY_NOTICES.md`, kaynak dosya başlıkları |
| NewPipe | GPL-3.0 | Format data class yapısı, Extractor interface | `THIRD_PARTY_NOTICES.md` |
| SnapNet | GPL-3.0 | Room entity tasarımı, MediaStore entegrasyonu | `THIRD_PARTY_NOTICES.md` |
| yt-dlp | GPL-3.0 | Runtime (youtubedl-android wrapper) | Zaten bildiriliyor |
| FFmpeg | LGPL-2.1/GPL-2.0 | Runtime (youtubedl-android:ffmpeg) | Zaten bildiriliyor |

**Kural:** Kod doğrudan kopyalanmaz, **mantık ve tasarım** alınır. Marka, ikon, UI tasarımı kopyalanmaz.

---

## 7. Sonraki Aşama: FEATURE_ROADMAP.md ve IMPLEMENTATION_PLAN.md

Bu araştırma raporu, **AŞAMA 3 - ÖZELLİKLERİ TASARLA** ve **AŞAMA 4 - MİMARİYİ UYGULA** için temel oluşturur.
