#!/bin/bash
# Runs the APK on an emulator, exercises the player and prints the motion trace.
P=com.github.andreyasadchy.xtraplus; S=state.txt; : > $S
say(){ echo "$*" >> $S; }
alive(){ adb shell pidof $P > /dev/null && say "$1 running" || say "$1 NOT RUNNING"; }
# Motion since the previous step, one line per frame.
step(){ say "--- $1"; adb logcat -d -v time -s XtraMotion:D | grep XtraMotion | sed -E 's/^[^ ]+ [0-9]+:[0-9]+:([0-9.]+).*\): /\1 /' | awk '!s[$0]++' > m.txt
  grep -vE ' at ' m.txt | head -24 >> $S; say "frames: $(grep -c ' at ' m.txt)"; grep ' at ' m.txt | awk '{k=$2$3$4$5} k!=p{print} {p=k}' | awk 'NR%8==1' | head -14 >> $S; adb logcat -c; }
focus(){ say "focus: $(adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp' | sed 's/^ *//' | cut -c1-150 | tr '\n' ' ')"; }
frags(){ adb shell dumpsys activity $P | grep -oE '(IntegrityDialog|[A-Za-z]+Dialog[A-Za-z]*|ExoPlayerFragment|MediaPlayerFragment)\{[^}]*\}' | sort -u | cut -c1-110 | head -6 >> $S; }
has(){ focus; frags; adb shell dumpsys activity top | grep -E 'app:id/(slidingLayout|playerSurface|chatLayout)' | sed 's/^ *//' | cut -c1-140 >> $S; }
home(){ adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; }
opened(){ for i in $(seq 1 20); do adb shell dumpsys activity top | grep -q 'app:id/slidingLayout' && return 0; sleep 1; done; return 1; }
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 1; done
adb shell settings put secure immersive_mode_confirmations confirmed; adb shell settings put global hide_error_dialogs 1
adb shell setprop log.tag.XtraMotion DEBUG
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural
adb install -r apk/*.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
home; sleep 15; alive home
read W H < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' '); D=$(adb shell wm density | grep -oE '[0-9]+' | tail -1); say "screen $W $H density $D"
adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; T=$(adb shell cat /sdcard/u.xml | grep -oE 'thumbnail"[^>]*bounds="\[[0-9,]+\]\[[0-9,]+\]"' | head -1 | grep -oE '[0-9]+' | tail -4 | tr '\n' ' '); say "first thumbnail $T"
read l t r b <<< "$T"; TX=$(((l+r)/2)); TY=$(((t+b)/2)); [ -z "$T" ] && TX=$((W/2)) && TY=$((H*38/100))
for x in 30 70 90 10; do adb shell input tap $((W*x/100)) $((H*95/100)); sleep 1; done; alive tabs
adb shell am force-stop $P; home; sleep 12; adb logcat -c
adb shell input tap $TX $TY; opened && say "player opened" || say "player did NOT open"; sleep 6; has; alive open; home; sleep 2
PX=$((W/2)); PY=$((H*15/100)); MX=$((W*72/100)); MY=$((H*82/100))
# Current state, so each step starts from the right place.
mini(){ adb shell dumpsys activity top | grep -E 'app:id/chatLayout' | grep -qE '\{[0-9a-f]+ G'; }
full(){ mini && { adb shell input tap $MX $MY; sleep 2; }; adb logcat -c; }
small(){ mini || { adb logcat -c; adb shell input swipe $PX $PY $PX $((PY+H*30/100)) 250; sleep 2; step "(shrinking first)"; state; where; }; adb logcat -c; }
where(){ say "front: $(adb shell dumpsys window | grep mCurrentFocus | grep -oE 'u0 [^}]*' | head -1) $(adb shell dumpsys activity $P | grep -oE '[A-Za-z]+Dialog\{' | sort -u | tr '\n' ' ')"; }
state(){ mini && say "now: mini" || say "now: full"; where; }
full; adb shell input swipe $PX $PY $PX $((PY+H*30/100)) 90; sleep 2; step "fling down"; state
small; adb shell input tap $MX $MY; sleep 2; step "tap mini to open"; state
full; adb shell input swipe 1 $((H/2)) $((W*60/100)) $((H/2)) 700; sleep 2; step "back gesture"; state
full; adb shell "input swipe 1 $((H/2)) $((W*12/100)) $((H/2)) 500"; sleep 2; step "short back gesture"; state
full; adb shell input swipe $PX $PY $PX $((PY+120)) 700; sleep 2; step "small drag springs back"; state
small; adb shell input swipe $MX $MY $((MX-W/4)) $MY 900; sleep 2; step "drag mini and let go"; state
full; adb shell "input swipe $PX $PY $PX $((PY+H*30/100)) 80; input tap $MX $MY"; sleep 2; step "fling, then tap in mid-air"; state
full; adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; say "--- landscape"; has
adb shell input keyevent BACK; sleep 3; step "landscape to mini"; state
adb shell settings put system user_rotation 0; sleep 4; say "--- portrait again"; has; state; alive rotate
adb logcat -c; adb shell input tap $MX $MY; sleep 2; step "open after rotation"; state
small; adb shell input swipe $((MX-150)) $MY $((W-20)) $MY 60; sleep 2; step "throw away"; say "player still open:"; frags; alive dismissed
for i in 1 2 3; do adb shell input tap $TX $TY; sleep 6; adb shell input keyevent HOME; sleep 3; home; sleep 4; adb shell input keyevent BACK; sleep 2; done; alive return
adb logcat -d | grep -E 'ANR in|InputDispatcher.*(drop|not responding|untrusted)|Untrusted' | cut -c1-200 | sort -u | head -8 >> $S
adb logcat -d -b crash > crash.txt
echo ===RESULT; cat $S; echo "crashes: $(grep -c 'FATAL EXCEPTION' crash.txt)"; cat crash.txt; echo ===END
exit 0
