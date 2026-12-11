# InstaViewer - Ozellik Yol Haritasi (Feature Roadmap)

**Tarih:** 11 Aralik 2026  
**Proje:** https://github.com/dincer552/instaviewer  
**Branch:** main  

---

## Oncelik Seviyeleri

| Seviye | Aciklama | Sure | Hedef |
|--------|----------|------|-------|
| **P0 - Kritik** | Temel indirme altyapisi, format analizi, kuyruk, resume | 1-2 Sprint | Calisan, production-ready indirme motoru |
| **P1 - Onemli** | Playlist, altyazi, metadata, SponsorBlock, paralel sinir | 3-5 Sprint | Rekabetci ozellik seti |
| **P2 - Gelismis** | Motor kanallari, hata analizi, FFmpeg profilleri, ozel sablonlar | 6+ Sprint | Power-user araclari |

---

## P0 - Oncelikli Ozellikler (Bu Sprint)

### P0.1 Gercek Format Analizi
**Aciklama:** yt-dlp JSON ciktisini parse ederek gercek video/ses formatlarini listele.

| Alt Gorev | Durum | Not |
|-----------|-------|-----|
| Format data class tasarlama (NewPipe/Seal sablonu) | TAMAM | | width, height, bitrate, fileSize, codec, hasVideo, hasAudio, protocol |
| YtDlnisEngine.inspect() - List<Format> donusu | TAMAM | | yt-dlp -J --no-playlist JSON parse |
| Format filtreleme: sadece video+audio, sadece audio, DASH/non-DASH | TAMAM | | vcodec != none, acodec != none |
| Best secenegi hesaplama: en yuksek kalite video+en iyi audio | TAMAM | | bestvideo+bestaudio/best |
| MP3 secenegi: kaynakta audio varsa ve FFmpeg varsa aktif | TAMAM | | --extract-audio --audio-format mp3 |
| UI: HomeFragment/PlayerFragment'ta format listesi render | TAMAM | | Cozunurluk + boyut + codec gosterimi |

**Kaynak:** Seal Extractor.kt, FormatSelector.kt  
**InstaViewer Siniflari:** YtDlnisEngine, QualityOption (genisletilecek), HomeFragment, PlayerFragment  
**Bagimlilik:** youtubedl-android:0.18.1 (mevcut)  
**Test:** Unit test - mock yt-dlp JSON - Format listesi dogrulama

---

### P0.2 Kaliteye Gore Yaklasik Dosya Boyutu
**Aciklama:** Her format seceneginde tahmini dosya boyutunu goster (MB).

| Alt Gorev | Durum | Not |
|-----------|-------|-----|
| yt-dlp filesize / filesize_approx alanini okuma | TAMAM | | Byte cinsinden, MB'a cevir |
| Boyut yoksa Bilinmiyor goster, tahmin formulu: bitrate * duration / 8 | TAMAM | | Bitrate yoksa Bilinmiyor |
| UI: Kalite seceneklerinde ~XX MB etiketi | TAMAM | | Kucuk font, gri renk |

**Kaynak:** Seal Format.kt filesize field  
**InstaViewer Siniflari:** Format (yeni), QualityOption (genisletilecek)  
**Test:** Farkli video URL'leriyle boyut dogrulama

---

### P0.3 Akilli Indirme Kuyrugu (Room + WorkManager)
**Aciklama:** Kalici, siralanabilir, duplicate kontrolulu indirme kuyrugu.

| Alt Gorev | Durum | Not |
|-----------|-------|-----|
| DownloadQueueEntity Room entity: id, url, title, platform, formatId, status, progress, downloadedBytes, totalBytes, speed, eta, createdAt, startedAt, completedAt, errorCode, retryCount, priority | Planlandi | DownloadItem ile birlestirilebilir |
| DownloadQueueDao: insert, update, getAll (Flow), getActive, getByUrl, updateProgress, markCompleted, markFailed, incrementRetry | Planlandi | Mevcut DownloadDao genisletilecek |
| DownloadQueueRepository: enqueue (duplicate check), cancel, retry, reorder, getQueue | Planlandi | Mevcut DownloadHistoryRepository genisletilecek |
| UniversalDownloadWorker: Tek worker tum platformlar (yt-dlp, HTTP, Instagram) | Planlandi | YtDlnisDownloadWorker + DownloadWorker birlestir |
| WorkManager: ExistingWorkPolicy.APPEND_OR_REPLACE, constraints (network, charging optional) | Planlandi | Mevcut altyapi kullanilacak |
| UI: Yeni Indirme Kuyrugu ekrani (DownloadsFragment genisletme veya yeni fragment) | Planlandi | P0 kapsaminda basit liste, P1'de gelismis |

**Kaynak:** Seal DownloadQueue.kt, DownloadWorker.kt  
**InstaViewer Siniflari:** DownloadItem, DownloadDao, DownloadWorker, YtDlnisDownloadWorker, DownloadManagerImpl  
**Yeni Dosyalar:** DownloadQueueEntity.kt, DownloadQueueDao.kt, DownloadQueueRepository.kt, UniversalDownloadWorker.kt  
**Test:** Room DAO testleri, Worker entegrasyon testleri

---

### P0.4 Indirme Iptal / Yeniden Deneme (Retry)
**Aciklama:** Kullanici iptal edebilir, hata olursa exponential backoff ile retry.

| Alt Gorev | Durum | Not |
|-----------|-------|-----|
| Worker iptal: runInterruptible + isStopped kontrolu (mevcut) | Mevcut | YtDlnisDownloadWorker zaten var |
| Retry mantigi: hata kodu siniflandirma (DownloadErrors) TAMAM; backoff sonraki sprint | | Ag hatasi retry, 4xx retry yok |
| Hata kodlari: NETWORK_ERROR, HTTP_4xx, HTTP_5xx, YTDLP_ERROR, FFMPEG_ERROR, STORAGE_ERROR, CANCELLED | TAMAM (DownloadErrors) | | DiagnosticsLog ile uyumlu |
| UI: Indirme kuyrugunda Yeniden Dene butonu (failed durumunda) | Planlandi | P0.3 UI'sina entegre |

**Kaynak:** Seal DownloadWorker.kt retry logic  
**InstaViewer Siniflari:** UniversalDownloadWorker, DownloadQueueRepository  
**Test:** Ag kesintisi simulasyonu, 500 hatasi retry dogrulama

---

### P0.5 Desteklenen Kaynaklarda Devam Ettirme (Resume)
**Aciklama:** Kesilen indirmelerde Range header / yt-dlp --continue ile devam.

| Alt Gorev | Durum | Not |
|-----------|-------|-----|
| yt-dlp: --continue parametresi + kismi dosya varsa resume | Planlandi | YtDlnisEngine.buildRequest()'e eklenecek |
| HTTP Direct/Instagram: Range: bytes=X- header + HttpURLConnection | Planlandi | DownloadEngine zaten destekliyor, worker'a entegre |
| Room: downloadedBytes kaydet, resume'da baslangic offset'i olarak kullan | Planlandi | DownloadQueueEntity.downloadedBytes |
| UI: Devam Et butonu (paused/failed durumunda) | Planlandi | P0.3 UI'sina entegre |

**Kaynak:** Seal --continue kullanimi, DownloadEngine.kt (mevcut)  
**InstaViewer Siniflari:** YtDlnisEngine, UniversalDownloadWorker, DownloadEngine  
**Test:** Buyuk dosya indir - ortada kill et - resume dogrulama

---

### P0.6 Android Paylas Menusunden Baglanti Alma
**Aciklama:** ACTION_SEND intent filter ile paylas menusunden URL alma.

| Alt Gorev | Durum | Not |
|-----------|-------|-----|
| AndroidManifest.xml: MainActivity icin intent-filter ACTION_SEND text/plain | Planlandi | Mevcut olabilir, kontrol edilecek |
| MainActivity.onNewIntent(): URL extract - HomeFragment/navigate | Planlandi | LinkValidator.extractUrl() kullan |
| HomeFragment: onResume/arguments kontrolu - auto-analyze | Planlandi | Mevcut pasteFromClipboard() mantigi |
| Test: YouTube/Instagram/X paylas menusunden InstaViewer sec - analiz baslasin | Planlandi | Manuel test |

**Kaynak:** Tum projelerde standart  
**InstaViewer Siniflari:** MainActivity, HomeFragment, LinkValidator  
**Test:** Gercek cihazda paylas menu testi

---

### P0.7 Indirme Gecmisi ve Gelismis Liste
**Aciklama:** Tamamlanan indirmelerin kalici listesi, arama, filtre, siralama.

| Alt Gorev | Durum | Not |
|-----------|-------|-----|
| DownloadHistoryEntity Room entity (mevcut DownloadHistoryItem) | TAMAM (worker yaziyor) | | DownloadHistoryDao, DownloadHistoryRepository var |
| UI: DownloadsFragment - 2 tab: Aktif Kuyruk / Gecmis | Planlandi | Mevcut fragment genisletilecek |
| Gecmis liste: tarih, boyut, platform, sure, dosya adi | Planlandi | Mevcut DownloadsFragment benzeri |
| Siralama: Tarih (yeni/eski), Isim (A-Z/Z-A), Boyut (buyuk/kucuk) | Mevcut | DownloadsFragment.sortMode zaten var |
| Arama: Dosya adi / platform filtresi | Planlandi | Toolbar search view |
| Aksiyonlar: Oynat, Paylas, Klasorde Goster, Sil, Yeniden Adlandir | Planlandi | Mevcut createDownloadRow aksiyonlari |
| MediaStore entegrasyonu: YtDlnisDownloadWorker.publishToDownloads() zaten var | Mevcut | Gecmiste localUri sakla |

**Kaynak:** SnapNet DownloadDatabase, Seal DownloadHistory  
**InstaViewer Siniflari:** DownloadHistoryItem, DownloadHistoryDao, DownloadHistoryRepository, DownloadsFragment  
**Test:** Room Flow testleri, MediaStore URI erisim testi

---

### P0.8 Ortak Platform Indirme Altyapisi
**Aciklama:** Tek UniversalDownloadWorker + FormatRepository + DownloadQueue ile tum platformlar.

| Alt Gorev | Durum | Not |
|-----------|-------|-----|
| FormatRepository: yt-dlp formatlari + HTTP direct + Instagram stream - normalize Format listesi | Planlandi | P0.1 ciktisi |
| Extractor interface: extractFormats(url) - List<Format>, extractMetadata(url) - VideoMetadata | Planlandi | PlatformAdapter yerine veya yaninda |
| UniversalDownloadWorker: input = DownloadQueueEntity, extractor sec - indir - progress - MediaStore | Planlandi | P0.3 ciktisi |
| Platform-specific extractor'lar: YtDlpExtractor, HttpExtractor, InstagramExtractor | Planlandi | Mevcut adapter'lar refactor |
| DownloadRepository: enqueue(url, platform, formatId) - queue'ya ekle - worker tetikle | Planlandi | Mevcut DownloadManagerImpl yerine |

**Kaynak:** Seal Extractor.kt, DownloadQueue.kt  
**InstaViewer Siniflari:** YENI - FormatRepository.kt, Extractor.kt, YtDlpExtractor.kt, UniversalDownloadWorker.kt, DownloadRepository.kt  
**Mevcut Siniflar (Refactor):** PlatformAdapter, YtDlnisEngine, YtDlnisDownloadWorker, DownloadWorker, DownloadManagerImpl  
**Test:** Her platform icin unit test + entegrasyon test

---

## P1 - Ikinci Asama Ozellikler

### P1.1 Playlist Icinden Video Secimi
- YouTube playlist/channel URL - video listesi - coklu secim - kuyruga ekle
- Instagram profil/hashtag - reel listesi - secim
- PlaylistExtractor interface + YouTubePlaylistExtractor (yt-dlp --flat-playlist)
- UI: Bottom sheet / dialog ile video listesi (thumbnail, title, duration)

### P1.2 Toplu Indirme
- Secili birden fazla video - tek seferde kuyruga ekle
- DownloadQueueRepository.enqueueBatch(List<DownloadRequest>)
- WorkManager WorkContinuation ile zincirleme (opsiyonel)

### P1.3 Altyazi Indirme ve Gomma
- yt-dlp: --write-subs --sub-lang tr,en --embed-subs --convert-subs srt
- Format classina subtitles: List<SubtitleFormat> ekle
- UI: Kalite seciminde Altyazi dahilde et toggle
- FFmpeg: -c:s mov_text MP4'e gomma

### P1.4 Thumbnail ve Metadata Gomma
- yt-dlp: --embed-thumbnail --add-metadata --embed-metadata
- FFmpeg: -c:v copy -c:a copy -map 0 -map 1 -metadata title=... -metadata artist=...
- UniversalDownloadWorker'a embedMetadata: Boolean parametre

### P1.5 SponsorBlock Entegrasyonu
- API: https://sponsor.ajay.app/api/skipSegments?videoID=...
- Segment tipleri: sponsor, intro, outro, selfpromo, interaction, music_offtopic
- yt-dlp: --sponsorblock-remove sponsor,intro,outro (yt-dlp 2023.07+ destekliyor)
- UI: Ayarlar - SponsorBlock segmentlerini atla toggle
- Kendi implementasyon: FFmpeg -ss -to segment kesme (yt-dlp desteklemezse)

### P1.6 Video Kesme ve Bolum Bazinda Ayirma
- Kullanici baslangic/bitis zamani girer - --download-sections *START-END
- Chapter/segment bazli: SponsorBlock + chapters - otomatik bolme
- FFmpeg: -ss START -to END -c copy (re-encode yok)
- UI: PlayerFragment'ta Bolum sec / Ozel aralik butonu

### P1.7 Wi-Fi Uzerinden Indirme Secenegi
- Mevcut: wifi_only pref + Constraints.setRequiredNetworkType(UNMETERED) Mevcut
- Gelistirme: Sarjda ve Wi-Fi'de (CHARGING + UNMETERED) opsiyonu
- UI: SettingsFragment'te zaten var, worker constraint'lerine entegre

### P1.8 Eszamanli Indirme Siniri
- Ayar: max_concurrent_downloads (default: 2, max: 5)
- WorkManager: setMaxConcurrentDownloads() (API 34+) veya custom throttling
- Queue: ACTIVE sayisi limit asarsa PENDING beklet
- UI: Kuyrukta Sirada (eszamanli sinir) durumu

---

## P2 - Ileri Asama Ozellikler

### P2.1 yt-dlp Motorunu Uygulamadan Bagimsiz Guncelleme
- GitHub Releases API: https://api.github.com/repos/yt-dlp/yt-dlp/releases
- Stable/Nightly kanallari - ayri binary dosyalari (filesDir/yt-dlp-stable, yt-dlp-nightly)
- SHA256 dogrulama (release assets'te veriliyor)
- EngineUpdater service: arka planda indir, dogrula, atomic swap
- UI: Settings - Motor kanali: Stable / Nightly / Ozel surum + Simdi Guncelle

### P2.2 Stable ve Nightly Motor Kanali
- Yukaridaki P2.1'in UI kismi
- Nightly: gunluk build, yeni site destegi erken gelir ama kararsiz olabilir
- Surum pinning: Kullanici belirli surumu kilitleyebilir

### P2.3 Gelismis Hata Analiz Ekrani
- Hata kodu - kullanicci dostu aciklama + cozum onerisi mapping
- Ornek: HTTP_403 - Video ozel/cografi kisitlamali. VPN deneyin veya resmi uygulamayi kullanin.
- Log paylasim: DiagnosticsLog.read() + hata context'i - paylas intent
- UI: Indirme kuyrugunda failed item'a tikla - Hata Analizi bottom sheet

### P2.4 FFmpeg Donusturme Secenekleri
- Codec: H.264 (default), H.265/HEVC, VP9, AV1
- Preset: ultrafast, fast, medium, slow, veryslow
- CRF / Bitrate: Constant Quality (CRF 18-28) veya CBR/VBR bitrate
- Audio: AAC (default), Opus, MP3, FLAC
- UI: Gelismis FFmpeg ayarlari expandable section

### P2.5 Indirme Profilleri ve Ozel Komut Sablonlari
- Profil: isim + format selector + FFmpeg args + subtitle ayarlari + metadata
- Ornek: 1080p H.265 High Quality, MP3 320kbps, 720p Data Saver
- Custom template: kullanici yt-dlp format selector string'i yazabilir
- JSON import/export profilleri
- UI: Settings - Indirme Profilleri - Liste + Yeni + Duzenle + Sil

---

## Uygulanabilirlik ve Risk Analizi

| Ozellik | Risk Seviyesi | Teknik Zorluk | Lisans Riski | Bagimlilik |
|---------|---------------|---------------|--------------|------------|
| P0.1 Format Analizi | Dusuk | Orta | Yok (mevcut dep) | youtubedl-android |
| P0.2 Dosya Boyutu | Dusuk | Dusuk | Yok | - |
| P0.3 Kuyruk | Orta | Orta | Yok | Room, WorkManager |
| P0.4 Retry | Dusuk | Dusuk | Yok | - |
| P0.5 Resume | Orta | Orta | Yok | Sunucu Range header destegi |
| P0.6 Paylas Menusu | Dusuk | Dusuk | Yok | Android standard |
| P0.7 Gecmis | Dusuk | Dusuk | Yok | Mevcut Room entity |
| P0.8 Ortak Motor | Yuksek | Yuksek | Yok | Refactor gerektirir |
| P1.1 Playlist | Orta | Orta | Yok | yt-dlp --flat-playlist |
| P1.3 Altyazi | Orta | Orta | Yok | yt-dlp, FFmpeg |
| P1.5 SponsorBlock | Dusuk | Orta | Yok (MIT API) | Ag istegi |
| P1.6 Video Kesme | Orta | Orta | Yok | FFmpeg -ss -to |
| P1.8 Paralel Sinir | Dusuk | Dusuk | Yok | WorkManager API |
| P2.1 Motor Guncelleme | Yuksek | Yuksek | GPL-3.0 binary dagitim | HTTPS, SHA256, OTA update |
| P2.4 FFmpeg Profilleri | Orta | Orta | Yok | FFmpeg arg bilgisi |
| P2.5 Profiller | Dusuk | Dusuk | Yok | JSON serilestirme |

**En Yuksek Risk:** P0.8 Ortak Motor (buyuk refactor, regression riski) - Asamali yap, testlerle dogrula
**Lisans Riski:** P2.1 motor guncelleme - yt-dlp binary GPL-3.0, kaynak kodu dagitim zorunlulugu - Mevcut CI/CD zaten kaynak yayinliyor, sorun yok

---

## Milestones

| Milestone | Hedef Tarih | Teslim Edilebilirler |
|-----------|-------------|---------------------|
| M1: Format Analizi + Kuyruk | Sprint 1-2 | Gercek format listesi, boyut, akilli kuyruk, retry, resume |
| M2: Ortak Motor + Gecmis | Sprint 3 | Tek worker, tum platform, indirme gecmisi UI |
| M3: P1 Ozellikler | Sprint 4-6 | Playlist, altyazi, thumbnail, SponsorBlock, video kesme |
| M4: P2 Ozellikler | Sprint 7+ | Motor kanallari, hata analizi, FFmpeg profilleri, ozel sablonlar |

---

## Notlar
- Her P0 ozelligi unit test + entegrasyon test ile dogrulanacak
- Mevcut calisan ozellikler (Instagram, YouTube oynatma, Direct media) bozulmayacak
- Refactor sirasinda PlatformAdapter arayuzu korunacak, yeni Extractor yanina eklenecek
- Git commit'leri: feat:, fix:, refactor:, test: prefix'leri ile atomik olacak

---

## Teslimat Notu (v1.0.222, 11 Aralik 2026)

Bu teslimatta gerceklestirilenler (feature/download-foundation, PR #8, merge f0970fb):
- P0.1 Gercek format analizi: TAMAM (FormatRepository + YtDlnisEngine.inspect)
- P0.2 Yaklasik dosya boyutu: TAMAM (filesize/approx/bitrate tahmini + UI etiketleri)
- P0.3 Akilli kuyruk: KISMEN (Room kayit + duplicate kontrol tamam; UI kuyruk ekrani sonraki sprint)
- P0.4 Iptal / yeniden deneme: KISMEN (hata kodlari + Turkce mesajlar tamam; kuyruk ici retry butonu sonraki sprint)
- P0.7 Indirme gecmisi: KISMEN (download_history artik worker tarafindan yaziliyor; gecmis ekrani entegrasyonu sonraki sprint)
- P0.5 Resume, P0.6 (paylas menusu zaten vardi), P0.8 ortak motor: sonraki sprint
- Yeni testler: FormatRepositoryTest (16), DownloadErrorsTest (12); toplam 114/114 gecti
- Debug APK (Termux): SHA-256 2b3929a85683427a485c4b39f38f0c6181d345ded0991962b447321cea427722
- Release APK (CI, imzali): v1.0.222, SHA-256 23e0e0d2bed5edf4e6c296d86124ce33a32557a577471a66d7b2d4ebdc1ae141
