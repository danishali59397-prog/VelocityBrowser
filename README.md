# Velocity Browser v2.0

Ultra-fast, lag-free, OLED dark, download-focused Android browser (`com.velocity.browser`) built with Kotlin, Jetpack Compose (Material 3), Coroutines/Flow, Room DB, OkHttp 4 (`okhttp-dnsoverhttps`), BiometricPrompt, and AndroidX WebKit.

## Highlights
- **Zero-Reinstall Updates & Deterministic Signing:**
  - Committed reusable keystore `app/velocity-signing.keystore` wired into both `debug` and `release` `signingConfigs` so every local & CI APK shares the exact same certificate.
  - Built-in `AppUpdateManager` checks `https://api.github.com/repos/danishali59397-prog/VelocityBrowser/releases/latest` (configurable in Settings), downloads new APKs via our own engine, and installs over the existing app via `FileProvider`.
  - Real Room `MIGRATION_1_2` preserves all bookmarks, history, tabs, and downloads across updates.
- **Next-Gen Download Engine (`SegmentedDownloadEngine` + `HlsDownloader`):**
  - Toggleable DNS-over-HTTPS (`Cloudflare 1.1.1.1` / `Google 8.8.8.8`) + HTTP/2 + shared Keep-Alive connection pool.
  - WebView session passthrough (Cookies, `User-Agent`, `Referer`) + `HEAD` → `GET Range: bytes=0-0` probe + `StatFs` storage space guard.
  - Direct `RandomAccessFile` / `FileChannel` multi-chunk writing (1–16 threads, default 8) with dynamic work-stealing and zero post-download merging.
  - Pure-Kotlin non-DRM HLS (`.m3u8`) master/media downloader with quality picker, parallel `.ts` fetching, retry/resume, and sequential concatenation (zero native FFmpeg).
  - Download deduplication guard ("Resume / Open Existing / Download Again"), expired-link (`403`/`410`) **Refresh Link** recovery preserving exact byte offsets, seamless network-switch (`Wi-Fi ↔ Mobile`) restart, batch pause/resume, SHA-256 verifier, and unthrottled `DownloadForegroundService` (`WakeLock` + `WifiLock`).
- **Butter-Smooth Browser & Media Experience:**
  - Smart Tab Hibernation (keeps up to 3 hot WebViews in RAM, freezes background tabs with scroll offset & restores on tap).
  - Crash-proof tab session recovery persisted in Room DB (`open_tabs`).
  - One-handed OLED bottom bar with swipe left/right tab switching, swipe up for tab grid, and **Lite / Data Saver Mode**.
  - Aggressive anti-popunder & fake-redirect shield (`intent://`, `market://`, unsolicited `window.open`).
  - Fullscreen HTML5 video with PiP, gesture controls (left swipe brightness, right swipe volume, horizontal drag / double-tap seek, long-press 2x speed), and **Background Audio Play** foreground service.
  - Optional Biometric / 4-digit PIN lock for Incognito tabs & Downloads.

## Build & Test
```bash
./gradlew testDebugUnitTest assembleDebug
```

## CI/CD
Every push to `main` runs unit tests, builds the consistently signed `app-debug.apk` with monotonic `versionCode`, and publishes it directly to the rolling [`latest`](../../releases/tag/latest) GitHub Release (no `actions/upload-artifact`).
