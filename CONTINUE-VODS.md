# Continue VODs · pending local source

Open Xtra-latest in Android Studio. This snapshot supersedes the landscape chat source and retains its pending changes. Local build 2.63.7 (134). No GitHub release requested.

Following slot 0 now shows Continue VODs. If previously hidden, enable the slot in Following tabs. The main Games screen is unchanged. The list uses saved Xtra+ progress across channels, including linked progress files. It does not access official Twitch watch history. Local records predating the new timestamps sort by descending ID after newer saves.

Test with saving enabled. Watch two VODs partway and close each player. Verify newest first, timestamp, progress, tap to resume and persistence after restart. Check both Following layouts and the tab order editor. Test a finished VOD, missing video, disabled saving, offline retry, over twelve saved positions and file sync. Metadata is requested from Twitch in groups of three for up to twelve additional records per page. Completion filtering requires known duration.

Physical device testing pending.

Added in 2.63.7: Continue VODs supports confirmed individual removal and Clear all. Clear all resets saved VOD progress including finished and unloaded items. Check cancellation, linked sync and preserved bookmarks on device.
