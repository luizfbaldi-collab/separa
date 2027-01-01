#!/bin/bash
# instala o app no Android emulado e roda as duas funcoes de verdade
P=app.clonavoz; D=/data/data/$P; S='--es voice 1 --es title teste'
adb root; sleep 3; adb wait-for-device
adb install -r clonavoz/app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell am start -W -n $P/.MainActivity; sleep 6
U=$(adb shell stat -c %u $D | tr -d '\r')
adb shell mkdir -p $D/files/voices $D/files/models $D/cache
for f in testes/p/* testes/v/*; do adb push $f $D/files/models/ >/dev/null; done
adb push testes/ref_b.wav $D/files/voices/1.wav; adb push testes/fonte.m4a $D/cache/gravacao.m4a
echo '{"id":"1","name":"Teste","seconds":10}' > /tmp/1.json; adb push /tmp/1.json $D/files/voices/1.json
adb shell "chown -R $U:$U $D/files $D/cache; restorecon -RF $D"
adb logcat -c
go() {
  n=$1; shift; adb shell am start-foreground-service -n $P/.JobService $S "$@"
  max=0
  for i in $(seq 1 150); do
    pid=$(adb shell pidof $P | tr -d '\r'); [ -z "$pid" ] && { echo "EMU $n: PROCESSO MORREU em ${i}x2 s"; break; }
    m=$(adb shell "grep VmHWM /proc/$pid/status" | tr -dc 0-9); [ -n "$m" ] && max=$((m/1024))
    sleep 2; adb shell ls $D/files/running >/dev/null 2>&1 || break
  done
  echo "EMU $n: pico ${max} MB, audios: $(adb shell ls $D/files/audios | tr '\n' ' ')"
}
if [ -n "$SO_EDITOR" ]; then python3 testes/editor.py; adb logcat -d | grep -E "FATAL|E ClonaVoz|UriGrants|Permission Denial" -A12 | head -40; exit 0; fi
go troca -d file://$D/cache/gravacao.m4a
adb shell pidof $P >/dev/null || { adb shell am start -W -n $P/.MainActivity; sleep 4; }
go texto --es text "'[alegre] Bom dia! [triste] Este é um teste, no Android, com vírgulas. Funcionou?'" --ez preview false

go previa --es text "'[bravo] Prévia rápida.'" --ez preview true --ed speed 1.3; echo "EMU previa: $(adb shell ls -la $D/cache/previa.wav)"
ID=$(adb shell ls $D/files/audios | grep wav | tail -1 | tr -dc 0-9)
go efeito --es source $ID --es fx "'{\"reverb\":0.4,\"room\":2,\"delay\":0.5,\"time\":0.3,\"repeat\":0.4,\"volume\":4,\"normalize\":true}'" --ez preview false; echo "EMU efeito: $(adb shell ls -la $D/files/audios | tail -2 | tr '\n' ' ')"

python3 testes/editor.py
adb logcat -d | grep -E 'AndroidRuntime|E ClonaVoz' | head -30

P=app.separa; D=/data/data/$P; S='--es name teste'
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell am start -W -n $P/.MainActivity; sleep 6
U=$(adb shell stat -c %u $D | tr -d '\r')
adb shell mkdir -p $D/files/models $D/cache
adb push testes/s/d4.onnx $D/files/models/STEMS4.onnx; adb push testes/s/d6.onnx $D/files/models/STEMS6.onnx; adb push testes/s/drums.onnx $D/files/models/DRUMS.onnx
adb push testes/fonte.m4a $D/cache/musica.m4a
adb shell "chown -R $U:$U $D/files $D/cache; restorecon -RF $D"
go2() {
  n=$1; shift; adb shell am start-foreground-service -n $P/.SepService $S "$@" -d file://$D/cache/musica.m4a
  max=0
  for i in $(seq 1 200); do
    pid=$(adb shell pidof $P | tr -d '\r'); [ -z "$pid" ] && { echo "EMU $n: PROCESSO MORREU em ${i}x2 s"; break; }
    m=$(adb shell "grep VmHWM /proc/$pid/status" | tr -dc 0-9); [ -n "$m" ] && max=$((m/1024))
    sleep 2; adb shell ls $D/files/running >/dev/null 2>&1 || break
  done
  echo "EMU $n: pico ${max} MB, pasta: $(adb shell "ls $D/files/songs/*" | tr '\n' ' ')"
}
go2 separa-voz --es mode vocal --ez six false
go2 separa-bateria --es mode drums --ez six true
adb logcat -d | grep -E "AndroidRuntime|ClonaVoz|DEBUG  |libc  |lowmemorykiller|onnxruntime|ForegroundService|Separa" | head -80
exit 0
# 1.2
# 1.2b
# 1.3
# 1.5
# 1.7
# 1.7b
# 1.8b
