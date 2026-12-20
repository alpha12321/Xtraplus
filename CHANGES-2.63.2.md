# Xtra+ 2.63.2 · custom build 129

Page openings now use a 14 dp slide over 155 ms, with text at full opacity by 95 ms. Returning reveals the previous page over 135 ms. The incoming motion starts quickly and slows smoothly. Switching bottom tabs uses a 135 ms fade and scale from 98.7% to full size. Opening and closing the Settings activity uses a short horizontal transition.

These changes affect navigation motion. They preserve the three chat modes, automatic reconnection, and video controls from 2.63.1. The timings describe animation durations at the normal Android animation scale. Network and content loading times may vary.

To check on a device, open a channel, visit a game, go back twice, switch between bottom tabs, and open Settings → Chat. Repeat with animations disabled in Android settings.
