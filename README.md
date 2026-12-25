# Kirex NetWatch v2 (Android Research Lab Edition)

An on-device, no-root Android passive network & privacy research monitor built in Kotlin. It records **which app** connected to **which server**, **how many bytes were uploaded/downloaded**, **whether your screen was off/locked**, and **whether your microphone activated**—all locally in SQLite with **CSV / JSON export** and **1-tap signed GitHub auto-updates**.

## What v2 Captures (Zero Blind Spots)

1. **Per-App Attribution (`AppResolver`):** Uses Android 10+ `ConnectivityManager.getConnectionOwnerUid(...)` the moment every connection opens and resolves the UID to App Name + Package Name.
2. **Full Domain Visibility (`packet/`):**
   - **TLS SNI (`TlsSniParser`):** Extracts hostnames from HTTPS TCP connections without decrypting TLS.
   - **QUIC Initial SNI (`QuicSniParser`):** Implements RFC 9001 / RFC 9369 Initial decryption to extract SNI hostnames from HTTP/3 (UDP 443) traffic (YouTube, Chrome, Instagram, TikTok).
   - **DNS Query + Response Cache (`DnsParser` + `DnsCache`):** Logs UDP/53 queries and maps resolved IPs back to the original queried domain across CNAMEs.
   - **IPv6 Happy Eyeballs Fallback (`IpV6Fallback`):** Routes `::/0` into the VPN and returns ICMPv6 Administratively Prohibited so apps immediately fall back to IPv4—eliminating silent IPv6 bypasses.
   - **HTTP Host (`HttpHostParser`):** Extracts `Host:` headers on plaintext HTTP traffic.
3. **Upload / Download Byte Counters & Flow Duration:** Continuously tracks `bytesSent`, `bytesReceived`, and `durationMs` so you can distinguish tiny telemetry pings (~1 KB) from audio-sized uploads (120–240 KB/min).
4. **Live Hardware Microphone Monitor (`MicActivityMonitor`):** Uses `AudioManager.registerAudioRecordingCallback` (**requires zero `RECORD_AUDIO` permission**) to log exact millisecond `MIC_START` / `MIC_STOP` events alongside network flows.
5. **Screen / Lock Context & Experiment Markers:** Tags every flow with `screenOn` and `deviceLocked`, and provides 1-tap experiment markers (*Spoke Trigger Word*, *Placed Order*, *Friend Searched Nearby*, *Saw Matching Ad*) merged chronologically into the CSV/JSON exports.
6. **Built-In Tracker Classifier & Per-App Dashboard:** Offline classification of known ad trackers, analytics SDKs, social SDKs, and data brokers (`Meta`, `TikTok/ByteDance`, `Google Ads`, `X Ads`, `AppsFlyer`, `Adjust`, `Branch`, `LiveRamp`, etc.), plus a **By App** summary ranked by **Screen-Off Upload Bytes**.
7. **VPN-Free Monitor Mode (`NetworkStatsTracker` + `VpnFreeMonitorService`):** Uses Android's `NetworkStatsManager` (with *Usage Access*) + `MicActivityMonitor` to log per-app upload/download byte spikes (Wi-Fi/Cellular, Foreground/Background) and mic activations **without** using `VpnService`—ideal when apps block VPNs or another VPN is active.
8. **Full Research Context Matrix:**
   - **Connection Result & Duration:** Records `ESTABLISHED`, `CLOSED`, `CONNECT_FAILED`, `RST_BY_PEER`, `TIMEOUT_IDLE`, `WRITE_ERROR`, `READ_ERROR` so retries/failures stand out.
   - **Network Type & Changes:** Tags every flow with `WIFI` / `CELLULAR` / `ETHERNET` and logs `NET_CHANGE` events when switching networks.
   - **Screen State & Foreground App:** Tags `screenOn`, `deviceLocked`, and `foregroundApp` (when Usage Access is granted) so you know what you were touching when a background app phoned home.
   - **App Versions & Settings Snapshots:** Logs each app's exact `versionName (versionCode)`, plus `SESSION_START` / `SESSION_STOP` / `BATTERY_SAMPLE` events capturing device battery %, charging state, Battery Saver, Private DNS, and Android SDK. *(Note: Android restricts per-app mAh battery stats to system/root/ADB `dumpsys batterystats`, so NetWatch records device battery drain + per-app screen-off network activity.)*

---

## Signed Releases & Automated In-App Updates

### Signing Key Security Model
- The Android release keystore (`kirex-release`, RSA 4096-bit) is **never committed to Git**.
- It is stored exclusively inside **encrypted GitHub Actions Secrets** (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) and decoded only into the ephemeral `${RUNNER_TEMP}` directory during CI builds, then deleted immediately.
- **Public Signing Certificate Fingerprint (SHA-256):**
  ```text
  E6:45:16:D5:15:F4:AE:0A:60:F9:E1:C3:D7:1A:8D:CD:B8:66:B2:54:62:4C:1A:13:A7:DB:4A:D6:FB:A1:7F:F7
  ```
- Keeping a consistent release key lets Android perform **in-place updates** without uninstalling the app or losing your SQLite research logs.

### Automatic Updates Flow
1. Every push to `main` (or `v*` tag) triggers [android-build.yml](.github/workflows/android-build.yml):
   - Runs all unit tests (`gradle testDebugUnitTest`).
   - Builds and signs the Release APK (`gradle assembleRelease`) with an auto-incremented `versionCode`.
   - Verifies the APK signature with `apksigner verify`.
   - Computes the SHA-256 digest, writes `version.json`, and publishes a **GitHub Release** (`latest`).
2. Inside the app, **`UpdateManager`** checks GitHub Releases automatically on launch (or via the top-bar update icon), downloads the signed APK, **verifies its SHA-256 checksum**, and launches Android's native installer for a 1-tap in-place update.

---

## Install & Run Your First Experiment

1. Download the latest signed **`kirex-netwatch-v*.apk`** directly from [GitHub Releases](https://github.com/kire2025/kirex/releases/latest) onto your Android 10+ phone and install it.
2. *(Optional for maximum DNS visibility)* Temporarily set **Settings → Network & internet → Private DNS → Off** during a test session so UDP/53 lookups are also logged.
3. Tap **Start** in Kirex NetWatch, then open the **Events** tab and tap **Spoke Trigger Word** (or **Placed Order**).
4. Lock your phone or browse normally, then export **Timeline CSV** or **Full JSON Bundle** to inspect every flow, upload byte count, tracker hit, and mic event before and after your marker.
