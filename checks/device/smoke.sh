#!/bin/bash
P=com.github.andreyasadchy.xtraplus; S=state.txt; : > $S
say(){ echo "$*" >> $S; }
dump(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml; }
top(){ adb shell dumpsys activity top; }
alive(){ adb shell pidof $P >/dev/null && say "$1 running" || say "$1 NOT RUNNING"; }
tapid(){ b=$(dump | grep -oE "resource-id=\"[^\"]*:id/$1\"[^>]*bounds=\"[^\"]*\"" | sed -n "${2:-1}p" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | grep -oE '[0-9]+' | tr '\n' ' '); [ -z "$b" ] && { say "no $1"; return 1; }; read l t r m <<< "$b"; adb shell input tap $(((l+r)/2)) $(((t+m)/2)); }
taptext(){ b=$(dump | grep -oiE "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | grep -oE '[0-9]+' | tr '\n' ' '); [ -z "$b" ] && { say "no text $1"; return 1; }; read l t r m <<< "$b"; adb shell input tap $(((l+r)/2)) $(((t+m)/2)); }
btn(){ top | grep -E "app:id/$1\}" | head -1 | sed 's/^ *//' | cut -c1-130; }
web(){ top | grep -c 'android.webkit.WebView'; }
adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put global hide_error_dialogs 1
adb install -r apk/*.apk; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15; alive home
tapid thumbnail; sleep 12; alive live; say "bar: $(btn progressBar)"; say "kick: $(btn kick)"
read W H < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
kick(){ # row position from the view tree: tap the button by walking parents is not possible, so use accessibility, retrying while controls show
  for i in 1 2 3 4; do adb shell input tap $((W/2)) $((H*11/100)); sleep 1; tapid kick && return 0; done; return 1; }
kick; sleep 3; taptext OK; sleep 12; say "live kick web views: $(web)"; alive live-kick
adb shell input keyevent BACK; sleep 3; say "after back web views: $(web)"; alive back
adb shell am force-stop $P
adb shell am start -a android.intent.action.VIEW -d "https://www.twitch.tv/${CHANNEL}/videos" $P >/dev/null; sleep 14; say "channel page: $(dump | grep -oE ' text="[^"]+"' | head -12 | tr '\n' ' ')"
taptext Videos; sleep 8; tapid thumbnail; sleep 15; alive vod; say "vod bar: $(btn progressBar)"; say "vod kick: $(btn kick)"
kick; sleep 3; taptext OK; sleep 15; say "vod kick web views: $(web)"; alive vod-kick
adb logcat -d -b crash > crash.txt; echo ===RESULT; cat $S; echo "crashes: $(grep -c 'FATAL EXCEPTION' crash.txt)"; cat crash.txt; echo ===END; exit 0
