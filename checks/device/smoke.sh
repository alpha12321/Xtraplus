#!/bin/bash
P=com.github.andreyasadchy.xtraplus; S=state.txt; : > $S
say(){ echo "$*" >> $S; }
alive(){ adb shell pidof $P >/dev/null && say "$1: running" || say "$1: NOT RUNNING"; }
at(){ adb shell dumpsys activity top | python3 checks/device/at.py "$1"; }
web(){ adb shell dumpsys activity top | grep -c 'android.webkit.WebView{\|WebView{'; }
texts(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml; adb shell rm -f /sdcard/u.xml; }
taptext(){ for n in 1 2 3; do b=$(texts | grep -oiE "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | grep -oE '[0-9]+' | tr '\n' ' '); [ -n "$b" ] && break; done; [ -z "$b" ] && { say "no text $1"; return 1; }; read l t r m <<< "$b"; adb shell input tap $(((l+r)/2)) $(((t+m)/2)); }
thumb(){ read x y a b v < <(at thumbnail); [ -n "$x" ] && adb shell input tap $x $y || say "no thumbnail"; }
kick(){ read px py a b v < <(at playerLayout); for i in 1 2 3; do read x y a b v < <(at kick); [ "$v" = 1 ] && break; adb shell input tap $px $((py-90)); sleep 1; done; say "kick button: ${x:-missing} ${y} shown=$v"; [ -n "$x" ] && adb shell input tap $x $y; sleep 3; taptext OK; sleep 14; say "$1 kick page open: $(web)"; alive "$1 kick"; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 3; say "$1 kick after back: $(web)"; alive "$1 back"; }
adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put global hide_error_dialogs 1
adb install -r apk/*.apk; adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15; alive home
thumb; sleep 15; alive live; kick live
for c in $CHANNELS; do
  adb shell am force-stop $P; adb logcat -c -b main; adb shell am start -a android.intent.action.VIEW -d "https://www.twitch.tv/$c/videos" $P >/dev/null; sleep 14
  taptext Videos; sleep 7; [ -z "$(at thumbnail)" ] && say "$c page: $(texts | grep -oE ' text="[^"]+"' | cut -c1-40 | head -9 | tr "\n" " ")"; thumb; sleep 18
  for i in 1 2 3 4; do read px py a b v < <(at playerLayout); [ -n "$px" ] && adb shell input tap $px $((py-90)); sleep 1; read x y l r v < <(at progressBar); [ "$v" = 1 ] && break; done
  say "$c player: ${px:-none} $py; views: $(adb shell dumpsys activity top | grep -c MutedTimeBar)"; say "$c VOD bar: ${x:-none} width $l-$r shown=$v"; alive "$c VOD"; [ -z "$x" ] && continue
  adb exec-out screencap -p > s.png; say "$c red pixels on seek bar: $(python3 checks/device/red.py s.png)"
  for f in 30 60 45 80; do adb shell input tap $px $((py-90)); sleep 1; read q w a b v < <(at progressBar); [ "$v" = 1 ] || adb shell input tap $px $((py-90)); adb shell input swipe $((l+(r-l)*20/100)) $y $((l+(r-l)*f/100)) $y 400; sleep 5; done; alive "$c after 4 seeks"
  [ -z "$done" ] && { kick VOD; done=1; }
done
adb logcat -d -b crash > crash.txt; echo ===RESULT; cat $S; echo "crashes: $(grep -c 'FATAL EXCEPTION' crash.txt)"; head -14 crash.txt; echo ===END; exit 0
