#!/bin/bash
# Runs the APK on an emulator and prints where the video is on screen, at rest and while moving.
P=com.github.andreyasadchy.xtraplus; S=state.txt; : > $S
say(){ echo "$*" >> $S; }
alive(){ adb shell pidof $P > /dev/null && say "$1 running" || say "$1 NOT RUNNING"; }
# Left top right bottom of the composed video layer.
frame(){ adb shell dumpsys SurfaceFlinger | grep -A2 -E '^ *SurfaceView\[.*xtraplus' | grep -oE '\|[[:space:]]+-?[0-9]+(\.[0-9]+)?[[:space:]]+-?[0-9]+(\.[0-9]+)?[[:space:]]+-?[0-9]+(\.[0-9]+)?[[:space:]]+-?[0-9]+(\.[0-9]+)?[[:space:]]+\|' | head -1 | tr -s ' |' ' '; }
rest(){ say "$1: $(frame)"; }
moving(){ say "$1 moving:"; for i in 1 2 3 4 5 6 7 8; do say "   $(date +%s%3N | tail -c 6) $(frame)"; done; }
home(){ adb shell monkey -p $P -c android.intent.category.LAUNCHER 1 > /dev/null 2>&1; }
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 1; done
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural
adb install -r apk/*.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c; home; sleep 15; alive home
read W H < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' '); say "screen $W $H"
adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; say "home text: $(adb shell cat /sdcard/u.xml | grep -oE ' text="[^"]+"' | head -14 | tr '\n' ' ')"
for x in 30 50 70 50; do adb shell input tap $((W*x/100)) $((H*95/100)); sleep 1; done; alive tabs
sleep 4; adb shell input tap $((W/2)) $((H*38/100)); sleep 25; rest open; alive open
say "layer sample:"; adb shell dumpsys SurfaceFlinger | grep -A2 'SurfaceView\[' | head -6 >> $S
adb shell input swipe $((W/2)) $((H*12/100)) $((W/2)) $((H*45/100)) 90 & moving fling-down; wait; sleep 2; rest mini
read a L T R B < <(echo "x $(frame)"); X=$(( (${L%.*}+${R%.*})/2 )); Y=$(( (${T%.*}+${B%.*})/2 )); say "mini centre $X $Y"
adb shell input tap $X $Y & moving tap-to-open; wait; sleep 2; rest full
adb shell input swipe 1 $((H/2)) $((W*60/100)) $((H/2)) 700 & moving back-gesture; wait; sleep 2; rest mini-by-back; alive back
adb shell input swipe $X $Y $((X-W/4)) $Y 800 & moving drag; wait; sleep 2; rest after-drag
adb shell input tap $X $Y; sleep 2; rest full-again
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; rest landscape
adb shell input keyevent BACK; sleep 3; rest landscape-mini; adb shell settings put system user_rotation 0; sleep 4; rest portrait-mini; alive rotate
read a L T R B < <(echo "x $(frame)"); X=$(( (${L%.*}+${R%.*})/2 )); Y=$(( (${T%.*}+${B%.*})/2 ))
adb shell input swipe $((X-80)) $Y $((W-10)) $Y 60; sleep 2; rest dismissed; alive dismissed
for i in 1 2 3; do adb shell input tap $((W/2)) $((H*38/100)); sleep 6; adb shell input keyevent HOME; sleep 3; home; sleep 4; adb shell input keyevent BACK; sleep 2; done; alive return
adb logcat -d -b crash > crash.txt
echo ===RESULT; cat $S; echo "crashes: $(grep -c 'FATAL EXCEPTION' crash.txt)"; cat crash.txt; echo ===END
exit 0
