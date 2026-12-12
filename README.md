# KUKATEL

An Android TV client for browsing and watching movies and series.

KUKATEL has **no content and no built-in sources**. The catalog comes from [TMDB](https://www.themoviedb.org/),
and playback sources are **modules** (Stremio addons) that you add yourself.
No account, no telemetry, everything is stored locally on the TV.

> **Legal notice.** KUKATEL does not contain, host or link to any content. Modules are provided by third parties;
> you are solely responsible for them and for how you use them.
>
> This product uses the TMDB API but is not endorsed or certified by TMDB.

## Features

- **Home** with TMDB rows (trending, popular, top rated, upcoming) and rows from your modules' catalogs.
  Rows can be reordered and hidden. The focused title shows a larger preview with backdrop, description and rating.
- **Continue watching**, plus the system Android TV *Play Next* row.
- **Detail**: backdrop, description, genres, cast, TMDB rating (and an optional ČSFD rating), seasons and episodes
  with watched marks.
- **Modules**: add by `manifest.json` URL. Supports the Stremio addon protocol (`catalog`, `meta`, `stream`,
  `subtitles`; types `movie` / `series`; IMDb `tt…` ids). Enable/disable, reorder, remove, check availability.
- **Source picker**: all streams from all modules in one list, sorted by your playback preferences. Quality
  (2160p/1080p/720p), HDR/Dolby Vision, codec (HEVC/AVC/AV1), audio (Atmos, TrueHD, DTS, DD+, DD, 7.1/5.1/2.0),
  language and size are shown as tags.
- **Player**: Media3 ExoPlayer by default and libVLC as a fallback (it takes over automatically when ExoPlayer
  cannot play a stream, e.g. MKV with DTS/TrueHD). Seek with preview, audio and subtitle selection (including
  subtitles from modules), resume position, *next episode* countdown, stream info. Fully usable with a D-pad.
- **Watchlist and notifications**: follow a title; a background check tells you about new episodes or when a
  source appears. **Calendar** of upcoming episodes and releases.
- **Search** across TMDB and module catalogs, with voice search where the device supports it.
- **Settings**: language (en / cs / sk, independent of the system), playback preferences, ratings, home rows,
  TMDB token, clear cache and history, export / import of all settings as JSON, optional update check.
- **Set up from your phone**: the TV starts a small web server on your local network and shows a QR code.
  Scan it to paste the TMDB token or a module URL, or to export / import settings, without a TV keyboard.
  The server runs only while that screen is open, and every request needs a random key from the QR address.

Not supported: torrents (streams that only provide an `infoHash`). Only streams with a direct `http(s)` URL are shown.

## Requirements

- An Android TV / Google TV device or emulator, Android 7.0 (API 24) or newer.
- A free TMDB account for the *API Read Access Token*.

## Install on a TV (sideload)

1. Download `KUKATEL-vX.Y.Z.apk` from the [Releases](../../releases) page.
2. Install it on the TV, using one of:
   - **adb**: `adb connect <tv-ip>:5555` then `adb install KUKATEL-vX.Y.Z.apk`
     (enable *Developer options → USB/Network debugging* on the TV first),
   - **a file manager app or "Downloader"** on the TV (allow *Install unknown apps* for it),
   - a USB stick.
3. Open KUKATEL from the app list.

To update, install the newer APK over the old one; your data stays.

## First run

1. Pick a language.
2. Create a free account at <https://www.themoviedb.org/settings/api>, copy the **API Read Access Token**
   (the long one, not the short API key) and paste it. Type it on the TV or scan the *Set up from your phone*
   QR code and paste it there.
3. Optionally add your first modules (same options). You can do this later from **Modules** on the home screen.

## Adding modules

A module is the URL of a Stremio addon, ending in `manifest.json`
(`stremio://…` links also work). Open **Modules**, paste the URL and press **Add**.
Open a title, choose **Choose source** (or an episode), and the sources of all enabled modules are listed.
Hold OK on an episode to mark it watched.

Which modules to use is your decision and your responsibility.

## Privacy

- No account, no analytics, no crash reporting. Everything is stored on the device.
- Network requests go to TMDB (catalog and images), to your modules, and optionally to csfd.cz (ČSFD rating) and
  api.github.com (update check). The TMDB token is only ever sent to TMDB, never to modules.
- ČSFD has no official API. KUKATEL reads its public pages politely and shows a rating only when that works;
  it does not try to get around bot protection, so the rating may be missing. It can be turned off in Settings.

## Build from source

Requirements: JDK 17 and the Android SDK (platform 35, build-tools 35). Android Studio works out of the box.

```bash
./gradlew testDebugUnitTest assembleDebug     # APK in app/build/outputs/apk/debug/
./gradlew installDebug                        # to a connected TV or emulator
```

Optional Gradle properties:

| Property | Meaning |
|---|---|
| `-PgithubRepo=owner/repo` | Repository whose Releases are checked for updates. Empty (default) hides the update check. |
| `-PappVersionName=1.2.3`, `-PappVersionCode=12` | Override the version (CI sets them from the tag). |

Environment variable `KUKATEL_BUILD_DIR` moves the build output elsewhere. Useful if the project lives in a folder
synced by iCloud or Dropbox, which can corrupt build output.

## Releasing

GitHub Actions (`.github/workflows/build.yml`):

- every push and pull request runs the unit tests and uploads a **debug APK** as a workflow artifact;
- pushing a tag `v*` (for example `v1.0.0`) builds a **signed release APK** and attaches it to a GitHub Release.

One-time setup of the signing key:

```bash
keytool -genkeypair -v -keystore release.jks -alias kukatel -keyalg RSA -keysize 4096 -validity 10000
base64 -i release.jks | pbcopy        # macOS; on Linux: base64 -w0 release.jks
```

Add these repository secrets (*Settings → Secrets and variables → Actions*):

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | the base64 of `release.jks` |
| `KEYSTORE_PASSWORD` | the keystore password |
| `KEY_ALIAS` | `kukatel` (or what you chose) |
| `KEY_PASSWORD` | the key password |

Keep `release.jks` safe and out of git (it is in `.gitignore`). Losing it means you can no longer publish updates
that install over existing installs.

Then: `git tag v1.0.0 && git push origin v1.0.0`.

Without these secrets a tag still produces an APK, but signed with a throwaway key and published as a
**pre-release**. That is fine for trying the app, but such an APK cannot be updated in place by a later properly
signed release (uninstall it first).

## Project layout

```
app/src/main/java/sk/kukatel/tv/
  data/      TMDB client, Stremio protocol, stream parser, Room database, settings, local web server, backup
  di/        Hilt module
  ui/        Compose for TV screens: home, detail, search, modules, sources, player, calendar, settings, wizard
```

Stack: Kotlin, Jetpack Compose for TV, Hilt, Coroutines/Flow, OkHttp + Retrofit + kotlinx.serialization, Coil,
Room, DataStore, WorkManager, Media3 ExoPlayer, libVLC, NanoHTTPD, ZXing.

## Third-party notices

TMDB data and images: this product uses the TMDB API but is not endorsed or certified by TMDB.
libVLC is licensed under LGPL 2.1+; the other libraries are Apache 2.0 or similar.
