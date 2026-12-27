#!/usr/bin/env bash
# Walks through the TV app with remote-control keys only and saves a picture of every screen.
set -u
OUT=${1:-/tmp/telas}; APK=$2; mkdir -p "$OUT"; N=0
key() { for k in "$@"; do adb shell input keyevent "KEYCODE_$k"; sleep 0.6; done; }
shot() { N=$((N+1)); adb exec-out screencap -p > "$OUT/$(printf %02d $N)-$1.png"; }
adb install -r "$APK" || exit 1
for ime in $(adb shell ime list -s); do adb shell ime disable "$ime"; done
adb shell cmd locale set-app-locales com.m3u.tv --locales pt-BR
adb logcat -c
adb shell am start -W -n com.m3u.tv/.MainActivity
sleep 10; shot login
adb shell "input text 'http://10.0.2.2:8080/get.php?username=teste&password=teste&type=m3u_plus'"; sleep 2; shot login-preenchido
key DPAD_DOWN DPAD_DOWN DPAD_DOWN DPAD_CENTER; sleep 4; shot baixando
for i in 1 2 3 4 5 6; do sleep 6; shot espera; done
sleep 25; shot inicio
key DPAD_RIGHT; sleep 4; shot inicio-foco
key DPAD_CENTER; sleep 2; shot filme-abrindo; sleep 8; shot filme-tocando
sleep 6; key DPAD_CENTER; sleep 1; key DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT; shot filme-controles
sleep 7; key BACK; sleep 1; key BACK; sleep 3; shot voltou
key DPAD_UP DPAD_UP DPAD_RIGHT DPAD_CENTER; sleep 3; shot aovivo
key DPAD_DOWN DPAD_RIGHT; sleep 7; shot previa
key DPAD_DOWN; sleep 6; shot previa-seguinte
key DPAD_CENTER; sleep 4; shot canal-cheio
sleep 5; key DPAD_UP; sleep 5; shot canal-trocado
sleep 5; key BACK; sleep 1; shot canal-voltou; key BACK; sleep 3
key DPAD_UP DPAD_UP DPAD_UP DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 3; shot filmes
key DPAD_DOWN DPAD_RIGHT DPAD_CENTER; sleep 5; shot detalhes
key BACK; sleep 2; key BACK; sleep 2; key DPAD_UP DPAD_UP DPAD_UP DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 3; shot series
key DPAD_DOWN DPAD_RIGHT DPAD_CENTER; sleep 5; shot episodios
key DPAD_CENTER; sleep 7; key DPAD_DOWN; sleep 1; key DPAD_DOWN; sleep 1; shot episodio-lista
adb shell am force-stop com.m3u.tv; sleep 1
adb shell am start -W -n com.m3u.tv/.MainActivity; sleep 3; shot reabrir-3s; sleep 4; shot reabrir-7s
sleep 20; key DPAD_UP DPAD_UP DPAD_UP DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 3; shot adultos
key DPAD_UP DPAD_UP DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 3; shot ajustes
key HOME; sleep 3; shot tela-da-tv
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -E "AndroidRuntime|com.m3u.tv|ExoPlayer|Displayed" | tail -400 > "$OUT/log.txt"
exit 0
