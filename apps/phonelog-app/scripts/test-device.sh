#!/bin/sh
# Valida PHONELOG en el dispositivo conectado, sea de 32 o de 64 bits: compila para su ABI,
# comprueba que la release con R8 arranca y pasa las pruebas instrumentadas.
#
#   sh scripts/test-device.sh [--sin-benchmarks]
#
# Con varios dispositivos conectados, elige uno: ANDROID_SERIAL=<serie> sh scripts/test-device.sh
# No borra datos: actualiza la app instalada. Las pruebas usan sus propias bases de datos.
# El informe queda en android/app/build/reports/dispositivo/.
set -eu
cd "$(dirname "$0")/.."
export MSYS_NO_PATHCONV=1
export ADB="${ADB:-adb}"
APP=com.phonelogapp
prop() { "$ADB" shell getprop "$1" | tr -d '\r'; }

ABI=$(prop ro.product.cpu.abi)
SDK=$(prop ro.build.version.sdk)
PAGE=$("$ADB" shell getconf PAGE_SIZE 2>/dev/null | tr -d '\r' || true)
OUT=android/app/build/reports/dispositivo
mkdir -p "$OUT"
REPORT="$OUT/$(prop ro.product.model | tr -c 'A-Za-z0-9\n' '-')-api$SDK-$ABI.txt"
echo "$(prop ro.product.manufacturer) $(prop ro.product.model) · Android $(prop ro.build.version.release) (API $SDK) · $ABI · página ${PAGE:-?}" | tee "$REPORT"

GRADLE=./gradlew
case "$(uname -s)" in MINGW* | MSYS* | CYGWIN*) GRADLE=./gradlew.bat ;; esac
(cd android && $GRADLE :app:assembleRelease :app:assembleQa :app:assembleQaAndroidTest \
  -PtestBuildType=qa -PallowDebugSigningForRelease=true -PreactNativeArchitectures="$ABI")

APK=android/app/build/outputs/apk
node scripts/check-apk.mjs "$APK/release/app-release.apk" | tee -a "$REPORT"
sh scripts/smoke-release.sh "$APK/release/app-release.apk" | tee -a "$REPORT"
# `tee` esconde el código de salida de lo que va antes: se comprueba el resultado escrito.
for expected in '✓ cumple' '✓ arranca y sigue viva'; do
  grep -q "$expected" "$REPORT" || { echo "✗ falta «$expected»: $REPORT"; exit 1; }
done

"$ADB" install -r "$APK/qa/app-qa.apk"
"$ADB" install -r "$APK/androidTest/qa/app-qa-androidTest.apk"
set -- "$@" ""
FILTER=""
[ "$1" = "--sin-benchmarks" ] && FILTER="-e notClass $APP.collector.store.HistoryScaleBenchmarkTest,$APP.collector.CaptureCostBenchmarkTest"
# Corren sueltas en el teléfono y escriben allí: por Wi-Fi, un corte de ADB perdería el resultado.
REMOTE=/data/local/tmp/phonelog-pruebas.txt
"$ADB" shell "rm -f $REMOTE; nohup sh -c 'am instrument -w $FILTER $APP.test/androidx.test.runner.AndroidJUnitRunner > $REMOTE 2>&1; echo FIN >> $REMOTE' >/dev/null 2>&1 &"
tries=0
until "$ADB" shell "tail -n 1 $REMOTE" 2>/dev/null | grep -q '^FIN'; do
  tries=$((tries + 1))
  [ "$tries" -lt 180 ] || { echo "✗ las pruebas no terminan tras 30 minutos"; exit 1; }
  sleep 10
done
"$ADB" shell "cat $REMOTE; rm -f $REMOTE" | tr -d '\r' | tee -a "$REPORT"
"$ADB" uninstall $APP.test >/dev/null

# Se deja la release, no la variante de pruebas.
"$ADB" install -r "$APK/release/app-release.apk"
if ! grep -q '^OK (' "$REPORT"; then
  echo "✗ hay pruebas que no pasan: $REPORT"
  exit 1
fi
echo "✓ informe: $REPORT"
