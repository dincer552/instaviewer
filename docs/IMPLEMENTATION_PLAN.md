# InstaViewer - Uygulama Planı (Implementation Plan)

**Tarih:** 11 Aralık 2026
**Branch:** feature/download-foundation (main üzerinden)
**Ortam:** Termux (telefon) — analiz, geliştirme, test, build
**Durum (güncelleme):** Bu plandaki 1-8. adımlar uygulandı. Yeni dosyalar:
`downloader/FormatRepository.kt`, `downloader/DownloadErrors.kt`,
`FormatRepositoryTest.kt`, `DownloadErrorsTest.kt`. Değişen dosyalar:
`YtDlnisEngine.kt`, `YtDlnisDownloadWorker.kt`, `DownloadDao.kt`,
`PlayerFragment.kt`, `HomeFragment.kt`. Room şeması v3 olarak korundu.

Bu doküman `FEATURE_ROADMAP.md`'deki özelliklerin bu teslimatta **gerçekten uygulanacak** dilimini
tanımlar. Kural: mevcut sınıflar geliştirilir, ikinci sistem kurulmaz.

## Teslimat kapsamı (bu sprint)

| # | Özellik | Uygulanacak sınıf | Tür |
|---|---------|-------------------|-----|
| 1 | Gerçek format analizi (yt-dlp format JSON → boyut/codec/fps) | `YtDlnisEngine` (inspect genişletme) | Değişiklik |
| 2 | Kalite seçeneklerinde çözünürlük + yaklaşık boyut etiketi | `PlayerFragment` (kalite satırı metni) | Değişiklik |
| 3 | yt-dlp indirmelerinin Room'a yazılması (kuyruk + geçmiş temeli) | `YtDlnisDownloadWorker` + `DownloadDao` | Değişiklik |
| 4 | Duplicate kontrol (aynı URL aktifken tekrar kuyruğa alma yok) | `DownloadDao` (yeni sorgu) + `HomeFragment`/`PlayerFragment` enqueue öncesi | Değişiklik |
| 5 | İndirme geçmişi kaydı (başarılı indirme → `download_history`) | `YtDlnisDownloadWorker` + `DownloadHistoryRepository` | Değişiklik |
| 6 | Anlaşılır hata kodu (human-readable Türkçe hata sınıflandırma) | `DownloadErrors` (yeni, saf Kotlin) + worker | Yeni dosya |
| 7 | Unit testler (format parse, boyut biçimleme, hata kodlama, duplicate) | `app/src/test/...` | Yeni dosyalar |
| 8 | Dokümantasyon + üçüncü taraf bildirim güncellemesi | `docs/*`, `THIRD_PARTY_NOTICES.md` | Değişiklik |

Kapsam dışı (sonraki sprintler): P0.5 tam resume, P0.8 evrensel motor refactoru, P1/P2 maddeleri.
Gerekçe: P0.8 büyük refactor regression riski taşır ve cihaz testi gerektirir; önce temel
veri katmanı + format doğruluğu oturmalı.

## Adım adım plan

1. **FormatRepository** (saf Kotlin, `downloader/FormatRepository.kt`):
   yt-dlp format listesini (height, filesize, filesize_approx, fps, vcodec, acodec, ext)
   normalize eder; `YtDlnisEngine.Choice`'a `approxSizeBytes`/`sizeIsEstimate`/`details` ekler.
   Boyut yoksa tahmin: `bitrate × duration / 8`; o da yoksa "boyut bilinmiyor".
2. **`YtDlnisEngine.inspect()`**: mevcut davranışı korur, seçenekleri zenginleştirilmiş
   format bilgisiyle döndürür. Arayüz değişikliği geriye dönük uyumlu (yeni alanlar default'lu).
3. **`PlayerFragment`**: kalite satırında çözünürlük + `~45 MB (tahmini)` gösterimi.
4. **Room hattı**: worker `DOWNLOADING` başlarken `DownloadItem` yazar (workId, url, platform,
   title), progress'te `updateProgress`, başarıda `markCompleted` + `DownloadHistoryRepository
   .addToHistory`, hatada `markFailed` + hata kodu.
5. **Duplicate kontrol**: `DownloadDao.findActiveByUrl(url)` — enqueue'dan önce kontrol,
   aktif kayıt varsa UI "zaten kuyrukta" durumu gösterir.
6. **`DownloadErrors`**: exit çıktısı/hata mesajı → kategori (AĞ, HTTP, YTDLP, FFMPEG, DEPOLAMA)
   + Türkçe kullanıcı açıklaması. Saf Kotlin → unit test edilebilir.
7. **Testler**: `FormatRepositoryTest`, `DownloadErrorsTest`, `FormatSizeFormatterTest`.
8. **Build**: `testDebugUnitTest` + `assembleDebug` (Termux).
9. **Teslimat**: feature branch → commit → push → PR → CI sonuçları.

## Risk ve geri alma
- Room şeması değişmiyor (v3 kalıyor) → migration gerekmez.
- `YtDlnisEngine.Choice`'a eklenen alanlar default değerli → mevcut çağıran kod derlenir.
- Worker'a Room yazma eklense de MediaStore yayını ve bildirim akışı korunur; tek fail noktası
  DAO erişimi try/catch ile sarılır (veritabanı hatası indirmeyi bozmaz).
- Her özellik ayrı commit → tek tek revert edilebilir.
