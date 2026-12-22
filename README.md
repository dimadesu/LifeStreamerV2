# LifeStreamerV2

LifeStreamer is an Android app designed for IRL live streaming.

For original (stable) LifeStreamer (version 1) go here https://github.com/dimadesu/LifeStreamer.

LifeStreamerV2 (major version 2.x.x) repo is a place to take risks and try crazy experiments without affecting v1.

![LifeStreamerV2 screenshot](docs/LifeStreamerV2-screenshot.png)

Share ideas or report issues in Discord https://discord.gg/2UzEkU2AJW or create Git issues.

## How to install

### Option 1. Google Play Store releases via alpha testing

LifeStreamerV2 app can be installed from from Google Play Store via alpha testing releases. Currently it's registered as a completely separate app from the original LifeStreamer (v1).

#### Why?

LifeStreamerV2 hasn't been approved for public releases (production) on the Play Store yet.

The requirement for publishing to production is for at least 12 users to have app installed for 2 weeks.

#### How to become an alpha tester

- Send me your email associated with your Google Play Store account to dimadesu@gmail.com or DM me in Discord. I'll add it to the list of alpha testers.
- After I've added you as a tester, visit this link to become a tester https://play.google.com/apps/testing/com.dimadesu.lifestreamer.v2 and download the app.

#### Benefits of becoming an alpha tester

- Automatic updates when new versions come out (compared to GitHub releases).
- You're helping with development as I'll have access to crash logs, statistics per device, etc.
- You're helping to eventually make an an app publicly available for everyone via Google Play Store.

### Option 2. GitHub releases

LifeStreamerV2 .apk files are published publicly as GitHub releases.

You can have both v1 and v2 apps installed at the same time. They should be independent (for the most part) and not affect each other.

- Open https://github.com/dimadesu/LifeStreamerV2/releases on the device that you want to install it on
- Download .apk file
- Install
- Enjoy!

## LifeStreamerV2 new features on top of v1

- Reimagined UI:
  - Main screen buttons grouped into categories: VIDEO, AUDIO, ENDPOINT.
  - Separate settings screen removed. All settings are available on the main screen.
- Android camera video source:
  - Dual camera support for Android cameras with picture-in-picture (PIP) and split view layouts.
  - Extra options for Android camera video source:
    - Stabilisation: OIS, EIS, OFF.
    - Noise reduction.
  - Background mode improved:
    - No more video/audio stuttering or interruptions for published stream when app goes to/from background with Android camera source.
- Switching video sources:
  - Reduce stuttering and frame freezes during transition.
  - Blur transition on video source switch.
  - Allow switching to USB camera source without a device connected.
- Force video sources to render at 60 fps and more. UI toggle is called "Render all video sources at the configured video encoder FPS".
- Adds built-in RTMP / SRT server (MediaMTX).

## The vision for v1

Original LifeStreamer (v1) is supposed to be as small as possible, to be very stable and reliable.

I was always hesitant to endlessly add more features to it.

LS v1:
- Inputs: various video/audio sources
- Input switcher
- Video/audio monitor
- Outputs: RTMP/SRT/SRTLA with adaptive bitrate.
- Keep modifications to StreamPack SDK to the minimum.

A lot of people already use it and, in a way, it's perfect and complete as it is. It is sort of in a maintenance mode. I don't want to add any major changes to it for now.

I plan to do a long term maintenance on v1 and keep updating it when new Android versions come out. It's easier to manage (test and fix) when there is less code and features overall.

## The vision for v2

For LS v2 I want to take apart v1 and reimagine UI and make room for more features.

I want to add and remove features and try things without breaking anything in version 1.

LS v2 ideas:
- Take things apart, make them modular and reassamble in new ways.
  - Cleanup code by building a solid core.
  - Write tests.
  - Reduce complexity where possible.
  - Break down the code into pieces that have minimal dependcies.
- Try some risky improvement ideas that are usually not worth the added complexity. Experiements often make code more messy, but it's good to experiment.
- Reimagine UI and settings
  - Try multiple alternative UIs (layouts).
  - Web server UI (kinda like Belabox has).
- Process video:
  - Video composition (combining multiple video sources in one screen). Picture-in-picture (PIP), split screen.
  - Extend image (bitmap) source.
  - Overlays.
  - Video filters.
- Allow myself to modify StreamPack SDK a lot more.
- Etc.

## Building from source

1. Clone with git submodules (`StreamPack`, `bond-bunny`):
   ```bash
   git clone --recurse-submodules https://github.com/dimadesu/LifeStreamerV2.git
   ```
   If you already cloned without submodules, initialize them with:
   ```bash
   git submodule update --init --recursive
   ```
2. Install the Android SDK and NDK (`29.0.14206865`, matching `bond-bunny` and `mediamtx-wrapper/toolchain.env`).
3. Build with Gradle:
   ```bash
   ./gradlew :app:assembleDebug
   ```
   - `preBuild` automatically downloads the pinned upstream MediaMTX source archive (verified by SHA-256 into `.gradle/mediamtx-src/`), compiles the embedded MediaMTX Go wrapper (`app/libs/mediamtx.aar`) via `scripts/build_mediamtx_aar.sh`, and caches it via Gradle up-to-date checks.
   - If `go` is not installed on your machine, the script automatically downloads the pinned portable Go toolchain (verified by SHA-256) and installs pinned `gomobile`/`gobind` into `.gradle/go-toolchain/` (requires internet access on the first build).
   - **Windows:** building `mediamtx.aar` requires `bash` on `PATH` (for example Git for Windows / Git Bash) or building inside WSL.
4. Optionally, run the Go tests for the embedded MediaMTX wrapper. They are not part of the Gradle build, so re-run them after changing `mediamtx-wrapper/` or bumping `MEDIAMTX_COMMIT` in `mediamtx-wrapper/toolchain.env` (the wrapper uses MediaMTX internal APIs):
   ```bash
   scripts/test_mediamtx_wrapper.sh
   ```
   - Automatically fetches the pinned upstream MediaMTX source archive into `.gradle/mediamtx-src/` if not already cached, and runs `go test -race` against a temporary copy. Extra arguments are passed through to `go test`.
   - Needs `go` on your `PATH`, or the portable one that a previous Gradle build bootstrapped into `.gradle/go-toolchain/`.
