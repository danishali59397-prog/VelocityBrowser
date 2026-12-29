# Velocity Browser

Ultra-fast, lag-free, Aurora-Obsidian dark, download-focused Android browser (`com.velocity.browser`) built with Kotlin, Jetpack Compose (Material 3), Coroutines/Flow, Room DB, OkHttp 4 (`okhttp-dnsoverhttps`), BiometricPrompt, and AndroidX WebKit.

## Highlights
- **Zero-Tracking / Ghost Privacy Architecture (`privacy/`):**
  - **Zero-Google & Zero-Telemetry:** Zero Firebase/Crashlytics/Analytics SDKs; Google Safe Browsing disabled (`EnableSafeBrowsing=false` + `WebSettingsCompat.setSafeBrowsingEnabled(false)`) and `MetricsOptOut=true`; `X-Requested-With` header stripped; OS-level `EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING` + `TYPE_TEXT_FLAG_NO_SUGGESTIONS` on address, search, and find inputs; network search suggestions off by default.
  - **Private-By-Default Search & URL Sanitizer:** Defaults to DuckDuckGo (with Startpage & Brave Search options; Google opt-in only). Automatically strips tracking query params (`utm_*`, `gclid`, `fbclid`, `igshid`, `yclid`, `mc_cid`, `si`, `ref`, etc.), suppresses cross-origin `Referer` headers, and injects `Sec-GPC: 1` + `DNT: 1`.
  - **Anti-Fingerprinting & WebRTC Leak Shield:** Document-start JS (`WebViewCompat.addDocumentStartJavaScript`) adds per-session deterministic noise to Canvas/AudioContext, spoofs WebGL vendor/renderer & CPU/RAM entropy, neutralizes `navigator.sendBeacon` & `RTCPeerConnection` (WebRTC IP leak block), and blocks third-party cookies.
  - **1-Tap Burn / Nuke (🔥) & Screen Stealth (`FLAG_SECURE`):** Instant session burn destroys WebView cookies, cache, IndexedDB, LocalStorage, WebSQL, form data, tabs, and history (preserving bookmarks & downloads), plus optional **Auto-Wipe on Exit**, `FLAG_SECURE` Recents/screenshot blocking, and a live `0–100` **Ghost Privacy Score**.
- **Privacy DNS Shield VPN & Custom Proxy (`privacy/`):**
  - Built-in `PrivacyVpnService` (DNS-only TUN route `10.8.0.2/32`) forwards encrypted RFC 8484 DNS-over-HTTPS (**Quad9 zero-log default** — Mullvad discontinued public DoH on Nov 2, 2026 and recommends Quad9 — plus AdGuard, Cloudflare, opt-in Google) with instant DNS-layer ad blocking (`NXDOMAIN`), keeping all download TCP traffic on the native kernel stack for **zero speed loss**.
  - Optional Custom **SOCKS5 / HTTP Proxy** with a 1-tap **Orbot / Tor Preset (`127.0.0.1:9050`)** via WebView `ProxyController` + OkHttp, keeping **`Keep downloads direct`** on by default.
- **Upgraded Ad, Tracker, Popup & Cosmetic Blocker (`adblock/`):**
  - Fast concurrent `HashSet` domain + DNS-layer + URL pattern + anti-popunder/fake-redirect filtering covering Google Analytics/GTM/DoubleClick/Firebase, Meta Pixel, CNAME/script trackers, and fingerprinting scripts, with EasyList/hosts importing and **Cosmetic CSS Element Hiding**.
- **Zero-Reinstall Updates & Deterministic Signing:**
  - Committed reusable keystore `app/velocity-signing.keystore` wired into both `debug` and `release` `signingConfigs` so every local & CI APK shares the exact same certificate.
  - Built-in `AppUpdateManager` checks `https://api.github.com/repos/danishali59397-prog/VelocityBrowser/releases/latest` (configurable in Settings), downloads new APKs via our own engine, and installs over the existing app via `FileProvider`.
  - Real Room `MIGRATION_1_2` and `MIGRATION_2_3` preserve all bookmarks, history, tabs, offline pages, and downloads across updates.
- **Final Flagship Power-User Features:**
  - **Private Encrypted Vault (`PrivateVaultManager`):** App-private AES-256-CTR encrypted storage (`filesDir/velocity_vault/.nomedia`) wrapped by an AndroidKeyStore AES-256-GCM master key, unlocked via Biometric/PIN, with 1-tap **Move to Vault** / **Export to Downloads**.
  - **Built-in Pro Media3 (ExoPlayer) Player (`VelocityMediaPlayer.kt`):** Plays local, vaulted (ephemeral decrypted stream deleted on close), and sniffed HLS/video/audio links with `0.5x–3.0x` speed, screen lock, double-tap `±10s` seek, vertical brightness/volume gestures, embedded + external `.srt`/`.vtt` captions, PiP, and background audio.
  - **Smart Mobile Data Auto-Pause & Manual Override:** `Wi-Fi Only (Auto-Pause on Mobile Data)` is ON by default — switching to cellular pauses active downloads immediately as `"Paused — Mobile Data"` and auto-resumes on Wi-Fi. Tapping **Resume** or starting a download on cellular offers a per-download **`Download on Mobile Data`** / **`Wait for Wi-Fi`** prompt without disabling global protection.
  - **Page Batch Link Grabber, Smart Clipboard Catcher, Speed Limiter & Scheduling:** Multi-select page scan with **Download Selected**, non-intrusive floating clipboard media pill (toggleable), token-bucket speed caps (`Unlimited`, `500 KB/s`, `1 MB/s`, `2 MB/s`, `5 MB/s`), and `15m / 1h / 3h` download scheduling.
  - **Flagship Ergonomics & Reading Experience:** Toggleable **Bottom / Top Address Bar**, horizontal URL swipe to switch tabs, **Smart Force OLED Dark Mode** (CSS preserving `img`/`video`/`canvas`/`svg`), **Distraction-Free Reader Mode** (`OLED`/`Dark`/`Sepia`, font size, smooth **Auto-Scroll**, 1-tap **Offline Save** to MHTML/HTML), **Per-Site Preferences** (Desktop, Force Dark, Ad-Block), and **Find-in-Page** with match counts.
  - **Local Offline JSON Backup (`LocalBackupManager`):** Export/import bookmarks, speed-dial pins, custom ad-block allow/block lists, per-site prefs, and settings as a single offline JSON file via Android SAF.
- **Next-Gen Download Engine (`SegmentedDownloadEngine` + `HlsDownloader`):**
  - Toggleable DNS-over-HTTPS (`Cloudflare 1.1.1.1` / `AdGuard` / `Quad9` / `Google 8.8.8.8`) + HTTP/2 + shared Keep-Alive connection pool.
  - WebView session passthrough (Cookies, `User-Agent`, `Referer`) + `HEAD` → `GET Range: bytes=0-0` probe + `StatFs` storage space guard.
  - Direct `RandomAccessFile` / `FileChannel` multi-chunk writing (1–16 threads, default 8) with dynamic work-stealing and zero post-download merging.
  - Pure-Kotlin non-DRM HLS (`.m3u8`) master/media downloader with quality picker, parallel `.ts` fetching, retry/resume, and sequential concatenation (zero native FFmpeg).
  - Download deduplication guard ("Resume / Open Existing / Download Again"), expired-link (`403`/`410`) **Refresh Link** recovery preserving exact byte offsets, seamless network-switch (`Wi-Fi ↔ Mobile`) restart, batch pause/resume, SHA-256 verifier, and unthrottled `DownloadForegroundService` (`WakeLock` + `WifiLock`).
- **Butter-Smooth Browser & Media Experience:**
  - Smart Tab Hibernation (keeps up to 3 hot WebViews in RAM, freezes background tabs with scroll offset & restores on tap).
  - Crash-proof tab session recovery persisted in Room DB (`open_tabs`), plus isolated `CrashActivity` fallback stack-trace viewer.
  - One-handed bottom/top bar with swipe left/right tab switching, swipe up for tab grid, and **Lite / Data Saver Mode**.
  - Fullscreen HTML5 video with PiP, gesture controls (left swipe brightness, right swipe volume, horizontal drag / double-tap seek, long-press 2x speed), and **Background Audio Play** foreground service.
  - Optional Biometric / 4-digit PIN lock for Incognito tabs, Downloads & Vault.

## Build & Test
```bash
./gradlew :app:lintDebug testDebugUnitTest assembleDebug
```

## CI/CD
Every push to `main` runs unit tests, builds the consistently signed `app-debug.apk` with monotonic `versionCode`, and publishes it directly to the rolling [`latest`](../../releases/tag/latest) GitHub Release (no `actions/upload-artifact`).
