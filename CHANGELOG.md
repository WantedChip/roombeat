# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [1.1.5] - 2026-12-24

### Fixed
- **Pause → Play Silent Playback Drop**: Re-anchored `PlaybackCoordinator` sequence base and presentation timestamps on resume (`TransportController.play()`), ignored duplicate `play()` calls while already `PLAYING`, flushed stale frames via `SessionSeek` so existing peers re-align, and resumed decoding immediately to pre-buffer during the 350 ms lead window instead of dropping resumed frames as late (`> 40 ms`).
- **Timeline Scrubbing & Rapid `±10s` Seek Silence**: Added `seekGeneration` in `LocalAudioDecoder` to discard stale in-flight pre-seek frames, clamped seek bounds to `[0, durationMs]`, re-anchored `PlaybackCoordinator` and flushed `AudioJitterBuffer` with matching sequence/timestamps, kept the decoder running to pre-buffer immediately after seek, and removed double-seek calls between `ActivePlaybackHudViewModel` and `TransportController`.
- **`MediaCodec` Stop Race Condition**: Synchronized `MediaCodec` operations in `LocalAudioDecoder` with `codecLock` and guarded `releaseOutputBuffer()` against `IllegalStateException` during teardown.
- **Duplicate Session Teardown**: Added `ActivePlaybackHudViewModel.clearSessionBindings()` and detached teardown references before invoking `onSessionEndRequested` in `MainActivity`, eliminating `AudioJitterBuffer is closed` warnings and redundant `OboeAudioPlayer` instantiation on session end.
- **Live Sound Levels (VU Meter) Not Moving**: Wired 50 ms polling of `NativeAudioEngine.getAudioLevels()` into `AudioRmsAnalyzer` via `ActivePlaybackHudViewModel.bindNativeAudioEngine(...)` for both host and speaker devices, and merged live levels by channel ID in `ActivePlaybackHudScreen` so connected peers remain visible.

### Added
- **Lightweight Playback Diagnostics**: Added throttled runtime logging in `PlaybackCoordinator`, `TransportController`, `LocalAudioDecoder`, and `MulticastBroadcaster` (zero logging inside the real-time C++ audio callback) covering state transitions, seek/resume re-anchoring, and jitter buffer drop/PLC/underrun counters.

---

## [1.1.4] - 2026-12-22

### Fixed
- **Silent Speaker Playback (Missing Clock Offset on Audio Chunks)**: Applied the calibrated `clockOffsetMicros` in `MulticastReceiver` when pushing incoming audio frames to the speaker's `AudioJitterBuffer` (with a 5-second uncalibrated skew guard and chunk diagnostics), and avoided double-pushing into both `jitterBuffer` and `nativeEngine` in `MainActivity`.
- **Duplicate Conflicting `SessionStart` on Play**: Reused `PlaybackCoordinator.targetPresentationTimeUs` in `TransportController.play()` when playback was already scheduled by `startHostPlayback()` instead of broadcasting a second earlier `SessionStart`.
- **Speaker Now Playing Metadata & Source Pill**: Added `ActivePlaybackHudViewModel.handleRemoteSessionStart(...)` and updated `TransportController.handleSessionStart(...)` to display the host's source pill and track name instead of `"Other Apps"` / `"No track selected"`, and guarded `stopSystemCapturePipeline()` from resetting `activeSource` when joining as a speaker.

---

## [1.1.3] - 2026-12-22

### Fixed
- **Client Stuck at `5s` Sync Countdown**: Updated client `CalibProbe` / `CalibResult` handling in `CalibrationViewModel` and `CalibrationScreen` to track real probe progress, show `"Syncing with host…"` instead of the frozen host countdown, and reflect `CALIBRATING`, `SYNC_LOCKED`, and `FAILED` states on participants.
- **Host Always Broadcasts `CalibResult`**: Host now broadcasts `CalibResult` even when sync fails so participating phones always exit `CALIBRATING` cleanly instead of hanging.
- **Boot-Clock Offset Sync Check & Offset Wiring**: Evaluated sync lock quality using measured jitter stability (`<= 5.0ms`) instead of requiring raw `CLOCK_MONOTONIC` boot-clock offset `< 2.0ms`, displayed jitter precision on the sync banner, and applied the measured `CalibResult.offsetMs` to the client's `PlaybackCoordinator.clockOffsetMicros`.
- **Flaky CI Port-8080 Tests**: Updated `HostSessionServerTest` and `ClientSocketConnectionTest` to bind unique free ephemeral port ranges per test and close `clientSocket` before rebinding in `testCleanServerTerminationAndSocketRelease`, eliminating Linux `BindException` failures in Android CI.

---

## [1.1.2] - 2026-12-22

### Fixed
- **Connect/Disconnect Loop & Incrementing Device Numbers**: Offloaded TCP socket writes called from the Android main thread to a serialized IO dispatcher in `ClientSocketConnection` and `HostSessionServer` (fixing silently swallowed `NetworkOnMainThreadException` that dropped `PeerPong`, `CalibEcho`, and host control commands) and handled `PeerPing` → `PeerPong` directly on the IO reader thread.
- **Leaked `MulticastReceiver` Sockets on Reconnect**: Closed previous per-connection client instances (including `MulticastReceiver`) before replacing them on a new `RoomJoinAck`.
- **Audio Multicast Port Mismatch**: Configured `MulticastBroadcaster` in `MainActivity` to use the session's `multicastAddress` and `multicastPort` (`239.255.42.99:50042`) instead of defaulting to port `9876`, matching what clients listen on.
- **Multicast Beacon Log Spam**: Ignored `MulticastTestBeacon` packets cleanly in `MulticastReceiver` instead of logging them as corrupt datagrams.

---

## [1.1.1] - 2026-12-22

### Fixed
- **Create Room Crash on Android 17 (`NullPointerException` in `onServiceRegistered`)**: Fixed a crash when creating a room caused by `AndroidNsdManagerWrapper` assuming `NsdServiceInfo.getServiceType()` (and related platform fields) are non-null in `NsdManager` callbacks. `onServiceRegistered`, `onServiceFound`, `onServiceLost`, and `onServiceResolved` now safely fall back to the requested service record values (and preserve the requested port when the callback reports `0`).

---

## [1.1.0] - 2026-12-21

### Added
- **UDP LAN Discovery Fallback**: Added automatic UDP broadcast beacon and probe fallback alongside mDNS/NSD discovery so phones reliably find each other on routers that restrict multicast traffic.
- **Rebuilt Join Room Flow**: Added live Nearby Rooms discovery list (one-tap join), end-to-end 6-digit room code lookup with loading and error states, and an in-app QR code scanner with runtime Camera permission handling.
- **Solo Playback Mode**: Hosts can now continue directly to playback with zero connected speakers without being blocked by calibration.
- **System App Capture Wiring**: Wired Other Apps audio capture consent, foreground service lifecycle, silence fallback handling, and installed media app quick-launch into the main flow.

### Changed
- **Consumer UI/UX Refresh**: Replaced technical/developer console jargon and bracketed terminal labels with clean, everyday music app copy across Home, Create/Join Room, Choose Music, Sync Speakers, and Now Playing.
- **Honest Sync & Network States**: Join Room now defaults to Scanning/Disconnected instead of showing a connected state prematurely, and Calibration/Playback only report measured latency and lock status when speakers are actually connected.
- **Spotify Setup Guard**: Detects unconfigured Spotify developer credentials and cleanly guides users to Other Apps capture instead of attempting a failing sign-in.

### Fixed
- **Eliminated `127.0.0.1` Loopback Bug**: Host lobby, client console, and QR codes now resolve the active Wi-Fi or portable hotspot LAN IPv4 address (ignoring loopback, cellular, VPN/virtual, and link-local interfaces) and prompt clearly when Wi-Fi/hotspot is off.
- **Dropped Track State Across Navigation**: Selected local audio files now persist across Choose Music, Sync Speakers, and Now Playing, with persistent SAF read permissions, CSD-preserving decoding (AAC/M4A/Opus/Vorbis/FLAC), accurate frame-rate pacing, and fixed seek/transport alignment.
- **Visual & Layout Defects**: Fixed overlapping text on Host Lobby, Audio Source bottom bar, and Playback headers; fixed overlapping VU meter scale labels (`+3`/`0`), truncated drift readouts, 2-line Play button wrapping, and speaker pluralization (`1 speaker` / `2 speakers`).
- **Native Audio & Lifecycle Hardening**: Fixed native jitter buffer lifecycle/use-after-free, array bounds checks, `JNI_ABORT` release flags, serialized capture encoding, atomic audio source handling, sample rate conversion quality, `MulticastLock` acquire/release safety, and session teardown on exit/disconnect.
- **Site Privacy Alignment & Cleanup**: Aligned web privacy policy disclosures with the in-app privacy policy and removed leftover internal comments from public files.

---

## [1.0.0] - 2026-09-27

### Added
- **Native Audio Hot Path (NDK C++20 & Google Oboe)**:
  - High-performance low-latency audio rendering using Google Oboe with AAudio MMAP burst mode and OpenSL ES fallback.
  - Native format standard: 48,000 Hz, stereo (2 channels), 16-bit PCM.
  - Native Opus audio codec integration: 20ms frames (960 samples/channel), 128 kbps VBR compression.
  - Fractional sinc resampler in NDK for pitch-neutral speed micro-adjustments ($\pm 0.05\%$ to $\pm 0.1\%$) to continuously eliminate crystal oscillator clock skew.
  - Scheduled circular audio jitter buffer with packet loss concealment (PLC) and linear interpolation.
- **Local Network Discovery & Mesh Control Plane**:
  - Embedded high-throughput WebSocket / TCP session host server for instant peer-to-peer control signaling.
  - Zero-configuration local network discovery via Android `NsdManager` (mDNS service `_roombeat._tcp`).
  - Cryptographic 6-digit `SecureRandom` room PIN generation and verification.
  - High-speed CameraX QR code scanning engine with zero persistent image retention.
  - Room lobby and dynamic peer lifecycle management (join, heartbeat, status updates, graceful exit).
- **Acoustic Calibration & Clock Synchronization Engine**:
  - Nanosecond-precision monotonic presentation clock (`CLOCK_MONOTONIC_RAW` / `System.nanoTime()`).
  - NTP round-trip probe burst engine with Cristian's lowest-RTT cluster filter and statistical outlier rejection.
  - Continuous network RTT, jitter, and clock offset telemetry calculation.
  - Multicast health probe with automatic fallback detector.
  - Compose radar calibration reticle and tactile haptic feedback.
- **Multi-Source Audio Streaming Pipelines**:
  - **Local Storage Audio**: Storage Access Framework (SAF) document tree loader with real-time metadata extraction (ID3/Vorbis tags, album artwork) and 20ms frame chunking.
  - **System App Audio Capture**: Android 10+ `AudioPlaybackCaptureConfiguration` via `MediaProjection` foreground service (API 30–35+), capturing audio from YouTube, games, browsers, and media players.
  - **Spotify App Remote SDK**: Integration with Spotify client via secured binder IPC, playback command synchronization dispatcher, and drift tracking loop.
- **Tactile Acoustic Industrial UI & Visualizers**:
  - Jetpack Compose hardware aesthetic theme (`#0B0C0E` chassis, `#13151A` module surface, `#FF5500` signal orange, `#00E599` phosphor lock).
  - High-performance 60fps Multi-Channel VU peak meter canvas with realistic analog decay ballistics.
  - Lissajous phase correlation oscilloscope rendering stereo and multi-node phase coherence.
  - Active playback telemetry HUD displaying monotonic target timestamps, RTT, jitter variance, and resampler ratio.
- **Power, Thermal & Hardware Hardening**:
  - Dynamic OS thermal status listener (`PowerManager.OnThermalStatusChangedListener`) automatically expanding jitter buffer depth (120ms to 240ms) during device throttling.
  - Multi-tiered OEM aggressive battery-saver exemption helper (MIUI/HyperOS, One UI, EMUI, ColorOS, FuntouchOS, Asus ROG).
  - Hardened `PowerLockManager` holding low-latency Wi-Fi lock (`WIFI_MODE_FULL_LOW_LATENCY`), multicast lock, and wake lock (`PARTIAL_WAKE_LOCK`) with lifecycle assertions and 4-hour safety timeouts.
- **Packaging, Code Shrinking & Release Distribution**:
  - Production ProGuard / R8 keep rules preserving JNI native entry points, Google Oboe C++ bindings, Spotify App Remote SDK IPC models, and Kotlinx Serialization data classes.
  - Native symbol table extraction (`SYMBOL_TABLE`) reducing native `.so` payloads to ~522 KB while packaging unstripped symbols in `native-debug-symbols.zip`.
  - Architecture-specific release APK splits under 15MB (`arm64-v8a`: 11.55 MB, `armeabi-v7a`: 9.28 MB, `x86_64`: 12.51 MB) and universal release APK.
  - Production Google Play App Bundle (`app-release.aab`).
- **Landing Page & WebAudio Interactive Simulator (`site/`)**:
  - Static landing page built with Astro and Tailwind CSS v4.
  - Interactive multi-node WebAudio sync simulator soundboard demonstrating phase locking and resampler drift convergence in-browser.
  - GSAP scroll-driven architecture tracing beam and real-time 20ms Opus binary packet hex inspector.
  - Origin UI recessed 6-slot OTP keypad with animated PIN scrambling.
  - Responsive layout verified across mobile (360px) to ultra-wide desktop (1920px) with zero layout shift (CLS = 0.0001).
  - In-app offline privacy policy (`privacy_policy.html`) and public web privacy policy (`/privacy`).
- **Automated CI & Concurrency Testing**:
  - Automated 8-device concurrency stress test suite simulating 60 minutes of uninterrupted playback (180,000 frames) with zero crashes and zero buffer underruns.
  - Network chaos simulator with synthetic 50ms jitter spikes and abrupt peer disconnection resilience.
  - GitHub Actions CI workflows for Android testing (`android-ci.yml`) and Site validation (`site-ci.yml`).

### Security
- Complete privacy by design: zero analytics, zero telemetry, zero advertising trackers, and zero user accounts.
- Local subnet network isolation: all multicast audio packets (`239.255.42.99:4242`) are strictly non-routable across external gateway routers.
- Volatile RAM audio processing: captured media projection frames are never written to disk or uploaded.
