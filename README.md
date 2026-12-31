# AniSync Plus

<p align="center">
  <strong>An open-source Material 3 Expressive Android client for tracking, streaming, and reading anime, manga, light novels, and TV series/movies</strong>
</p>

<p align="center">
  <a href="https://www.android.com/"><img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=flat&logo=android&logoColor=white" alt="Platform"></a>
  <a href="https://developer.android.com/about/versions/oreo/"><img src="https://img.shields.io/badge/Min%20SDK-26-blue?style=flat" alt="Min SDK"></a>
  <a href="https://developer.android.com/jetpack/compose"><img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat&logo=jetpackcompose&logoColor=white" alt="Compose"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue?style=flat" alt="License"></a>
  <a href="https://github.com/Thunder-Emparor/AniSync-Plus/releases"><img src="https://img.shields.io/github/v/release/Thunder-Emparor/AniSync-Plus?include_prereleases&style=flat&logo=github&label=Release" alt="Latest Release"></a>
</p>

**AniSync Plus** (`com.anisync.plus`) is an independent, derivative open-source fork of [AniSync](https://github.com/Marco-9456/AniSync) (`Marco-9456/AniSync`), extending AniSync's offline-first Material 3 Expressive architecture with multi-tracker support, sandboxed extensions, built-in readers/video player, and background downloads.

> [!NOTE]
> AniSync Plus is not affiliated with AniSync (`Marco-9456`), AniList, Simkl, Kitsu, MyAnimeList, MangaBaka, or Shikimori. It installs separately under `com.anisync.plus` in compliance with the upstream GPLv3 license and trademark notice.

---

## Preview

| Discover | Library | Feed |
| :---: | :---: | :---: |
| <img src="docs/screenshots/discover.jpg" alt="Discover — trending anime and airing today"> | <img src="docs/screenshots/library.jpg" alt="Library — watching list with progress"> | <img src="docs/screenshots/feed.jpg" alt="Feed — global AniList activity"> |
| **Downloads** | **Extensions** | **Halo Switcher** |
| <img src="docs/screenshots/downloads.jpg" alt="Downloads — downloaded anime, manga and novels"> | <img src="docs/screenshots/extensions.jpg" alt="Extensions — CloudStream, Mihon and LNReader sources"> | <img src="docs/screenshots/halo-switcher.jpg" alt="Halo one-thumb switcher — content modes and trackers"> |

---

## Features

- **Halo: One-Thumb Switcher & Capability Mapping** — Switch content modes (**Anime**, **Manga**, **Novel**, **TV Series / Movie**) and tracking services (**AniList**, **Kitsu**, **MyAnimeList**, **MangaBaka**, **Shikimori**, **Simkl**) cleanly with one thumb, automatically adapting supported tabs.
- **Guest Mode ("Start without AniList")** — Jump straight into Extensions, Downloads, and alternate tracking providers without requiring an AniList login first.
- **Sandboxed Extension Engines** — Supports **CloudStream** (`.cs3` anime & TV/movie plugins), **Mihon** (internal read-only sandbox APK loading + system packages), and **LNReader** (QuickJS / WebView light & web novels) with custom `FilterList` bottom sheets and fuzzy title matching.
- **Built-in Readers & Video Player** — AnymeX-inspired details screen, native **Media3 ExoPlayer** (with gestures, ASS/SSA/VTT/SRT subtitles, speed/resize/audio tracks, landscape playback, and PiP), fast preloaded Manga Reader, and customizable Novel Reader.
- **Offline Downloads (Gopeed Engine)** — Multi-connection background download manager organizing Anime and Manga folders cleanly on device storage.
- **Full Community & Sync** — Feeds, forums, recaps, widgets, custom palettes, AMOLED dark theme, and automatic progress syncing.

---

## Downloads

Download APKs from the [GitHub Releases](https://github.com/Thunder-Emparor/AniSync-Plus/releases) page.

---

## License & Upstream Attribution

This project is licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).

- Upstream base project: [Marco-9456/AniSync](https://github.com/Marco-9456/AniSync) (GPLv3)
- Extension runtime & tracker inspiration: [Project-DeepSync/Yugen](https://github.com/Project-DeepSync/Yugen)
- UI & reader/player inspiration: [RyanYuuki/AnymeX](https://github.com/RyanYuuki/AnymeX)
- Download engine: [GopeedLab/gopeed](https://github.com/GopeedLab/gopeed)
