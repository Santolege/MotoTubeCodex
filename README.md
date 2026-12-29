<p align="center">
  <img src="assets/icon.png" alt="MotoTubeCodex Logo" width="144" height="144">
</p>

<h1 align="center">MotoTubeCodex</h1>

<p align="center">
  <strong>Fast YouTube Client & Interactive Live-Streaming Studio for Android & Android Go Phones</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Version-v1.6.14-ff2e55?style=for-the-badge" alt="Version v1.6.14">
  <img src="https://img.shields.io/badge/Android-6.0%2B%20%7C%20Android%20Go-00e5ff?style=for-the-badge" alt="Android 6.0+ / Android Go">
  <img src="https://img.shields.io/badge/Languages-RU%20%7C%20UK%20%7C%20EN-7c4dff?style=for-the-badge" alt="RU | UK | EN">
  <img src="https://img.shields.io/badge/License-MIT-2ea043?style=for-the-badge" alt="MIT License">
</p>

<p align="center">
  <a href="https://github.com/Santolege/MotoTubeCodex/releases/download/v1.6.14/MotoTubeCodex-1.6.14.apk"><strong>⬇️ Download v1.6.14 APK</strong></a> ·
  <a href="downloads/SHA256SUMS.txt">SHA-256</a> ·
  <a href="#-installation">Installation</a> ·
  <a href="#-try-the-studio-offline">Offline Tests</a> ·
  <a href="#-youtube-live-stream-setup">Stream Setup</a> ·
  <a href="#-build-from-source">Build from Source</a>
</p>

---

**MotoTubeCodex** is a lightweight, ad-free YouTube client and full-featured RTMPS live-streaming studio tuned specifically for low-RAM ARM Android devices (tested extensively on **Motorola Moto E20 — Android 11 Go, 2 GB RAM, Unisoc T606**).

Stream in **720p / 1080p** with hardware encoding, automatic reconnection, adaptive bitrate, real-time multilingual **Neural TTS chat voiceover** (Russian, Ukrainian & English), **HD animated themes**, **interactive viewer games**, and an animated **91-frame Anime Cat companion** — all while keeping the phone cool (~26–30 °C) and memory usage low.

---

## ✨ What's New in v1.6.14 (24) — Live Viewer Counter, Funny TTS Nicknames & TLS Crash Guard

- **👁 Live Concurrent Viewer Counter**: Displays the current number of viewers watching your stream (`👁 N`) directly in the top Studio HUD bar next to the timer, pulled from the existing `/next` live stats poll every 9 seconds with zero extra network requests.
- **😂 Funny TTS Nicknames Toggle**: Optional switch in **Studio Settings (⚙️)** (*"😂 Шуточные прозвища к именам (прил. + сущ.)"*) that appends a random gender-matched humorous **adjective + noun** pair to each spoken author name in Russian, Ukrainian, or English (1,500+ combinations, proper language switching between EN nicknames and RU/UK comments, previewable offline via **Test Chat TTS**).
- **🛡️ Hardened RTMPS TLS Crash Guard**: Expanded `StreamHealth.isClosedTlsWrite()` / `TlsWriteGuard` to intercept all Ktor TLS socket aborts (`Software caused connection abort`, `Broken pipe`, `Connection reset`, `timed out`, `EOF`) so sudden Wi-Fi roaming or router drops trigger clean automatic reconnection instead of crashing the app.

## ✨ What's New in v1.6.13 (23) — Interactive Anime Cat Companion & New Brand Logo

- **🐱 New `NEW_YEAR_CAT` Animated Companion Theme (91 HD Hand-Crafted Frames)**:
  - **51 Unique Poses (`cat_atlas.png`, 8×7)** played via a **strict no-repeat shuffle-bag**: every active pose appears in completely random order with zero repeats until the full deck completes (skateboarding, sledding, building a snowman, tangled in Christmas lights, unwrapping gifts, playing guitar/drum/mic, reading, painting, cooking, eating ramen, catching butterflies/leaves, hiding in boxes/bags, and more).
  - **Chat-Reactive Behavior**: When chat is quiet, the cat peacefully alternates its idle set (curled up sleeping or grooming). As soon as a viewer writes a comment, the cat wakes up immediately and plays active animations for 45 seconds after the last message.
  - **Athletic Projectile Catching**: When viewers throw snowballs, tomatoes, zucchinis, bananas, or kisses, the cat leaps mid-air along a parabolic arc to catch them before they splat on the camera lens!
  - **👅 Dedicated 20-Frame Screen-Lick Event (`cat_lick_atlas.png`)**: Every ~10 minutes (`9–11 min`), independently of chat activity, the cat stands up, walks right up to the viewer growing to close-up scale, and licks the screen.
  - **💨 Dedicated 20-Frame Comical Puff Event (`cat_fart_atlas.png`)**: Every 15 minutes, independently of chat activity, plays an expressive 20-frame sequence at `2.5×` scale with slower comedic pacing (`950 ms/frame`) and a soft procedural sound effect.
  - **Zero-Overhead Memory Design for Android Go**: `cat_lick_atlas.png` and `cat_fart_atlas.png` are **lazy-loaded** only during their scenes and immediately `recycle()`d afterward (0 MB idle RAM). Verified on Motorola Moto E20: **26.5 °C**, **~5–6% total CPU**, **678 MB free RAM**, zero GC drops.
- **🎨 New Brand Logo & App Icon**: Refreshed glassmorphic neon-wave Play/Live icon across all Android `mipmap-*` densities and repository documentation.
- **✨ Instant Studio Previews**: Added **👅 Кот лижет экран / Cat licks screen** and **💨 Кот пукнул / Cat farted** buttons inside **Themes → ✨ Тест эффектов**.

---

## 🎯 Key Features

| Category | Capabilities |
| --- | --- |
| **📺 Ad-Free YouTube Client** | Fast native InnerTube playback with session client caching, category chips, search, and low-RAM `RGB_565` thumbnail decoding. |
| **🎥 Live Streaming Studio** | Camera & Screen RTMPS streaming up to 1080p, hardware AAC 48 kHz (with optional `BUFFER 44.1 kHz` toggle), BRB privacy mode, local MP4 test recording, adaptive bitrate, and automatic reconnect. |
| **🗣️ Neural Multilingual Chat TTS** | Auto-selects Google Neural HD voices (`ru-RU`, `uk-UA`, `en-US`) with instant local fallback; detects nickname and comment languages separately, strips leading `@`, normalizes RU/UK stress, waits for mic silence (VAD), and retains a 90s zero-drop queue. |
| **🎨 HD Animated Themes** | **🐱 New Year Cat**, **❄️ Interactive Snowdrift** (wave hand to clear snow!), **🎄 Festive Branches & Snowfall**, **🔥 Neon / Fire** — all zero-allocation HD cached renderers with automatic thermal throttling protection. |
| **🎮 Viewer Interactive Games** | **7 Likes Milestones** (`25 → 200` likes: juggling snowman, twerking skating snowman, dancing tree, Father Frost, Snow Maiden, reindeer sleigh, fireworks parade), **Live Likes Goal Bar**, **Tap-to-Pin Comment** lower-third card, **👑 Stream MVP Crown**, and chat throwables (**❄️ Snowball**, **🍅 Tomato**, **🥒 Zucchini**, **🍌 Banana**, **🎆 Fireworks**, **🧊 Freeze Glass**, **💋 Camera Kiss**). |
| **🌍 Full Localization** | Russian (`RU`), Ukrainian (`UK`), and English (`EN`) across UI, studio dialogs, badges, and TTS. |

---

## 📲 Installation

### On Android (Direct)
1. Download **[MotoTubeCodex-1.6.14.apk](https://github.com/Santolege/MotoTubeCodex/releases/download/v1.6.14/MotoTubeCodex-1.6.14.apk)** (or from the [GitHub Releases](https://github.com/Santolege/MotoTubeCodex/releases) page).
2. Open the APK on your phone and allow installation from your browser/file manager.
3. Package ID is `com.santolege.mototubecodex` (installs cleanly alongside other YouTube apps).
4. Open the app, tap **Live** to enter the studio, and grant Camera & Microphone permissions.

<details>
<summary><strong>💻 Install from a Windows PC over USB (ADB)</strong></summary>

1. Install Android SDK Platform Tools (`adb` in `PATH` or `ANDROID_HOME`).
2. Enable **USB Debugging** on your phone and connect it via USB.
3. Place [Install-MotoTubeCodex.cmd](downloads/Install-MotoTubeCodex.cmd) and `MotoTubeCodex-1.6.14.apk` in the same folder and verify the hash against [SHA256SUMS.txt](downloads/SHA256SUMS.txt):

```powershell
Get-FileHash .\MotoTubeCodex-1.6.14.apk -Algorithm SHA256
adb devices
adb -d install -r .\MotoTubeCodex-1.6.14.apk
```

Or simply double-click `Install-MotoTubeCodex.cmd` to install and launch automatically.

</details>

---

## 🧪 Try the Studio Offline

You can test every camera, microphone, TTS, and overlay feature without starting a live broadcast:

| Action in Studio | What Happens |
| --- | --- |
| Tap **TEST** | Records a local MP4 clip in cache; tap again to stop and play back with full overlay & audio check. |
| Hold **TEST** (1 sec) | Plays 3 multilingual sample chat comments through Neural TTS (hold again to cancel). |
| **Themes (🎨) → 🎉 Тест лайков** | Preview any of the 7 winter milestone celebrations (`25` to `200` likes). |
| **Themes (🎨) → ✨ Тест эффектов** | Trigger **❄️ Snowball**, **🍅 Tomato**, **🥒 Zucchini**, **🍌 Banana**, **🎆 Fireworks**, **🧊 Freeze Glass**, **💋 Kiss**, **👑 MVP Crown**, **💬 Pin Comment**, **👅 Cat licks screen**, or **💨 Cat farted** on demand! |
| Hold **Bitrate Panel** (while idle) | Runs a 60-second Wi-Fi gateway latency & signal diagnostics check. |

---

## 📡 YouTube Live Stream Setup

1. Open **Studio Settings (⚙️)**. Recommended starting profile for Android Go phones: **720p @ 24 fps, 2,000 kbps** (or **1080p @ 24 fps** on strong Wi-Fi; drop to 480p on weak networks).
2. Open YouTube Studio, create/select your broadcast, and use automatic detection or paste your **RTMP URL / Stream Key** and **Chat Video ID**.
3. Enable **Chat Voiceover (TTS)** — install Russian, Ukrainian, and English voices in Android TTS settings for automatic Neural HD voice selection.
4. Pick a theme (**Themes 🎨**) and enable **Interactive Games**:
   - Viewers trigger effects with **❤️ likes** or chat keywords: `снег / сніг / snow / ❄️`, `помидор / помідор / tomato / 🍅`, `кабачок / zucchini / 🥒`, `банан / banana / 🍌`, `салют / fireworks / 🎆`, `мороз / лёд / freeze / 🧊`, `поцелуй / kiss / 💋`.
   - Tap any message in the Studio chat list to **pin it on stream** for 12 seconds.
5. Tap **GO LIVE** when ready and verify the feed in YouTube Studio.

> **Security Note**: Never share your RTMP stream key, session cookies, or screenshots containing them in public issues.

---

## 📜 Release History

<details>
<summary><strong>v1.6.12 (22) — Live-Verified Fixes, Neural TTS & Viewer Interactive Pack</strong></summary>

- Fixed live-stream HD overlay disappearing on Live RTMPS / Test / MP4 (`OverlayFilter.release()` GL reset + re-bind). Verified live in a 1h 37m broadcast (`errors=0`, `dropped=0`, `driftMs=0`, `29.5 °C`, `603–654 MB` free RAM).
- Fixed `Recording.kt` false-rejecting real Moto E20 MP4s with standard negative `elst` audio preroll.
- Upgraded `ChatTtsController` to Google Neural HD voices (`ru-ru-x-rud-network`, `uk-ua-x-hfd-network`), RU/UK stress normalization, 90s local arrival queue, and zero mid-comment aborts.
- Added Live Likes Goal Bar, Tap-to-Pin Comment, Stream MVP Crown, and 🍅/🥒/🍌/🎆/🧊/💋 interactive chat effects.

</details>

<details>
<summary><strong>v1.6.11 (21) — Architecture Cleanup & Full Studio Localization</strong></summary>

- Extracted `ChatTtsController` (~260 lines) out of `StreamStudioActivity`.
- Complete RU / UK / EN localization for studio controls, themes, dialogs, and on-stream badges.

</details>

<details>
<summary><strong>v1.6.10 (20) — Android Go RAM Protection & Audio Mode Toggle</strong></summary>

- Added `onTrimMemory` / `onLowMemory` Glide cache release in `MotoTubeApp` and `480×270 RGB_565` feed thumbnails (~70% less thumbnail RAM).
- Added optional `BUFFER 44.1 kHz` vs `CLOCK 48 kHz` audio timestamp toggle in Stream Settings.

</details>

<details>
<summary><strong>v1.6.9 (19) — Android Go Speed & Zero-Allocation HD Renderer</strong></summary>

- Pre-rendered 64×64 HD snowflake sprites, cached frosted-glass badge, cached screen-space `LinearGradient` shaders, and reusable `Path`s (cut Moto E20 render cost from 12–18 ms down to 5–6 ms).
- Per-session InnerTube client reuse for faster video startup, in-place category chip styling, and automatic stale `test_stream_*.mp4` cleanup.

</details>

<details>
<summary><strong>v1.6.8 (18) and earlier (1.6.1 – 1.6.7)</strong></summary>

- See [RELEASE-1.6.8.md](RELEASE-1.6.8.md) for the v1.6.8 recovery, adaptive bitrate, thermal throttling, and instrumentation details.
- v1.6.7 added all 7 winter like milestones (`25`–`200` likes).
- v1.6.6 unified monotonic 48 kHz AAC clock across camera, test, recording, and screen streaming.
- v1.6.3–1.6.5 added BRB privacy mode, Wi-Fi latency diagnostics, and live status monitoring.

</details>

---

## 🛠️ Build from Source

The Android UI, camera, and player are written in **Kotlin**, while **[Rust](core.rs)** handles voice routing, overlay timing, and audience reactions (prebuilt `armeabi-v7a` and `arm64-v8a` `.so` libraries are included).

**Requirements**: JDK 17, Gradle 8.10.2, Android SDK 35 (`ANDROID_HOME`).

```powershell
git clone https://github.com/Santolege/MotoTubeCodex.git
cd MotoTubeCodex
.\build.ps1 -Candidate -Offline -Checks -Package
```

- `-Checks`: Runs Kotlin unit tests, rebuilds & byte-verifies the Rust native libraries (`core.rs`), and executes Python host tests.
- `-Package`: Produces the versioned APK, `SHA256SUMS.txt`, USB installer bundle, and source ZIP in `build/dist/`.
- To rebuild Rust libraries manually (requires Android NDK 27.2.12479018 & `rustc`): run `.\native.ps1`.

---

## 👤 Author & License

Created by **[Santolege](https://github.com/Santolege)** · Released under the **[MIT License](LICENSE)**.
MotoTubeCodex is an independent continuation of MotoTube with full Git history preserved.
