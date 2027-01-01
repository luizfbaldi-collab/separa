#!/bin/bash
adb root; sleep 3; adb wait-for-device
for v in antiga nova; do
  adb uninstall app.clonavoz >/dev/null 2>&1; adb install -r $v.apk; adb logcat -c
  python3 testes/abrir.py $v
  adb logcat -d | grep -E "FATAL|OutOfMemory|E ClonaVoz" -A6 | head -20
done
SO_EDITOR=1 ./testes/emulador.sh
