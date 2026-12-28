#!/usr/bin/env bash
# usage: motion.sh OUT APK
set -u
OUT=$1; APK=$2; mkdir -p "$OUT"
key() { for k in "$@"; do adb shell input keyevent "KEYCODE_$k"; sleep 0.6; done; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
frames() { adb shell dumpsys gfxinfo com.m3u.tv framestats > "$OUT/$1.csv"; }
stats() { frames "$1"; adb shell dumpsys gfxinfo com.m3u.tv | sed -n '/Total frames/,/99th gpu/p' > "$OUT/$1.txt"; }
reset() { adb shell dumpsys gfxinfo com.m3u.tv reset > /dev/null; }
rec() { adb shell "screenrecord --bit-rate 12000000 --time-limit $2 /sdcard/$1.mp4" & R=$!; sleep 1.5; }
endrec() { wait $R; adb pull "/sdcard/$1.mp4" "$OUT/$1.mp4" >/dev/null; }
adb uninstall com.m3u.tv; adb install -r "$APK" || exit 1
for ime in $(adb shell ime list -a -s | tr -d '\r'); do adb shell ime disable "$ime"; adb shell pm disable-user --user 0 "${ime%%/*}"; done
adb shell settings put secure show_ime_with_hard_keyboard 0
adb shell cmd locale set-app-locales com.m3u.tv --locales pt-BR
adb logcat -c
for try in 1 2 3; do
  adb shell pm clear com.m3u.tv; adb shell cmd locale set-app-locales com.m3u.tv --locales pt-BR
  adb shell am start -W -n com.m3u.tv/.MainActivity; sleep 10
  adb shell "input text 'http://10.0.2.2:8080/get.php?username=teste&password=teste&type=m3u_plus'"; sleep 2
  key DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_CENTER
  for i in 1 2 3 4; do sleep 1; shot espera$i; done
  sleep 5; grep -q player_api /tmp/server.log && break
  shot login-falhou$try
done
grep -q player_api /tmp/server.log || exit 1
sleep 25; adb shell am force-stop com.m3u.tv; adb shell am start -W -n com.m3u.tv/.MainActivity; sleep 8; shot inicio
key DPAD_UP; key DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 3; key DPAD_DOWN DPAD_RIGHT; sleep 1; shot series
rec serie 10; key DPAD_CENTER; for i in 1 2 3 4 5 6; do shot serie$i; sleep 0.5; done; endrec serie; shot serie-pronta
key DPAD_DOWN; sleep 1; shot serie-foco1; key DPAD_DOWN; sleep 2; shot serie-foco2; key DPAD_UP DPAD_UP; sleep 1; shot serie-subiu; key BACK; sleep 2; shot voltou-series
adb logcat -d -b crash > "$OUT/crash.txt"
exit 0
