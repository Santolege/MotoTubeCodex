<p align="center">
  <img src="assets/MotoTubeCodex.svg" alt="MotoTubeCodex logo" width="120" height="120">
</p>
<h1 align="center">MotoTubeCodex</h1>
<p align="center">Watch YouTube, test your camera and microphone, and stream from an Android Go phone.</p>
<p align="center">
  <a href="downloads/MotoTubeCodex-1.6.7.apk"><strong>Download the v1.6.7 test APK</strong></a> ·
  <a href="downloads/SHA256SUMS.txt">SHA-256</a> ·
  <a href="#install-on-android">Installation</a> ·
  <a href="#build-from-source">Build instructions</a> ·
  <a href="LICENSE">MIT license</a>
</p>

MotoTubeCodex is an unofficial YouTube client and streaming studio for ARM Android phones. It reads chat aloud in English, Russian and Ukrainian so you can follow the conversation while your hands are busy. You can try the camera, microphone and sample comments without starting a broadcast.

**Tested on a Motorola Moto E20 running Android 11 Go.** The home feed, local recording, playback, speech preview and snowman animation were tested on this phone. Live publishing, automatic YouTube Studio setup and reactions to real viewers still need a live test. Some controls and messages appear in Russian.

## Version 1.6.7 (17)

Open Studio, then Themes and Test likes to preview any celebration. Previews enable interactive games and appear in the outgoing camera feed if live. They do not mark milestones as played.

| Likes | Winter celebration |
| --- | --- |
| 25 | A snowman juggles three snowballs |
| 50 | The original skating snowman dances for seven seconds |
| 75 | A dancing tree lights up its ornaments |
| 100 | Father Frost tosses wrapped gifts |
| 125 | The Snow Maiden spins in a ring of stars |
| 150 | A reindeer pulls a sleigh of presents |
| 200 | The whole parade celebrates with fireworks |

Enable interactive games and set the chat video ID. Exact counts unlock each scene once per video. Multiple milestones play in order, including after a jump in likes. Pending scenes wait during BRB.

## Version 1.6.6 (16)

- Camera, local test, standalone recording and screen streaming use a shared monotonic clock with 48 kHz AAC. The previous audio timestamp accumulator was vulnerable to rounding errors during long broadcasts.
- AV logs report the latest encoded timestamps, mean video minus latest audio timestamp and peak absolute difference in milliseconds. These measure encoder timing, not physical lip sync or playback on YouTube.
- Memory logs show available system memory, managed and native heap allocations. Under memory pressure, animated overlays slow down and adaptive video targets decrease. Recent chat ID sets are bounded. Stopping a broadcast releases queued network frames when no local recording is running.
- A local test uses a new cache file and leaves the previous version's test file intact. Verify a long private stream before relying on the update.

## Version 1.6.5 (15)

- While idle, hold the bitrate panel for a 60-second Wi-Fi check. Hold again to stop. It uses the same high-performance Wi-Fi lock as camera and screen streaming. This can increase battery drain. No video is sent by this check.
- The panel shows local gateway latency and unanswered probes over up to ten recent samples. If unavailable, WiFi shows signal in dBm. A router can ignore ping. The log includes battery temperature in tenths of a degree Celsius, Android thermal status, queue depth and encoder target.
- Enable adaptive bitrate to reduce the video target by 30% on persistent congestion, heat or stalls. Stable delivery allows gradual recovery up to the configured target. Network throughput can briefly exceed the encoder target.
- Persistent backlog or eight seconds without video or throughput triggers reconnection. Initial connection timeout is 13 seconds.

## Version 1.6.4 (14)

- Before starting, set the chat video ID to the current YouTube broadcast. The monitor reads it once at startup. YT LIVE requires outgoing frames, bitrate and a live player response for that ID. RTMP · YT? means the public status is unverified. This is not a Studio ingest health check.
- The timer pauses after five seconds without video or bitrate. A ten-second stall triggers recovery with up to five retries. Two consecutive end timestamps after a live response stop the stream.
- Camera mode shows a warning, vibrates and uses speech when available. Screen sharing uses vibration, a toast and a notification during streaming.
- Tap the offline status for recent local events. Hold it to simulate a timeout without publishing. The log excludes stream keys, URLs and chat messages.

## Version 1.6.3 (13)

- BRB mutes camera video and audio independently of theme changes. It also locks the microphone and filter controls until you resume.
- Recording, camera streaming and screen sharing now check for conflicting modes. Screen authentication failures stop the service.
- Changing chat clears pending speech. Removing the chat ID stops polling. The 50-like celebration waits for BRB to end and remembers the video ID.
- Compact like counts are treated as estimates. Only exact count changes trigger individual snowballs.
- The audio selector preserves 64 kbps. Local recording reports its actual file path.

Offline checks on Moto E20 covered the BRB controls and recording locks. Screen streaming, live chat and the outgoing RTMP feed still require live validation.

## Install on Android

1. Download the APK above on your phone. This test build uses a development signature.
2. Open the APK and follow the Android installation prompts. MotoTubeCodex uses the package ID `com.santolege.mototubecodex`, so you can keep the original MotoTube installed.
3. Open the app to browse or search for videos. Select **Live** to enter the studio and grant camera and microphone access when prompted.

<details>
<summary><strong>Install from a Windows PC over USB</strong></summary>

Install Android SDK Platform Tools. Put `adb` on your PATH or set `ANDROID_HOME` to your Android SDK folder. Enable USB debugging on your phone, connect it by USB and approve the prompt for your computer.

Save the [Windows installer script](downloads/Install-MotoTubeCodex.cmd) and APK in the same folder. Open PowerShell there and check the file hash against [SHA256SUMS.txt](downloads/SHA256SUMS.txt).

~~~powershell
Get-FileHash .\MotoTubeCodex-1.6.7.apk -Algorithm SHA256
adb devices
~~~

With one phone listed as `device`, run the installer script to install and open the app. If you see `unauthorized`, unlock the phone and check the USB debugging prompt. To install manually, run the following command.

~~~powershell
adb -d install -r .\MotoTubeCodex-1.6.7.apk
~~~

</details>

## Try the studio offline

| Control | What happens |
| --- | --- |
| Tap **TEST** | Records a local clip. Tap the same button to stop and choose playback. Each test replaces the previous clip in the app cache. |
| Hold **TEST** for one second | Plays three sample comments. Hold again to cancel. Stop recording and streaming before you try this. |
| Open **Themes** and select **🎉 Тест лайков** and choose 50 | The snowman dances for seven seconds and skates away. |
| Select **❄️ ТЕСТ СНЕЖКА** (snowball preview) | A snowball hits the camera. |

For speech playback, install English, Russian and Ukrainian voices in your Android text-to-speech settings. The app selects a language for the name and the comment separately, skips the leading `@` and pauses for one second before reading the message. It waits 4.5 seconds between comments. Short names that share the same alphabet can be misclassified.

## Set up a YouTube stream

1. Open studio settings. Start with **720p at 24 fps and 2,000 kbps**. Try 480p if frames drop.
2. Open YouTube Studio and select the intended broadcast. Check its visibility. Try automatic setup or enter the stream destination and key manually if detection fails.
3. Connect chat using the YouTube video ID. Enable chat speech to hear comments. The app waits for 1.5 seconds of microphone silence or a maximum of five seconds before reading.
4. Choose a theme and enable interactive games. Viewers can send ❤️, ❄️, `snow`, `снег` or `сніг` to trigger snowballs. In the snowdrift theme, wave a hand to clear the snow. It starts building up again ten seconds after you clear it.
5. Press **GO LIVE** inside the studio only when ready to transmit. Check the incoming feed in YouTube Studio. When finished, stop the stream in the app and verify that the broadcast has ended on YouTube.

Automatic setup and chat depend on YouTube's web interface. Never share stream keys, session cookies or screenshots containing them in an issue.

## Build from source

The Android UI, camera and player use Kotlin. [Rust](core.rs) handles voice selection, overlay timing and audience reactions. On low-memory devices, standalone reactions use a 432 × 768 portrait layer and winter themes use up to 540 × 960. The app adjusts animation timing based on rendering cost and device temperature without changing the camera resolution.

Use JDK 17, Gradle 8.10.2 and Android SDK 35. Set `ANDROID_HOME` to your SDK directory. The repository includes native libraries for `armeabi-v7a` and `arm64-v8a`, so the Android build can use them directly.

~~~powershell
git clone https://github.com/Santolege/MotoTubeCodex.git
cd MotoTubeCodex
gradle :app:assembleDebug
~~~

Find the debug APK at `app/build/outputs/apk/debug/app-debug.apk`. Android requires matching signing keys for in-place updates. Your local debug build may use a different key from the downloadable APK.

### Windows build and checks

Run these commands from the repository root in PowerShell.

~~~powershell
.\build.ps1
.\build.ps1 -Offline -Checks -Package
~~~

The script uses a sibling `android-tools` directory containing `jdk-17`, `gradle-8.10.2` and `sdk` (Android 35 and Build Tools 35.0.0). Use `-ToolRoot` to specify another directory with the same layout. The script cleans the Gradle build, assembles a debug APK and verifies its signature. Gradle resolves dependencies through its own cache and configured repositories. Use `-Offline` only after dependencies are cached.

- `-Checks` runs the three Kotlin suites and the Windows Rust host tests. The latter need Python 3 and a local `tools/moto.dll` built from the current Rust source. Rebuild this DLL after changing Rust. It is excluded from Git and the source archive.
- `-Package` uses Python 3 to write the versioned APK, checksum, USB installer bundle and source ZIP to `build/dist/`. Copy any files you want to keep before the next clean build. Published downloads are left untouched.

### Rebuild the Rust libraries on Windows

Install Android NDK 27.2.12479018 under your SDK and put rustc 1.100.1 on your PATH. The [native build script](native.ps1) uses experimental Rust features and calls the NDK linker directly. Run it from the repository root in a separate PowerShell session.

~~~powershell
.\native.ps1
gradle :app:assembleDebug
~~~

The [host tests](tests.py) require a Windows build of `core.rs` named `moto.dll` with the JNI functions exported. The Android build script produces only the ARM libraries.

## Project history

Created by [Santolege](https://github.com/Santolege). MotoTubeCodex is an independent fork of [MotoTube 1.5.0](https://github.com/Santolege/MotoTube/tree/28460e2fb16480bf961f7246a36f529d42e4a646) with the original Git history preserved. GitHub lists it as a standalone repository.

Versions 1.6.1 and 1.6.2 added the speech preview, replaced idle speech queue polling with event notifications and made snow accumulation depend on elapsed time. The [v1.6.2 source tree](https://github.com/Santolege/MotoTubeCodex/tree/v1.6.2) corresponds to Android version code 12.
