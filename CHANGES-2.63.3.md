# Xtra+ 2.63.3 · build 130

## Updates

The default update feed is https://api.github.com/repos/alpha12321/Xtraplus/releases/latest. On upgrade the old upstream URL switches to this feed with daily checks enabled. Existing custom endpoints are preserved. The app checks on launch, foregrounding or network return when due. You can also check manually. Only a newer XtraPlus version prompts for installation. Android may ask to allow installation.

For future releases, increase versionCode and versionName in app/build.gradle.kts and update app_version_label, then push to main. Android signing uses the existing public debug key to allow upgrades from prior custom builds. This key cannot prove publisher identity. Only use APKs from a trusted release source.

## Watch progress

For a Twitch VOD, use the player’s three-dot menu → Open in Twitch. XtraPlus passes the current timestamp in the video URL. If the official app is unavailable, Android opens the share sheet. Twitch may disregard the time. This does not read or modify the official app’s watch history.

Optional XtraPlus-only sync uses a file you select. Sign in to Twitch and enable saving video positions, then use Settings → Player → XtraPlus progress sync → Create file. Keep the file private. On a second device signed in to the same Twitch account, choose Open file and select that file through the same cloud provider. The provider must support persistent read/write access. The file contains the numeric Twitch ID, video IDs, timestamps and resume positions in plain text. No sign-in credentials are written there.

Sync runs on app resume, saving and opening VODs, and when you choose Sync now. The latest timestamp wins for each video, including intentional rewinds. Close playback and allow the provider to finish syncing before switching devices. Simultaneous writes or offline cache delays can cause conflicts. Earlier device-only history stays separate. Unlinking keeps the local synced copy. Clearing positions while connected also clears synced entries.
