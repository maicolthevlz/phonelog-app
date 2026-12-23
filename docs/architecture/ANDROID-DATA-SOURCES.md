# PHONELOG — Fuentes de datos de Android

> Estado: **investigación cerrada** (Fase 1); permisos y módulo revisados el 2026-12-15. Cada afirmación de este documento está
> verificada contra la documentación oficial de Android, enlazada al final. El código que
> la implementa vive en `apps/phonelog-app/android/.../collector/`.

Este documento existe por una razón concreta: **nada del sistema se inventa**. No se asume
que una estadística exista, ni que un permiso baste, ni que una API devuelva siempre datos.
Cada campo del snapshot declara su API, su permiso y su forma de degradarse.

---

## 1. Las tres capas de datos

| Capa | Qué exige | Qué aporta | Qué pierde sin ella |
|------|-----------|------------|---------------------|
| **Sin permiso** | Nada | Estado del dispositivo, inventario de paquetes visible, versiones y fechas | Nada del inventario; solo paquetes visibles (R5) |
| **Acceso de uso** (`PACKAGE_USAGE_STATS`) | El usuario lo concede en Ajustes (R3) | Almacenamiento por app, uso por app | Todos los campos de uso y almacenamiento por app son `null` |
| **Nunca** | — | — | Notificaciones, red, ubicación, contactos: fuera de alcance (P1) |

Regla transversal: sin capacidad, el campo viaja como **`null` = no observable**, y la UI
lo dice ("no disponible"). Nunca se rellena con `0` (P5); `0` significaría "medido y es cero".

---

## 2. Datos sin permiso (siempre disponibles)

| Campo del snapshot | API | Notas verificadas |
|--------------------|-----|-------------------|
| `device.storage` (`totalBytes`, `freeBytes`) | `StatFs` sobre `filesDir` | Sin permisos. `freeBytes` usa `availableBytes` (lo que apps pueden usar), no `freeBytes` (reservado al sistema). |
| `device.memory` (`totalBytes`, `availBytes`, `lowMemory`) | `ActivityManager.MemoryInfo` | Sin permisos. `getMemoryInfo()` no está en la lista de APIs restringidas. |
| `device.battery` (`levelPercent`, `charging`) | Broadcast *sticky* `ACTION_BATTERY_CHANGED` con receptor `null` | Sin permisos y sin registrar nada: solo se lee la última lectura publicada. |
| `device.battery.cycleCount` | `BatteryManager.EXTRA_CYCLE_COUNT` | **Solo API 34+.** Antes no existe: `null`, no `0`. |
| `device.*` (identidad) | `Build.MANUFACTURER / MODEL / VERSION.RELEASE / SDK_INT / VERSION.SECURITY_PATCH` | Sin permisos. |
| `apps[]` | `PackageManager.getInstalledPackages` | Sin permiso, pero **filtrado desde Android 11** (R5). En API 33+ la variante moderna es `PackageInfoFlags.of(0)`. |
| `apps[].label` | `ApplicationInfo.loadLabel` | Sin permisos. |
| `apps[].versionName` | `PackageInfo.versionName` | Dato del sistema. |
| `apps[].versionCode` | `PackageInfo.longVersionCode` (API 28+; `versionCode` antes) | Dato del sistema. |
| `apps[].firstInstallTime` / `lastUpdateTime` | `PackageInfo` | Instantes que **proporciona el sistema** (confianza alta). `0` = no declarado → `null`. |

### R5 en detalle: visibilidad de paquetes

Desde Android 11 (API 30), `getInstalledPackages` devuelve **solo** los paquetes visibles
para la app: los suyos, los declarados en `<queries>` y poco más. Consecuencias:

- El manifiesto declara en `<queries>` el intent `MAIN`/`LAUNCHER`: hace visibles las apps con
  icono, que son las que el usuario reconoce. Los servicios internos sin icono siguen ocultos.
- Ampliar la visibilidad no es instalar: si una app aparece por primera vez pero su
  `firstInstallTime` es anterior a la captura previa, el motor no emite `APP_INSTALLED`.
- PHONELOG **no pide `QUERY_ALL_PACKAGES`**: la política de Play restringe ese permiso a
  casos (buscadores, antivirus, gestores de ficheros, navegadores…) y un registro del
  dispositivo no encaja. Se prefiere un inventario honestamente filtrado a uno completo a
  costa de violar la política.
- Por eso `APP_REMOVED` tiene confianza **baja** en el motor: un paquete que desaparece
  puede ser una desinstalación **o** una pérdida de visibilidad. El evento lo dice.
- `capabilities.packageVisibility` (`filtered`/`all`) declara qué se estaba viendo. El
  módulo nativo lo decide **leyendo el manifiesto real** (si declara `QUERY_ALL_PACKAGES`),
  no estimándolo.

---

## 3. Acceso de uso (`PACKAGE_USAGE_STATS`)

### 3.1 Naturaleza del permiso

- `PACKAGE_USAGE_STATS` es un permiso **de sistema** (`signature|privileged|development|appop`):
  declararlo en el manifiesto solo **expresa la intención**; no se concede con el diálogo de
  runtime. El usuario lo habilita a mano en **Ajustes → Acceso de uso**.
- La app lleva al usuario ahí con `Settings.ACTION_USAGE_ACCESS_SETTINGS`; no puede
  concedérselo ni saber si lo hará. Tras volver, se vuelve a consultar.
- Comprobación del estado, en cada captura (el usuario puede retirarlo cuando quiera):
  `AppOpsManager.checkOpNoThrow(OPSTR_GET_USAGE_STATS, uid, package)` — `unsafeCheckOpNoThrow`
  desde API 29. `MODE_ALLOWED` = concedido.
- En Play, el permiso exige justificación en la declaración de permisos; el uso de PHONELOG
  (historial de uso por aplicación, en el dispositivo) es su caso de uso central.

### 3.2 Almacenamiento por app (`StorageStatsManager`)

`queryStatsForPackage(UUID, packageName, UserHandle)` → `StorageStats` con
`appBytes` (código+recursos), `dataBytes`, `cacheBytes`.

- **API 26+**; su propio paquete no requiere permiso, **consultar otro sí** (si no,
  `SecurityException`). PHONELOG no tiene caso de uso para su propio tamaño.
- La documentación avisa: «puede tardar varios segundos, debe llamarse desde un hilo de
  trabajo». Por eso la captura lo ejecuta en el executor del módulo nativo y **un paquete
  que falla no tumba la captura**: se devuelve resultado parcial.
- Alternativas agregadas (`queryStatsForUser`, `queryExternalStatsForUser`) exigen el
  permiso siempre; no se usan.

### 3.3 Uso por app (`UsageStatsManager`)

Dos fuentes, en este orden:

1. **`queryEvents(begin, end)`** — emparejar `ACTIVITY_RESUMED` con `ACTIVITY_PAUSED`
   (`ACTIVITY_STOPPED`, API 29+) da la duración exacta de la ventana observada. Límites
   verificados:
   - el sistema **conserva los eventos solo unos días**;
   - desde Android 11 devuelve **`null`** si el dispositivo no se ha desbloqueado desde el
     arranque (usuario bloqueado ⇒ almacenamiento cifrado no disponible).
2. **`queryUsageStats(INTERVAL_DAILY, begin, end)`** — agregados por cubos
   (`totalTimeInForeground`, `lastTimeUsed`). Sobrevive más tiempo, pero un cubo puede
   solaparse con la ventana: por eso es el *fallback* y su confianza es media.

La ventana de uso es **desde la captura anterior hasta ahora**: es lo que convierte
capturas sueltas en un historial comparable y lo que hace que "habitual" tenga sentido.
Los eventos abiertos al cerrar la ventana se cuentan hasta el final de la ventana (es la
única duración que se puede afirmar sin esperar al evento de pausa).

### 3.4 Concesión y retirada del permiso

`capabilities.usageAccess` se captura en cada snapshot. El motor compara estados y emite
`USAGE_PERMISSION_CHANGED` (confianza alta): conceder y retirar el acceso **son cambios en
sí mismos**, no ruido.

---

## 4. Qué NO se lee (decisiones de alcance)

| Familia | API que lo daría | Por qué no |
|---------|------------------|------------|
| Notificaciones | `NotificationListenerService` (permiso especial + servicio permanente) | Requiere servicio y permiso invasivo; rompe P2 (un solo proceso, sin servicio). |
| Tráfico de red | `NetworkStatsManager` | Fuera del objetivo (PHONELOG no analiza tráfico) y obliga al mismo permiso de uso para datos de terceros. |
| Ubicación, contactos, SMS | APIs correspondientes | Nunca: no hacen falta para el objetivo (P1). |
| Ficheros del usuario | `MANAGE_EXTERNAL_STORAGE` | Política de Play extremadamente restrictiva y ajeno al objetivo. |

---

## 5. Permisos que declara el APK

| Permiso | Dónde | Motivo |
|---------|-------|--------|
| `PACKAGE_USAGE_STATS` | `AndroidManifest.xml` principal, con `tools:ignore="ProtectedPermissions"` | Expresar la intención; el usuario lo concede en Ajustes (R3). |
| `POST_NOTIFICATIONS` | `AndroidManifest.xml` principal | Alertas opcionales. Se pide al encender la primera, no al abrir. |
| `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE` | Los añade WorkManager | Captura periódica. La app no inicia servicios en primer plano ni tiene red. |
| `INTERNET` | **Solo** `src/debug/AndroidManifest.xml` | Metro necesita red local en depuración. El APK de producción **no declara red** (P6). |
| `QUERY_ALL_PACKAGES` | **No se declara** | Restringido por Play; el inventario se declara como filtrado (R5). |

`minSdk 26`: `StorageStatsManager` existe desde API 26 y PHONELOG prefiere una sola ruta de
código antes que un modo degradado distinto para API 24–25.

---

## 6. Módulo nativo (implementación)

`apps/phonelog-app/android/app/src/main/java/com/phonelogapp/collector/`

```
PhoneLogCollectorModule.kt      puente: captura, historial paginado, comparación, preferencias
PhoneLogCollectorPackage.kt     registro de los dos módulos nativos
CaptureService.kt               orquesta la captura y guarda los cambios del motor canónico
CoreWire.kt                     tipos del núcleo → WritableMap para el puente
AppIcons.kt                     iconos reales, dibujados una vez y cacheados en disco
store/SnapshotRepository.kt     SQLite: historial, paginación, retención, restauración
work/CaptureWorker.kt           captura periódica con WorkManager
probes/                         una clase por fuente de datos
```

El segundo módulo, `expansion/ExpansionModule.kt`, cubre el centro de control
([EXPANSION-ARCHITECTURE.md](../EXPANSION-ARCHITECTURE.md)).

Reglas que cumple el módulo:

1. **El puente devuelve datos, no decisiones.** No hay reglas de diff en Kotlin: viven en
   `packages/phonelog-core` (regla 3 de arquitectura).
2. **Nada lento en el hilo de UI.** Las capturas van en un executor propio y las
   lecturas en otro, para que abrir una pantalla no espere a que termine una captura.
3. **Una lectura que falla no tumba la captura.** Cada probe degrada a parcial y
   `observations` lo declara.
4. **Errores de permiso explícitos.** `SecurityException` se convierte en
   `E_PHONELOG_PERMISSION`, que el cliente traduce a una petición de Acceso de uso.

> `listChanges()` devuelve los cambios reales: el motor canónico viaja en el APK desde el
> ADR-0006.

---

## 7. Verificación manual en dispositivo

1. `npm run android` (debug: incluye `INTERNET` para Metro).
2. Conceder **Acceso de uso** desde la app (abre Ajustes) y comprobar que
   `getCapabilities()` cambia a `usageAccess: true`.
3. `capture()` → la captura aparece en el Historial (se guarda en SQLite).
4. Segunda captura → los campos de uso/almacenamiento por app dejan de ser `null`;
   `observations` declara la fuente de cada familia.
5. Retirar el permiso → la siguiente captura vuelve a `null` y el motor verá
   `USAGE_PERMISSION_CHANGED`.
6. Ajustes → Exportar JSON → mover el archivo al PC → `POST /api/bundles` en el banco de trabajo →
   el informe debe declarar `coherent: true`.

---

## 8. Referencias oficiales

- `UsageStatsManager` (eventos, retención de días, `null` sin desbloqueo, permiso):
  https://developer.android.com/reference/android/app/usage/UsageStatsManager
- `StorageStatsManager` (permiso por paquete, lentitud, hilos de trabajo):
  https://developer.android.com/reference/android/app/usage/StorageStatsManager
- `PackageManager.getInstalledPackages` y visibilidad de paquetes:
  https://developer.android.com/training/package-visibility
- Política de Play para `QUERY_ALL_PACKAGES`:
  https://support.google.com/googleplay/android-developer/answer/10158779
- `AppOpsManager` (comprobación del acceso de uso):
  https://developer.android.com/reference/android/app/AppOpsManager
- `Settings.ACTION_USAGE_ACCESS_SETTINGS`:
  https://developer.android.com/reference/android/provider/Settings#ACTION_USAGE_ACCESS_SETTINGS
- `StatFs` / `ActivityManager.MemoryInfo` / `BatteryManager`:
  https://developer.android.com/reference/android/os/StatFs ·
  https://developer.android.com/reference/android/app/ActivityManager.MemoryInfo ·
  https://developer.android.com/reference/android/os/BatteryManager
