#!/bin/bash
# Installs the APK on an emulator and records the main transitions.
set -x
P=com.github.andreyasadchy.xtraplus; O=shots; mkdir -p $O
shot(){ adb exec-out screencap -p > $O/$1.png; }
where(){ adb shell uiautomator dump /sdcard/u.xml > /dev/null 2>&1; b=$(adb shell cat /sdcard/u.xml | grep -oE 'resource-id="[^"]*playerLayout"[^>]*bounds="[^"]*"' | grep -oE 'bounds="[^"]*"' | head -1); echo "$1 player ${b:-not shown}" >> $O/state.txt; adb shell rm -f /sdcard/u.xml; }
alive(){ adb shell pidof $P > /dev/null && echo "$1 alive" >> $O/state.txt || echo "$1 DEAD" >> $O/state.txt; }
rec(){ adb shell screenrecord --bit-rate 8000000 --time-limit $2 /sdcard/$1.mp4 & R=$!; sleep 1; }
grab(){ wait $R; adb pull /sdcard/$1.mp4 $O/$1.mp4; }
adb shell settings put global window_animation_scale 1
adb shell settings put global transition_animation_scale 1
adb shell settings put global animator_duration_scale 1
adb shell cmd overlay enable com.android.internal.systemui.navbar.gestural
adb install -r apk/*.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1
sleep 15; shot 01-home; alive home
adb shell wm size; adb shell uiautomator dump /sdcard/ui.xml; adb pull /sdcard/ui.xml $O/ui.xml
read W H < <(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1 | tr x ' ')
rec tabs 8; for x in 30 50 70 50; do adb shell input tap $((W*x/100)) $((H*95/100)); sleep 1.3; done; grab tabs; shot 02-tabs; alive tabs
adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; adb shell input tap $((W*50/100)) $((H*95/100)); sleep 4; shot 03-list
rec open 12; adb shell input tap $((W/2)) $((H*38/100)); sleep 5; shot 04-player; where 04-player
adb shell input tap $((W/2)) $((H*15/100)); sleep 1; shot 05-controls; grab open; alive open
rec mini 40
adb shell input swipe $((W/2)) $((H*12/100)) $((W/2)) $((H*45/100)) 90; sleep 2; shot 06-mini; where 06-mini
adb shell input tap $((W*72/100)) $((H*83/100)); sleep 2; shot 07-max; where 07-max
adb shell input swipe 2 $((H/2)) $((W*60/100)) $((H/2)) 450; sleep 2; shot 08-back; where 08-back
adb shell input swipe $((W*72/100)) $((H*83/100)) $((W*40/100)) $((H*83/100)) 900; sleep 2; shot 09-dragged; where 09-dragged
grab mini; alive mini
adb shell input tap $((W*72/100)) $((H*83/100)); sleep 2
adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation 1; sleep 4; shot 10-landscape; where 10-landscape; alive landscape
adb shell input keyevent BACK; sleep 3; shot 11-landscape-mini; where 11-landscape-mini; adb shell settings put system user_rotation 0; sleep 4; shot 12-portrait-mini; where 12-portrait-mini; alive rotate
adb shell input swipe $((W*50/100)) $((H*83/100)) $((W*95/100)) $((H*83/100)) 70; sleep 2; shot 13-dismissed; where 13-dismissed; alive dismissed
for i in 1 2 3; do adb shell input tap $((W/2)) $((H*38/100)); sleep 5; adb shell input keyevent HOME; sleep 3; adb shell monkey -p $P -c android.intent.category.LAUNCHER 1; sleep 4; adb shell input keyevent BACK; sleep 2; done; alive return
adb logcat -d > $O/logcat.txt; adb logcat -d -b crash > $O/crash.txt; set +x; echo ===RESULT; cat $O/state.txt; echo crashes: $(grep -c 'FATAL EXCEPTION' $O/crash.txt); cat $O/crash.txt; echo ===END
exit 0
