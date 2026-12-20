# Xtra+ 2.63.1 · custom build 128

- The first row in the player’s three-dot menu shows the current chat scrolling mode. Choose Adaptive, Classic or Twitch-style without leaving playback. The player and Settings → Chat use the same preference.
- Live chat tracks the validated default Android network. A network change retires the old connection and schedules a new one after a 400 ms settling period. Repeated notifications for the same route are ignored. If the read job ends unexpectedly, retries back off up to 30 seconds. The underlying socket may also retry.
- Manual disconnection cancels recovery until chat is reconnected. Automatic recovery retains the message list and leaves playback alone. Messages missed during an outage may be absent.
- Cleanup operates on the previous sockets and jobs. The chat WebSocket heartbeat now runs every 45 seconds. Background behavior still respects the keep-chat-open setting.
- The bundled signing key is unchanged and is public in the source archive. Only install builds you trust.

## Checks

Run checks/run.sh using Kotlin/JVM with kotlinx-coroutines-core-jvm available. Set COROUTINES_JAR if it is outside the Kotlin installation. Tests simulate network callbacks and reader jobs without contacting Twitch. They exercise offline startup, duplicate callbacks, route loss and return, handoff, failed jobs, rapid resume, manual disconnect, and chat motion. Live Android device verification remains pending.
