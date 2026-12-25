# Kirex NetWatch (Android)

An on-device, no-root Android passive network monitor built in Kotlin. It records **which app** connected to **which server** and **at what exact moment**, stores the timeline locally in SQLite (Room), and exports to **CSV** or **JSON** for research.

## How It Works (100% Local — No External VPN Server)

1. **Local TUN Capture (`NetWatchVpnService`):** Uses Android's built-in `VpnService` to route IPv4 traffic (`0.0.0.0/0`) into a local on-device TUN interface. No traffic is ever sent to a third-party VPN server.
2. **Per-App Attribution (`AppResolver`):** On Android 10+ (API 29+), calls `ConnectivityManager.getConnectionOwnerUid(...)` the moment a connection opens, then resolves the UID to the human-readable app name and package name via `PackageManager`.
3. **Domain Extraction (`packet/`):**
   - **TLS SNI (`TlsSniParser`):** Extracts hostnames (e.g., `analytics.tiktok.com`, `graph.facebook.com`) from HTTPS TLS ClientHello handshakes without breaking or decrypting TLS.
   - **DNS Queries & Responses (`DnsParser` + `DnsCache`):** Logs DNS lookups (UDP port 53) and caches `IP -> Domain` mappings (preserving the originally queried hostname across CNAME chains) to label subsequent UDP/QUIC and non-SNI connections.
   - **HTTP Host (`HttpHostParser`):** Extracts `Host:` headers on plaintext HTTP traffic.
4. **Passive Forwarding (`PacketForwarder`):** Relays TCP and UDP traffic over protected sockets (`VpnService.protect(...)`) so apps keep working normally while connections are logged.

## Project Structure

```text
app/src/main/java/com/kirex/netwatch/
├── packet/
│   ├── IpV4Packet.kt        # IPv4 parsing, checksums, TCP/UDP packet builders
│   ├── TcpHeader.kt         # TCP header parser & flags
│   ├── UdpHeader.kt         # UDP header parser
│   ├── DnsParser.kt         # DNS query + compressed response A-record parser
│   ├── DnsCache.kt          # TTL-bounded IP -> domain cache
│   ├── TlsSniParser.kt      # TLS ClientHello SNI hostname extractor
│   └── HttpHostParser.kt    # Plaintext HTTP Host header extractor
├── attribution/
│   └── AppResolver.kt       # UID lookup via ConnectivityManager + PackageManager
├── vpn/
│   ├── PacketForwarder.kt   # NIO Selector TCP/UDP relay + logger
│   └── NetWatchVpnService.kt# Foreground VpnService lifecycle
├── data/
│   ├── ConnectionLogEntity.kt
│   ├── ConnectionLogDao.kt
│   ├── AppDatabase.kt
│   └── LogExporter.kt       # RFC-4180 CSV & JSON exporters
└── ui/
    ├── MainActivity.kt
    ├── MainViewModel.kt
    └── NetWatchScreen.kt    # Jetpack Compose live feed, filters & export UI
```

## Build & Install

### Option A: GitHub Actions (No Local Android SDK Needed — Recommended)
This repo includes [android-build.yml](.github/workflows/android-build.yml) which automatically runs all unit tests and builds a ready-to-install APK on GitHub's runners:

1. Push this project to a GitHub repository (`main` branch).
2. Open the **Actions** tab on GitHub → click the latest **Build Android APK** run.
3. Download the **`kirex-netwatch-debug-apk`** artifact, unzip `kirex-netwatch-debug.apk`, transfer it to your Android 10+ phone, and install it.
4. *(Tip for direct phone downloads without unzipping)*: Push a version tag like `git tag v1.0.0 && git push origin v1.0.0` — GitHub Actions will create a **Release** with `kirex-netwatch-debug.apk` directly downloadable on your phone's browser.

### Option B: Android Studio
1. Open `/home/KIREX/Projects/kirex` in **Android Studio** (Ladybug / 2024.2+ with JDK 17).
2. Let Gradle sync download dependencies and Android SDK 35.
3. Connect your Android 10+ phone with **USB Debugging** enabled and click **Run**.

### Option C: Local Command Line (if Android SDK + Gradle are installed)
```bash
export ANDROID_HOME=/path/to/Android/Sdk
gradle wrapper --gradle-version 8.10.2
./gradlew testDebugUnitTest
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Research Tips for Maximum Visibility

- **Disable Android Private DNS during tests** (*Settings → Network & internet → Private DNS → Off*): When Private DNS (DNS-over-TLS, port 853) is on, Android hides DNS queries inside TLS to `netd`. Turning it off during a test session lets NetWatch capture UDP/53 DNS queries and resolve QUIC/UDP (port 443) domains via `DNS_CACHE`. (HTTPS TCP domains are always captured via `TLS_SNI` regardless.)
- **Keep the screen locked overnight:** Leave capture running for 1–2 hours with the phone idle, then export to CSV/JSON to see which apps silently wake up and phone home to tracking domains.
- **Note on Android VPN slot:** Android only allows one active VPN app at a time, so turn off any other VPN while running a capture session.
