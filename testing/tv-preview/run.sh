#!/usr/bin/env bash
# Walks through the TV app with remote-control keys only and saves a picture of every screen.
set -u
OUT=${1:-/tmp/telas}; APK=$2; mkdir -p "$OUT"; N=0
key() { for k in "$@"; do adb shell input keyevent "KEYCODE_$k"; sleep 0.7; done; }
shot() { N=$((N+1)); adb exec-out screencap -p > "$OUT/$(printf %02d $N)-$1.png"; }
adb install -r "$APK" || exit 1
adb shell cmd locale set-app-locales com.m3u.tv --locales pt-BR
adb logcat -c
adb shell am start -W -n com.m3u.tv/.MainActivity
sleep 12; shot entrar
if ! adb shell dumpsys activity activities | grep -q "ResumedActivity.*com.m3u.tv"; then
  adb logcat -d -b crash > "$OUT/crash.txt"; exit 0
fi
adb shell input text "10.0.2.2:8080"; sleep 1; key DPAD_DOWN
adb shell input text teste; sleep 1; key DPAD_DOWN
adb shell input text errada; sleep 1; key DPAD_DOWN; key DPAD_CENTER; sleep 5; shot senha-errada
key DPAD_UP; for i in 1 2 3 4 5 6; do key DEL; done
adb shell input text teste; sleep 1; key DPAD_DOWN; key DPAD_CENTER; sleep 2; shot importando
sleep 25; shot inicio
key DPAD_RIGHT DPAD_RIGHT; sleep 3; shot inicio-foco
key DPAD_DOWN; sleep 3; shot inicio-segunda-fileira
key DPAD_DOWN DPAD_DOWN; sleep 2; shot inicio-canais
key DPAD_UP DPAD_UP DPAD_UP; sleep 1
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER; sleep 2; shot favorito
key DPAD_CENTER; sleep 9; shot filme-tocando
sleep 6; shot filme-sem-controles
key DPAD_RIGHT; sleep 1; shot filme-avancar
sleep 1; key BACK; sleep 1; key BACK; sleep 3; shot volta-ao-inicio
key DPAD_UP DPAD_UP DPAD_RIGHT DPAD_CENTER; sleep 3; shot aovivo
key DPAD_DOWN DPAD_RIGHT DPAD_CENTER; sleep 8; shot canal-tocando
sleep 5; key DPAD_UP; sleep 6; shot canal-seguinte
key BACK; sleep 1; key BACK; sleep 2
key BACK; sleep 2; key DPAD_UP DPAD_UP DPAD_UP DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 3; shot filmes
key DPAD_DOWN DPAD_RIGHT DPAD_CENTER; sleep 4; shot detalhes
key BACK; sleep 2; key BACK; sleep 2; key DPAD_UP DPAD_UP DPAD_UP DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 3; shot series
key DPAD_DOWN DPAD_RIGHT DPAD_CENTER; sleep 4; shot episodios
key DPAD_CENTER; sleep 8; shot episodio-tocando
key BACK; sleep 1; key BACK; sleep 1; key BACK; sleep 1; key BACK; sleep 2
key DPAD_UP DPAD_UP DPAD_UP DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 2; shot favoritos
key DPAD_RIGHT DPAD_CENTER; sleep 2; adb shell input text mare; sleep 2; shot busca
key BACK; sleep 2; key DPAD_UP DPAD_UP DPAD_UP DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_RIGHT DPAD_CENTER; sleep 2; shot ajustes
key DPAD_DOWN DPAD_CENTER; sleep 6; shot clima-fixo
adb logcat -d -b crash > "$OUT/crash.txt"
adb logcat -d | grep -E "AndroidRuntime|com.m3u.tv|ExoPlayer" | tail -300 > "$OUT/log.txt"
exit 0
