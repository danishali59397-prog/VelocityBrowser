# Velocity Browser

Ultra-fast, lag-free, Aurora-Obsidian dark, download-focused Android browser (`com.velocity.browser`) built with Kotlin, Jetpack Compose (Material 3), Coroutines/Flow, Room DB, OkHttp 4 (`okhttp-dnsoverhttps`), BiometricPrompt, and AndroidX WebKit.

## Highlights
- **Privacy DNS Shield VPN & Custom Proxy (`privacy/`):**
  - Built-in `PrivacyVpnService` (DNS-only TUN route `10.8.0.2/32`) forwards encrypted RFC 8484 DNS-over-HTTPS (`Cloudflare 1.1.1.1`, `AdGuard Shield`, `Quad9`, `Google 8.8.8.8`) with instant DNS-layer ad blocking (`NXDOMAIN`), while leaving all HTTP/HTTPS and multi-stream download TCP traffic on the native kernel stack for **zero speed loss**.
  - Optional Custom **SOCKS5 / HTTP Proxy** routing (VPS, Tor `127.0.0.1:9050`, Clash) via WebView `ProxyController` + OkHttp with **`Keep downloads direct`** enabled by default.
  - Real latency probes (`Test Ping`), 1-tap pulsing Shield Power Orb, and live telemetry inside `PrivacyCenterSheet`.
- **Upgraded Ad, Tracker, Popup & Cosmetic Blocker (`adblock/`):**
  - Fast concurrent `HashSet` domain + DNS-layer + URL pattern + anti-popunder/fake-redirect filtering with live per-tab/session/DNS blocked counters and persistent per-site allowlist.
  - EasyList / hosts-file remote blocklist updater with cached offline startup loading and **Cosmetic CSS Element Hiding** injection.
- **Aurora-Obsidian UI & Smooth Navigation:**
  - Deep obsidian `#070A10` / `#0F1623` surfaces with Electric Cyan (`#00E5FF`), Aurora Violet (`#7C4DFF`), and Emerald (`#00E676`) accents, tabular numerals (`tnum`), crisp 180ms slide+fade transitions, and an Aurora cyan-to-violet throughput graph.
- **Zero-Reinstall Updates & Deterministic Signing:**
  - Committed reusable keystore `app/velocity-signing.keystore` wired into both `debug` and `release` `signingConfigs` so every local & CI APK shares the exact same certificate.
  - Built-in `AppUpdateManager` checks `https://api.github.com/repos/danishali59397-prog/VelocityBrowser/releases/latest` (configurable in Settings), downloads new APKs via our own engine, and installs over the existing app via `FileProvider`.
  - Real Room `MIGRATION_1_2` preserves all bookmarks, history, tabs, and downloads across updates.
- **Next-Gen Download Engine (`SegmentedDownloadEngine` + `HlsDownloader`):**
  - Toggleable DNS-over-HTTPS (`Cloudflare 1.1.1.1` / `AdGuard` / `Quad9` / `Google 8.8.8.8`) + HTTP/2 + shared Keep-Alive connection pool.
  - WebView session passthrough (Cookies, `User-Agent`, `Referer`) + `HEAD` → `GET Range: bytes=0-0` probe + `StatFs` storage space guard.
  - Direct `RandomAccessFile` / `FileChannel` multi-chunk writing (1–16 threads, default 8) with dynamic work-stealing and zero post-download merging.
  - Pure-Kotlin non-DRM HLS (`.m3u8`) master/media downloader with quality picker, parallel `.ts` fetching, retry/resume, and sequential concatenation (zero native FFmpeg).
  - Download deduplication guard ("Resume / Open Existing / Download Again"), expired-link (`403`/`410`) **Refresh Link** recovery preserving exact byte offsets, seamless network-switch (`Wi-Fi ↔ Mobile`) restart, batch pause/resume, SHA-256 verifier, and unthrottled `DownloadForegroundService` (`WakeLock` + `WifiLock`).
- **Butter-Smooth Browser & Media Experience:**
  - Smart Tab Hibernation (keeps up to 3 hot WebViews in RAM, freezes background tabs with scroll offset & restores on tap).
  - Crash-proof tab session recovery persisted in Room DB (`open_tabs`), plus isolated `CrashActivity` fallback stack-trace viewer.
  - One-handed bottom bar with swipe left/right tab switching, swipe up for tab grid, and **Lite / Data Saver Mode**.
  - Fullscreen HTML5 video with PiP, gesture controls (left swipe brightness, right swipe volume, horizontal drag / double-tap seek, long-press 2x speed), and **Background Audio Play** foreground service.
  - Optional Biometric / 4-digit PIN lock for Incognito tabs & Downloads.

## Build & Test
```bash
./gradlew testDebugUnitTest assembleDebug
```

## CI/CD
Every push to `main` runs unit tests, builds the consistently signed `app-debug.apk` with monotonic `versionCode`, and publishes it directly to the rolling [`latest`](../../releases/tag/latest) GitHub Release (no `actions/upload-artifact`).
