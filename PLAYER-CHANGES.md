# Local build 2.63.10 (137)

- A VOD removed from Continue VODs while still open, including in the mini-player, is no longer added back by autosave. Opening it again resumes saving. Clear all does the same for the open VOD.
- Replay chat waits for the player to load, so it requests messages at the saved position instead of loading 0:00 first.
- README describes the current speed control.

# Local build 2.63.9 (136)

The speed control sits beside chat. Hold it and drag to the tile above. The dark divider activates on horizontal drag only. Scrub previews use a separate muted, paused low-bitrate decoder and the current media source. Preview frames may be unavailable on restricted streams or devices with limited codecs. Test on-device before releasing. Use rounded controls, restrained contrast and direct touch feedback for future UI.

# Xtra+ · local build 2.63.8 (135)

22 December 2026. Includes individual and bulk VOD removal controls. Local test build only.

## Controls

- Following → Continue VODs shows time left and a progress bar. Video thumbnails use Coil memory and disk caches where server policy permits. Clearing the app cache can remove them.
- Hold an unobstructed area of a VOD to play at 2× until release. Tap the speed icon to cycle in preset order. Hold the icon and slide onto a speed tile in any row. Release over the highlighted tile to select it or outside to cancel. The overflow speed entry cycles too.
- Settings → Player → Speed button presets accepts 2–12 distinct decimal values from 0.25 to 3. Commas, spaces and newlines separate values. Existing saved lists are reused. Default playback speed offers Last used or a chosen preset. Temporary boost does not change the default.
- Drag the lavender grip on the inside edge of landscape chat. Release saves 18–35%. Use the three-dot menu to return to Auto.
- Reconnect recovery tries to reapply the previous quality after six advancing samples. ExoPlayer can use adaptive tracks during recovery. Manual selection cancels recovery. Audio-only and chat-only modes are excluded.
- VOD replay retries failed requests with backoff and resumes at playback time. Recovery may reload the visible chat history. Missing Twitch replay data cannot be reconstructed.
- Video card transitions, mini-player timing, predictive player back movement, loading placeholders, haptic ticks and display-aware scrolling are included.

## Test before release

Check both players, paused and active playback, interrupted gestures, custom preset order, portrait and landscape, and 60/90/120 Hz displays. Verify a long press never starts a mini-player drag. During a VOD switch Wi-Fi off and on, seek during an outage, change chat motion, then visit settings and return. Confirm messages resume without duplicate batches or restarting playback. Check manual quality selection during recovery. Verify the speed picker on narrow screens and the divider with a keyboard open. Check per-item and bulk removal with sync enabled. Device validation pending.
