# PHONELOG — Arquitectura

> Estado: **propuesta arquitectónica v1** (Fase 0 cerrada, Fase 1 en curso).
> Documentos relacionados: `TECHNICAL-ROADMAP.md`, `snapshot.schema.json`,
> `ADR/0001-spring-boot-boundary.md`, `ANDROID-DATA-SOURCES.md`, `../design/DESIGN-SYSTEM.md`.

---

## 1. Qué es PHONELOG

PHONELOG hace observable **cómo cambia el estado de un teléfono Android con el tiempo**.
Captura *snapshots* del dispositivo, los guarda localmente, calcula *diffs* entre ellos y
presenta el resultado como historial, estadísticas y línea temporal de cambios.

**PHONELOG no es** un monitor en tiempo real, ni un antivirus, ni un analizador de tráfico.
No adivina causas: registra observaciones con su origen y su nivel de confianza.

### Principios no negociables

| # | Principio | Consecuencia arquitectónica |
|---|-----------|-----------------------------|
| P1 | **Local-first** | El sistema de registro vive en el dispositivo. No hay API remota, ni cuentas, ni telemetría. |
| P2 | **Sin servidor** | La app es **un solo proceso**: UI + lógica + recolección + almacenamiento. |
| P3 | **Honestidad del dato** | Cada dato declara su origen, su ventana temporal y su confianza (`alta`/`media`/`baja`). Nada se infiere como certeza. |
| P4 | **Permiso = capacidad** | Sin permiso la app funciona igual, simplemente con menos campos. Los permisos son opcionales, incrementales y reversibles. |
| P5 | **Degradación explícita** | Si un dato no está disponible, la UI lo dice ("no disponible"), no lo inventa ni lo estima. |
| P6 | **Cero dependencias de red** | Ninguna dependencia del cliente puede requerir Internet en runtime (ver §7). |

---

## 2. Restricciones reales que condicionan el diseño

Estas restricciones no son opiniones: son límites de la plataforma verificados en la
documentación oficial (ver `ANDROID-DATA-SOURCES.md` con enlaces).

| R1 | `UsageStatsManager`, `StorageStatsManager`, `PackageManager` y `StatFs` **solo existen dentro del proceso Android**. Ni JavaScript ni un JVM externo pueden invocarlos. |
|----|------------------------------------------------------------------------------------------------|
| R2 | Android ejecuta **ART**, no una JVM completa. No hay contenedor de servlets, ni JMX, ni `java.lang.management`. **Spring Boot no puede desplegarse en un APK** (ver ADR-0001). |
| R3 | El acceso a uso por aplicación (`PACKAGE_USAGE_STATS`) es un permiso de sistema que **el usuario concede manualmente en Ajustes**, no vía diálogo de runtime. |
| R4 | El acceso a almacenamiento por aplicación (`StorageStatsManager`) usa **el mismo** permiso que R3. Sin él solo se puede consultar el propio paquete. |
| R5 | La visibilidad de paquetes está **filtrada** desde Android 11 (API 30). `QUERY_ALL_PACKAGES` existe pero **requiere aprobación de Google Play**. |
| R6 | `UsageStatsManager.queryEvents()` conserva eventos **solo unos días** y devuelve `null` si el usuario no ha desbloqueado el dispositivo tras el arranque. |

---

## 3. Decisión clave: no existe un backend remoto

```
┌─────────────────────────────── TELÉFONO (todo el producto) ───────────────────────────────┐
│                                                                                           │
│   ┌─────────────────────┐        ┌──────────────────────┐      ┌────────────────────┐     │
│   │  UI  React Native   │  →     │  Puertos + dominio   │  ←   │  Módulo nativo     │     │
│   │  (TypeScript)       │        │  (TypeScript puro)   │      │  Kotlin (Android)  │     │
│   │  pantallas, tokens  │        │  derive/diff/format  │      │  UsageStats/StatFs │     │
│   └─────────────────────┘        └──────────────────────┘      │  StorageStats/Pkg  │     │
│                                                  │             └────────────────────┘     │
│                                                  ↓                                       │
│                                        ┌────────────────────┐                            │
│                                        │  Almacenamiento    │  snapshots JSON + índice   │
│                                        │  privado de la app │  (sin red, sin nube)       │
│                                        └────────────────────┘                            │
└───────────────────────────────────────────────────────────────────────────────────────────┘
                    │
                    │  exportación manual de un bundle .json  (opt-in, por el usuario)
                    ↓
┌───────────────────── PC DEL USUARIO / DESARROLLO (fuera del producto) ─────────────────────┐
│   tools/workbench  ·  Spring Boot  ·  localhost:8787  ·  H2 local                          │
│   ingesta bundles → diffs pesados → estadísticas → validación del motor de cambios         │
│   comparte  packages/phonelog-core  (Java puro, sin Spring, sin Android)                   │
└───────────────────────────────────────────────────────────────────────────────────────────┘
```

**Por qué esta forma y no otra**

- El producto entero cabe en el proceso de la app: no hay nada que un servidor aporte que
  justifique un socket, un `foreground service` permanente y el consumo de batería.
- El **motor de cambios** (la parte con más valor y más testable) se escribe **una sola vez**
  en Java puro (`packages/phonelog-core`), y se usa desde Android y desde el workbench.
- El workbench existe para lo que el móvil no debe hacer: análisis pesado en frío,
  re-simulación de diffs sobre históricos largos y validación del contrato de datos.

---

## 4. Componentes

| Componente | Ruta | Lenguaje | Responsabilidad | Estado |
|-----------|------|----------|-----------------|--------|
| App PHONELOG | `apps/phonelog-app` | TS + RN + Kotlin | Producto completo: UI, estado, dominio, recolección, persistencia | Fase 1 |
| Puertos de plataforma | `apps/phonelog-app/src/platform` | TS | Contrato `SnapshotSource` + adaptadores `demo` y `native` | Fase 1 |
| Dominio compartido | `packages/phonelog-core` | Java puro | Modelo de snapshot, motor de diff, confianza, estadística básica | Fase 2 |
| Módulo nativo | `apps/phonelog-app/android/.../collector` | Kotlin | Lectura real del dispositivo → `Snapshot` | Fase 3 |
| Workbench | `tools/workbench` | Java + Spring Boot | Ingesta de bundles, diffs, análisis, validación del contrato | Fase 2 (dev) |
| Prototipo visual | `Respuestas sobre alcance y sistema de diseño/` | HTML | Fuente de verdad visual (solo lectura, no se despliega) | Referencia |
| Grafo de código | `.codegraph/`, `graphify-out/` | — | Navegación para agentes y humanos | Ver `AGENTS.md` |

### Capas del frontend (dependencias unidireccionales)

```
screens/ ──► components/ ──► design/tokens
   │              
   ├──► state/ (reducer de navegación y preferencias)
   │
   └──► platform/ (puertos) ──► adaptadores: demoSource | nativeSource
                                   │
                                   └──► domain (derive/format)  ← TS puro, 100% testeable
```

Regla: **`domain` y `platform/types` no importan React ni React Native**.
Regla: **ningún componente lee directamente del módulo nativo**; todo pasa por un puerto.

---

## 5. Contrato de datos: el snapshot

El contrato es la pieza central: define qué se captura, con qué unidad, con qué origen y con
qué confianza. Está versionado (`schemaVersion`) y descrito en `snapshot.schema.json`.

```jsonc
{
  "schemaVersion": "1.0",
  "id": "snp_2026-08-13T19-40-00Z",
  "capturedAt": "2026-08-13T19:40:00Z",
  "device": {
    "manufacturer": "Google", "model": "Pixel 8", "androidRelease": "15", "sdkInt": 35,
    "securityPatch": "2026-08-05",
    "storage": { "totalBytes": 128000000000, "freeBytes": 42000000000 },  // StatFs · sin permiso
    "memory":  { "totalBytes": 8000000000, "availBytes": 3100000000, "lowMemory": false },
    "battery": { "levelPercent": 62, "charging": false, "cycleCount": null }
  },
  "capabilities": {                      // qué se pudo observar en esta captura
    "usageAccess": false,                // AppOpsManager · OPSTR_GET_USAGE_STATS
    "appStorageStats": false,            // StorageStatsManager por paquete
    "packageVisibility": "filtered"      // filtered | all (QUERY_ALL_PACKAGES aprobado)
  },
  "apps": [
    { "packageName": "com.spotify.music", "label": "Spotify",
      "versionName": "8.9.62", "versionCode": 1234,
      "firstInstallTime": "2024-02-01T10:00:00Z",   // PackageInfo · dato del sistema
      "lastUpdateTime":    "2026-08-09T03:14:00Z",
      "storageBytes": null, "dataBytes": null, "cacheBytes": null,  // null si no hay permiso
      "foregroundMillis": null, "lastTimeUsed": null }              // null si no hay permiso
  ],
  "observations": [                      // procedencia explícita de cada familia de datos
    { "field": "apps[].storageBytes", "source": "StorageStatsManager",
      "confidence": "media", "note": "Agregado por intervalos; no hay instante exacto por sesión." }
  ]
}
```

Puntos de diseño:

- **`null` = no observable**, y es un valor legítimo. La UI lo traduce a "no disponible"
  (P5). Nunca se rellena con 0, porque 0 significaría "medido y es cero".
- **`capabilities`** es un dato de primera clase: es lo que permite explicar *por qué* falta
  algo en el historial, y genera sus propios eventos (`USAGE_PERMISSION_CHANGED`).
- **`observations`** viaja con el dato: la UI muestra origen/confianza sin inventarlos.
- Unidades: bytes (`long`), duraciones en milisegundos (`long`), instantes en ISO-8601 UTC.

### Motor de cambios (en `phonelog-core`)

`DiffEngine.compare(a: Snapshot, b: Snapshot) → List<ChangeEvent>`

| Tipo | Se detecta por | Fuente | Confianza | Magnitud |
|------|----------------|--------|-----------|----------|
| `DEVICE_STORAGE_CHANGED` | Δ `device.storage.freeBytes` | StatFs | alta | según Δ relativo |
| `APP_INSTALLED` | paquete observado en B, no en A | PackageManager | alta (`firstInstallTime`) | 2 |
| `APP_REMOVED` | paquete en A, no en B | PackageManager | **baja** (puede ser cambio de visibilidad, R5) | 1 |
| `APP_UPDATED` | Δ `versionName`/`versionCode` | PackageManager | alta (`lastUpdateTime`) | 1 |
| `APP_STORAGE_CHANGED` | Δ `apps[].storageBytes` | StorageStatsManager | media (intervalo, no instante) | según Δ relativo |
| `APP_USAGE_CHANGED` | desviación frente a baseline móvil | UsageStatsManager | media (agregado) | según desviación |
| `USAGE_PERMISSION_CHANGED` | Δ `capabilities.usageAccess` | AppOpsManager | alta | 1 |

La **magnitud** (1–3) es la que decide el peso visual (acento latón vs. gris) en la línea
temporal, tal como está definido en el prototipo.

---

## 6. Capa de plataforma: cómo React Native habla con Android

```
screens → state → platform/SnapshotSource (puerto)
                        │
                        ├── demoSource.ts      · datos del prototipo, funciona en cualquier host
                        └── nativeSource.ts    · NativeModules.PhoneLogCollector  (Kotlin)
                                                        │
                                            android/.../collector/
                                              ├── SnapshotCollector.kt      orquesta la captura
                                              ├── UsageStatsProbe.kt        UsageStatsManager
                                              ├── StorageStatsProbe.kt      StorageStatsManager + StatFs
                                              ├── PackageInventoryProbe.kt  PackageManager
                                              ├── DeviceProbe.kt            Build + MemoryInfo + Battery
                                              ├── CapabilityProbe.kt        AppOpsManager
                                              └── SnapshotStore.kt          escritura local (JSON)
```

Reglas de frontera:

1. **El puente devuelve datos, no decisiones.** Kotlin entrega un `Snapshot` serializado;
   el motor de cambios no vive en el módulo nativo.
2. **Toda lectura lenta (`StorageStatsManager`) se hace fuera del hilo de UI** y con
   *timeout* + resultado parcial: una captura nunca falla entera por un probe.
3. **El puente es opcional**: si `NativeModules.PhoneLogCollector` no existe (entorno web de
   desarrollo, tests, Expo Go), `nativeSource` degrada a `demoSource` y la UI lo indica.
4. **Los permisos se piden en Ajustes, nunca por diálogo**: `CapabilityProbe` detecta el
   estado y la UI ofrece `Settings.ACTION_USAGE_ACCESS_SETTINGS`.

---

## 7. Persistencia y formato en el dispositivo

<cite>Decisión completa en ADR-0003.</cite> Resumen:

- Cada captura se guarda como **un documento JSON** (`snapshot_<iso>.json`) en el
  almacenamiento privado de la app. Es el mismo formato que ingiere el workbench: **un solo
  formato, cero conversiones**.
- Un **índice** (`index.json`) mantiene `id`, `capturedAt`, contadores y capacidades de cada
  snapshot para poder listar el historial sin abrir todos los ficheros.
- Se descarta una base de datos relacional en la Fase 1: el volumen real (decenas de
  snapshots × ~90 apps) no la justifica y añade una dependencia nativa. Si el índice supera
  los ~10 MB o el historial supera ~200 capturas, se migra a SQLite **detrás del mismo
  puerto** (`SnapshotStore`), sin tocar UI ni dominio.
- Nada sale del dispositivo salvo el **bundle de exportación** que el usuario genera y mueve
  a mano.

---

## 8. El workbench (Spring Boot) y su frontera

Viable y útil **solo fuera del dispositivo**:

| Hace | No hace |
|------|---------|
| Ingesta de bundles exportados (`POST /api/bundles`) | No habla con el teléfono |
| Diffs y estadísticas sobre históricos largos | No es requisito para que la app funcione |
| Validación del contrato `schema.json` (contratos de datos) | No almacena datos privados de forma remota |
| Laboratorio para el motor de cambios (re-simular, comparar algoritmos) | No expone nada fuera de `127.0.0.1` |

Restricciones del workbench: escucha en `127.0.0.1:8787`, H2 en fichero local, sin
dependencias cloud, sin telemetría. Su README declara explícitamente que **no forma parte del
producto enviado**.

---

## 9. Reglas de arquitectura (obligatorias para futuros cambios)

1. **Ningún servicio remoto, ninguna cuenta, ninguna telemetría.** Una dependencia que
   requiera red en runtime para funcionar es un rechazo automático.
2. **Ninguna dependencia nueva sin ADR.** Especialmente en el APK.
3. **Un solo motor de cambios.** Si una regla de diff existe en TS y en Java a la vez, es un
   bug: vive en `phonelog-core` (Java) y se replica en TS solo si el rendimiento lo exige,
   con test de paridad.
4. **Los puertos mandan.** UI → `platform/*` → nativo. Nunca al revés.
5. **Un dato sin origen y sin confianza no se muestra.** Si no se puede declarar la fuente,
   no se pinta (P3).
6. **Degradación antes que permiso.** Ninguna pantalla puede quedar bloqueada esperando un
   permiso.

---

## 10. Qué falta (y qué no se hace todavía)

- Recolección real: implementada como esqueleto Kotlin, **no compilada ni ejecutada en
  dispositivo en este repositorio** (ver estado de compilaciones en el roadmap).
- `MutationObserver`… no aplica: **no hay observación en tiempo real**, por decisión de
  alcance. La observación es por captura.
- Sincronización entre dispositivos: fuera de alcance (rompería P1 y P2).
- Notificaciones de cambios: depende de permiso de notificaciones y de trabajo en background.
  Fase 5, condicionada a que no degrade la batería.
