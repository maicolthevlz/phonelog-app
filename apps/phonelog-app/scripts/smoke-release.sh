#!/bin/sh
# Instala la release minificada en el dispositivo conectado, la abre sin Metro y comprueba
# que sigue viva. Las pruebas instrumentadas corren sin R8: un fallo de minificación solo se
# ve aquí.
#
#   sh scripts/smoke-release.sh <app-release.apk>
set -eu
ADB="${ADB:-adb}"
APP=com.phonelogapp

"$ADB" install -r "$1"
"$ADB" shell am force-stop $APP
"$ADB" logcat -b crash -c
"$ADB" shell am start -W -n $APP/.MainActivity
sleep 15
if ! "$ADB" shell pidof $APP; then
  echo "✗ la app se cerró al arrancar"
  "$ADB" logcat -b crash -d
  exit 1
fi
echo "✓ arranca y sigue viva"
