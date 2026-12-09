# AppSentinel

An Android app that shows **what other apps do when you are not using them**: how much data they move in
the background, which servers they contact, which files they create, delete or open in shared storage,
and which apps hold access that lets them watch other apps. Every app gets an explainable risk score.

Runs on Android 10+ (API 29), no root needed. Everything is analysed on the phone; there is no server.

## Download

Get the APK from the **[latest release](https://github.com/ak-karimzai/AndroidMonitor/releases/latest)**
(direct link: [AppSentinel-1.0.0.apk](https://github.com/ak-karimzai/AndroidMonitor/releases/download/v1.0.0/AppSentinel-1.0.0.apk),
2.6 MB, Android 10+). Download it on the phone, allow "Install unknown apps" for your browser or file manager
when asked, and open it. It is a test build signed with a debug key, not a Play Store release.

## What you see

| Screen | Contents |
|---|---|
| **Overview** | Apps needing review, total background data, risk-level distribution, "in use vs background" data chart (24 h / 7 days), biggest background users, live monitor status, recent alerts |
| **Apps** | Every app sorted by risk score, with search and filters (needs review, background data, trackers, special access, not from a store) |
| **App detail** | Score ring and "why this score" breakdown (every point has a sentence), a **24-hour timeline** comparing *when you had the app open* against *when it looked up servers* and *when it moved data*, data usage chart, servers contacted (trackers flagged), files it created, permissions and special access. Buttons to open its system settings or uninstall it, and a switch to block its lookups while it is in the background |
| **Network** | Live feed of DNS lookups per app with *Background*, *Screen off*, *Tracker* and *Blocked* tags; lookups-per-minute chart; tracker blocking |
| **Storage** | Files created/changed/deleted (with the app that made them) and files opened; per-hour chart split by screen on/off; which apps can read your shared files |
| **Access** | Apps holding accessibility, notification access, device admin, all-files access, usage access, overlay, install-apps, VPN, or the ability to list all installed apps, with a *Manage* shortcut for each |

Colour is consistent everywhere: **blue = while you were using the app, orange = in the background / screen off**.

## How it gets the data (and what it cannot see)

Android isolates apps from each other, so no regular app can look *inside* another app. AppSentinel uses
the official sources that do exist:

1. **Per-app traffic, foreground vs background** — `NetworkStatsManager` (needs *Usage access*). The system
   counts every app's bytes, split by foreground/background state, so this works with no VPN.
   Resolution is about 2 hours, the system's own bucket size.
2. **When you actually used each app** — `UsageStatsManager` events. Traffic while an app was never opened is
   a strong signal.
3. **Which servers each app contacts** — optional **local VPN that only carries DNS**. Its sole route is a
   fake DNS server address (`10.111.222.53`); all other traffic goes straight to the network as usual.
   Each lookup is attributed to the app with `ConnectivityManager.getConnectionOwnerUid`, tagged as
   foreground/background/screen-off, checked against a built-in list of 93 ad/analytics domains, then
   forwarded to your network's own DNS server (fallback 1.1.1.1 / 8.8.8.8). It can also answer tracker or
   per-app background lookups with NXDOMAIN to block them.
4. **Files** — the storage watcher listens to **MediaStore**, which tells which package created each file
   (`OWNER_PACKAGE_NAME`). With *All files access* it also uses **inotify** on DCIM, Pictures, Download,
   Documents… to see files being *opened*. Android never says which app opened a file, so those events show
   the app on screen at that moment as a clue only.
5. **Capabilities** — `PackageManager`, `AppOpsManager`, `AccessibilityManager`, `DevicePolicyManager` for
   granted permissions and special access.

Known limits, stated plainly:

- Apps using **Private DNS** set to a hostname, DNS-over-HTTPS inside the app, or hard-coded IPs bypass the
  DNS monitor. The app warns when Private DNS is set to a hostname.
- Only one VPN can be active, so the DNS monitor cannot run alongside another VPN.
- File *reads* through MediaStore or the system picker are invisible; inotify may not fire on every device
  (FUSE behaviour varies by vendor).
- The risk score means "worth reviewing", not "malware". Read the reasons and decide.

## Alerts

- Real time (DNS monitor on): an app contacts a tracker in the background; an app makes 40+ lookups in
  10 minutes with the screen off. Rate-limited per app.
- Every 30 minutes (WorkManager, works without the monitors): an app used more than 20 MB in the background
  while you never opened it; an app newly gained accessibility, notification access, device admin, usage
  access, all-files access, overlay or install permission.

## Build

Requirements: JDK 17 and the Android SDK (platform 35).

```bash
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. Install with:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Unit tests (DNS packet parsing/building and tracker matching):

```bash
./gradlew testDebugUnitTest
```

On first launch, grant **Usage access** (required). Turn on the Network monitor and Storage watcher from
their tabs when you want per-server and per-file detail.

> `QUERY_ALL_PACKAGES`, `PACKAGE_USAGE_STATS` and `MANAGE_EXTERNAL_STORAGE` need a declared justification on
> Google Play. For sideloading or private distribution nothing extra is needed.

## Project layout

```
app/src/main/java/com/appsentinel/
  SentinelApp.kt, MainActivity.kt      app entry, navigation
  data/                                repositories (apps, network stats, usage), Room DB, prefs, tracker list
  monitor/MonitorService.kt            foreground service: DNS-only VPN + storage watcher host
  monitor/Packets.kt                   IPv4/UDP/DNS parse & build
  monitor/StorageWatcher.kt            MediaStore observer + inotify
  monitor/ForegroundTracker.kt         which app is on screen right now
  risk/RiskEngine.kt                   explainable risk score
  work/                                periodic background scan, notifications
  ui/                                  Compose screens, charts (Canvas), view model
```
