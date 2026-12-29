# Velocity Browser

Ultra-fast, OLED dark, download-focused Android browser (`com.velocity.browser`) built with Kotlin, Jetpack Compose (Material 3), Coroutines/Flow, Room DB, OkHttp 4, and AndroidX WebKit.

## Highlights
- **One-Handed OLED UI:** `#0A0D14` background, `#131A26` surfaces, `#00E5FF` electric cyan accent, bottom address/navigation bar, live download speed pill, tab counter badge, and Speed Dial home screen.
- **Segmented Multi-Stream Download Engine (`SegmentedDownloadEngine`):**
  - WebView session passthrough (Cookies, `User-Agent`, `Referer`) to OkHttp.
  - Pre-flight `HEAD` probe with automatic `GET Range: bytes=0-0` fallback.
  - Direct `RandomAccessFile` / `FileChannel` parallel byte-range writing (1–16 threads, default 8) with zero post-download merging.
  - Shared OkHttp connection pool (HTTP/2 + keep-alive), 256 KB I/O buffers, exponential backoff retry, dynamic work-stealing, and stall recovery.
  - Room-persisted chunk offsets for zero-loss pause & resume across restarts and network switches.
  - Unthrottled `DownloadForegroundService` (`dataSync`) with partial `WakeLock` + `WifiLock` and live speed/ETA/action notification.
  - Scoped Storage export to `Downloads/VelocityBrowser/` via MediaStore (Android 10+) with 1-tap Open, Share, APK Install (`FileProvider`), and SHA-256 verification.
- **Smart Browser Features:** Multi-tab grid, isolated Incognito tabs (`ProfileStore` multi-profile when supported), Desktop Site toggle, Force Dark web pages, Pull-to-Refresh, Bookmarks, History, Find-in-Page, Search Engine switcher (Google, DuckDuckGo).
- **Fast Shield & Media Sniffer:** In-memory `HashSet` ad/tracker/popup blocker with per-site toggle and HTTPS-Only mode, plus passive direct media/file sniffer with floating cyan badge and 1-tap Turbo Download bottom sheet.

## Build & Test
```bash
./gradlew testDebugUnitTest assembleDebug
```

## CI/CD
Every push to `main` runs unit tests, builds `app-debug.apk`, and publishes it directly to the rolling [`latest-debug`](../../releases/tag/latest-debug) GitHub Release (avoiding Actions artifact storage quotas).
