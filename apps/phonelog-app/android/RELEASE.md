# Publicar PHONELOG

Cómo se construye un APK de publicación, qué garantiza cada paso y qué **no** es
publicable aunque lo parezca.

---

## 1. Generar la clave (una sola vez, la haces tú)

Esta es la **clave de subida**. Al crear la app, Play App Signing guarda aparte la clave con la
que Google firma lo que reciben los usuarios. Si pierdes la de subida, se puede pedir a Google que
la sustituya; mientras tanto no podrás publicar actualizaciones.

En PowerShell, **fuera del repositorio y fuera de OneDrive**:

```powershell
New-Item -ItemType Directory -Force "$HOME\keys\phonelog"
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -v `
  -storetype PKCS12 `
  -keystore "$HOME\keys\phonelog\phonelog-upload.jks" `
  -alias phonelog-upload `
  -keyalg RSA -keysize 4096 -validity 10000
```

`keytool` pregunta la contraseña y los datos del certificado. No la escribas en el comando:
quedaría en el historial de la terminal. Usa solo letras, números y signos ASCII, sin `\`.

Comprueba que se creó y **haz una copia** en otro sitio (un gestor de contraseñas o un disco
externo), junto con su contraseña:

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -list -v -keystore "$HOME\keys\phonelog\phonelog-upload.jks"
```

Apunta la huella **SHA-256**: sirve para comprobar el paquete en el paso 4.

## 2. Decirle al build dónde está

Este repositorio se sincroniza con OneDrive. Un archivo con contraseñas dentro del proyecto
acabaría en la nube aunque Git lo ignore, así que va junto a la clave.

Crea `C:\Users\<usuario>\keys\phonelog\keystore.properties` con el Bloc de notas:

```properties
# Firma de PHONELOG. No copiar dentro del repositorio.
storeFile=C:/Users/<usuario>/keys/phonelog/phonelog-upload.jks
storePassword=LA_CONTRASEÑA
keyAlias=phonelog-upload
keyPassword=LA_CONTRASEÑA
```

Con PKCS12 las dos contraseñas son la misma. En la ruta usa `/`, no `\`.

Sin indicar nada, el build busca `android/keystore.properties`, que Git ignora. Si la ruta
indicada no existe, se detiene con un error.

## 3. Compilar

Sube antes `versionCode` en `app/build.gradle`: Play no acepta repetir un número.

```powershell
cd apps\phonelog-app\android
.\gradlew.bat :app:bundleRelease "-PphonelogKeystore=$HOME\keys\phonelog\keystore.properties"
```

Resultado: `app\build\outputs\bundle\release\app-release.aab`, con las cuatro arquitecturas.

**El AAB de Play se compila sin `-PreactNativeArchitectures`.** Play rechaza una app con
librerías nativas de 32 bits que no incluya también las de 64.

Para un APK suelto firmado con tu clave:

```powershell
.\gradlew.bat :app:assembleRelease "-PphonelogKeystore=$HOME\keys\phonelog\keystore.properties" "-PreactNativeArchitectures=arm64-v8a"
```

## 4. Comprobar antes de subir

```powershell
# La firma del AAB es la tuya: la SHA-256 debe coincidir con la del paso 1.
& "$env:JAVA_HOME\bin\keytool.exe" -printcert -jarfile app\build\outputs\bundle\release\app-release.aab

# La del APK, y que no sea la de depuración (CN=Android Debug).
$bt = Get-ChildItem "$env:LOCALAPPDATA\Android\Sdk\build-tools" | Sort-Object { [version]($_.Name -replace '-.*') } | Select-Object -Last 1
& "$($bt.FullName)\apksigner.bat" verify --print-certs app\build\outputs\apk\release\app-release.apk

# Permisos fusionados, copias de seguridad, tráfico sin cifrar y tamaño.
cd ..
node scripts\check-apk.mjs android\app\build\outputs\apk\release\app-release.apk
```

Guarda `app\build\outputs\mapping\release\mapping.txt` con cada versión publicada. El AAB ya lo
incluye para Play, pero sin tu copia no podrás leer un error que te llegue por otro lado.

## 5. Probar en un dispositivo

```bash
sh scripts/test-device.sh        # desde apps/phonelog-app, con un teléfono conectado
```

Detecta la arquitectura, compila para ella, abre la release y pasa las pruebas instrumentadas.

---

## Qué hace el build según lo que encuentre

| Situación | Resultado | ¿Publicable? |
|---|---|---|
| Con `keystore.properties` (o `-PphonelogKeystore`) | firmado con tu clave | **Sí** |
| Con `-PallowDebugSigningForRelease=true` | firmado con la clave de depuración | **No** — solo para instalarlo y probarlo |
| Sin ninguna de las dos | **sin firmar** | No — ni siquiera se instala |

La tercera es el valor por defecto a propósito. Antes el `build.gradle` firmaba release
con la clave de depuración, que produce un APK con aspecto de definitivo y que **Play
rechaza**: todo el mundo tiene esa clave, así que no identifica a nadie.

Para probar la variante release en un dispositivo propio:

```bash
./gradlew.bat :app:assembleRelease -PreactNativeArchitectures=arm64-v8a \
  -PallowDebugSigningForRelease=true
```

El build avisa por consola de que ese APK no es publicable.

---

## Variante `qa`

```bash
./gradlew.bat :app:assembleQa :app:assembleQaAndroidTest -PtestBuildType=qa \
  -PreactNativeArchitectures=armeabi-v7a
```

Es la release sin R8 y firmada con la clave de depuración. Sirve para pasar las pruebas
instrumentadas, que buscan las clases por su nombre, y para teléfonos casi llenos: pesa 17 MB
frente a los 30 de `debug`. **No es publicable.**

---

## Si el build falla con un error de certificado

```
Got SSL handshake exception during request.
  (certificate_unknown) PKIX path building failed:
    unable to find valid certification path to requested target
```

**Causa en este equipo (comprobada el 15-12-2026): Kaspersky Endpoint Security.** Analiza
parte de las conexiones HTTPS presentando un certificado firmado por su propia autoridad.
Windows confía en ella —por eso funcionan el navegador y `curl`—, pero Java y Node traen su
propia lista y no la conocen. No lo hace siempre ni con todos los servidores, y por eso el
fallo aparece y desaparece.

**Solución: usar la lista de Windows.** La verificación sigue activa.

```bash
# Gradle
./gradlew.bat :app:bundleRelease -Djavax.net.ssl.trustStoreType=Windows-ROOT
# npm
NODE_OPTIONS=--use-system-ca npm ci        # PowerShell: $env:NODE_OPTIONS='--use-system-ca'
```

Para no escribirlo cada vez, añade a tu `gradle.properties` **personal** (el de
`GRADLE_USER_HOME`, no el del repositorio, porque solo existe en Windows):

```properties
systemProp.javax.net.ssl.trustStoreType=Windows-ROOT
```

**Lo que no hay que hacer:** desactivar la verificación de certificados en Gradle o en npm.
Eso convierte cualquier compilación futura en una oportunidad para que alguien sustituya una
dependencia.

## R8 (minificación)

Está **activado** en release (`enableProguardInReleaseBuilds = true`).

R8 elimina y renombra lo que no ve usado. En esta app hay cuatro cosas que no se alcanzan
con una llamada normal y que por tanto hay que proteger explícitamente:

1. **Los puentes nativos** (`PhoneLogCollectorModule` y `ExpansionModule`): solo los llama
   JavaScript. Para R8 son código muerto.
2. **`CaptureWorker`**: Android lo instancia por nombre de clase, leído de la base de datos
   de WorkManager. Si se renombra, las capturas periódicas dejan de ejecutarse al
   actualizar y el historial se llena de huecos **sin ningún error visible**.
3. **El núcleo `phonelog-core`**: viaja como fuente dentro del APK y se serializa al
   cliente por nombre de método.
4. **La base de WorkManager** (`WorkDatabase_Impl`): Room la crea por reflexión con su
   constructor vacío. Sin la regla, la release **se cierra al abrirse**. Pasó el 15-12-2026 y
   ninguna prueba lo detectó, porque todas corren sin R8.

Si alguna vez se añade un módulo nativo nuevo, hay que añadir su `-keep`. La forma de
comprobarlo no es leer el mapping: es **instalar el release y recorrer la app**.

### Verificación mínima tras cambiar reglas

```bash
cd ..   # apps/phonelog-app
sh scripts/smoke-release.sh android/app/build/outputs/apk/release/app-release.apk
```

Instala, abre sin Metro y comprueba que la app sigue viva a los 15 segundos. Si no, enseña el error.

Y en la app: abrir Inicio, capturar desde Ajustes, abrir Historial y «¿Qué cambió?». Si
el puente estuviera roto, la pantalla de carga no pasaría de «Abriendo tu historial…». Abre
también el Centro de control: usa el otro módulo nativo.

---

## Vulnerabilidades conocidas en npm

`npm audit --omit=dev` señala tres moderadas que son una sola cadena: `css-what` → `css-select` →
`react-native-svg`. Se aceptan en la 1.0 (revisado el 16-12-2026):

- **No llegan al APK.** Solo las usa `react-native-svg/css`, que la app no importa. Ninguna de las
  681 fuentes del paquete JavaScript de la release viene de `css-select` ni de `css-what`.
- El arreglo automático baja `react-native-svg` de la versión 15 a la 10, y esa pieza dibuja todos
  los iconos y gráficos.

Sin `--omit=dev` salen 28: las otras 25 son un único aviso de `glob` que arrastra Jest. Son
herramientas de desarrollo y no viajan en la app.

Vuelve a mirarlo si se importa `react-native-svg/css` o cuando `react-native-svg` publique una
versión compatible que las corrija.

---

## Antes de subir a Play

**El paquete**

- [ ] Clave de publicación creada, guardada fuera del repositorio y con copia (§1).
- [ ] `versionCode` incrementado en `app/build.gradle`.
- [ ] AAB compilado con las cuatro arquitecturas.
- [ ] `check-apk.mjs` sin avisos.
- [ ] Probado el APK **de release**, no solo el de `qa`, en un teléfono de 64 bits y en uno con
      Android 8 u 8.1 (`minSdk` 26).
- [ ] `mapping.txt` guardado.

Lo que hay que declarar en Play Console, la justificación de cada permiso y los textos que hay que
evitar están en [`docs/release/GOOGLE-PLAY.md`](../../../docs/release/GOOGLE-PLAY.md).
