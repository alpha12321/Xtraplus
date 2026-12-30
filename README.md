# Xtra+

An unofficial Twitch app for Android with smoother chat, better VOD controls and a cleaner look. It's a fork of [Xtra](https://github.com/crackededed/Xtra).

**[Download the latest APK](https://github.com/alpha12321/Xtraplus/releases/latest)** · Android 7.0 or newer

## What's different from Xtra

### Player
- **Speed tiles:** tap the speed button to cycle through your presets, or hold it and slide onto a tile. Choose your own presets in Settings → Player.
- **Hold for 2x:** hold the video to speed up a VOD, then let go to return to normal.
- **Scrub preview:** see the video as you drag the seek bar.
- **Muted sections:** parts of a VOD that Twitch muted show in red on the seek bar.
- **Swap to Kick:** link a streamer's Kick channel and switch over from the player.
- **Quality recovery:** your chosen quality comes back after a network drop.

### VODs
- **Continue VODs:** pick up where you left off from the Following tab, with progress and time remaining.
- **Progress sync (optional):** share VOD positions between your own devices through a file you choose. It doesn't sync with Twitch's own watch history.

### Chat
- **Three scrolling styles:** Adaptive, Classic and Twitch-style.
- **Auto-reconnect:** live chat and VOD chat recover after a network change.
- **Adjustable width:** drag the divider beside landscape chat.

### App
- **Refreshed design:** updated player, channel pages, menus and settings.
- **Spring animations:** the mini player follows your swipe, and pages, thumbnails and buttons move naturally.
- **Update checks:** the app tells you when a new version is out.
- **Installs next to Xtra:** it has its own app ID, so it won't replace the original.
- **No Google ML Kit:** on-device chat translation is removed, which keeps the APK smaller.

## Install

1. Download the APK from [Releases](https://github.com/alpha12321/Xtraplus/releases/latest) and open it on your phone.
2. Allow the install if Android asks.

To update, install the new version over the old one. Your sign-in and progress stay.

**Coming from 2.63.x?** Version numbers restarted at 1.0.0, so the app won't offer this update by itself. Install it over your current version once, and updates work normally after that.

You can also add this repository to [Obtainium](https://github.com/ImranR98/Obtainium).

Only install APKs from this page. Releases are signed with a public debug key, so the signature alone doesn't prove who made an APK.

## Build

You need JDK 21 and Android SDK 37.

```bash
./gradlew assembleRelease
```

The APK is saved in `app/build/outputs/apk/release/`.

## Credits and license

Built on [Xtra](https://github.com/crackededed/Xtra), originally by [AndreyAsadchy](https://github.com/AndreyAsadchy/Xtra). Licensed under the [GNU AGPL v3.0](LICENSE). Not affiliated with Twitch.
