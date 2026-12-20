# Xtra+ 2.63.0 · custom build 127

Based on the supplied 2.62.4 project. The package identifier and signing configuration are unchanged. The included debug key is shared with the source, so its signature alone cannot establish who built an APK.

## Chat

Open Settings → Chat → Chat scrolling. This replaces the old smooth animation switch. The new preference starts at Adaptive, including after an upgrade. Changes take effect when chat resumes.

|Mode|Entry motion|Busy chat|
|---|---|---|
|Adaptive|120 ms, 5 dp|80–180 ms reading pauses based on recent arrival intervals|
|Classic|170 ms, 10 dp|Original 300 ms pause|
|Twitch-style|No entry animation|Instant steps as messages arrive|

All modes preserve manual scrolling and jump-to-latest. On Android 8 and later, disabling system animations temporarily selects instant steps without overwriting the saved preference. Twitch-style approximates a stepped feed and does not reproduce Twitch internals.

## Interface

- Rounded navigation bar with tap feedback and directional transitions on global destinations.
- Expandable emote provider and moderation settings in Chat.
- Thumbnail loading placeholders and limited look-ahead requests on standard live stream cards. Prefetch can use additional data.
- Stream preview expansion when an image and measured player are available.
- Shorter player fades, press feedback, animated seeking, velocity-sensitive minimization, and predictive back preview for the player.
- Blur behind supported player sheets on compatible Android 12+ devices. Standard dimming remains on other devices.
- Starter baseline profile rules for app startup. Existing AMOLED, dynamic colours, cached tabs and offscreen emote pausing remain available.

## Verification

Build with Java 21 and Android SDK 37 using ./gradlew assembleRelease. The standalone timing check in checks can be compiled with ChatTiming.kt using Kotlin/JVM. It covers reference values, range and monotonicity. Physical-device playback and frame timing were not measured. For comparison, keep the same stream quality and refresh rate and switch between the three modes on a busy channel. Check that scrolling back pauses auto-follow, jumping to latest resumes it, and reopening the app retains your choice.

Run `bash checks/run.sh` with Kotlin/JVM installed to exercise the timing function and the scroll controller with simulated list and frame callbacks at 60, 90 and 120 Hz. These simulations do not exercise real Android rendering or network traffic.
