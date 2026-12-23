# Arranque sin reconstruir el historial

**Estado: integrado el 2026-12-15.** Este documento era el plan; se conserva por las mediciones y
las razones. Cómo quedó, cuando difiere de lo que se propone abajo:

| Propuesta | Cómo quedó |
|---|---|
| `getSnapshotApps(id)` | `getSnapshot(id)`: devuelve la captura completa, no solo sus apps |
| Cabeceras + apps de la última | `listSnapshotSummaries()` + `listRecentSnapshots()` |
| `appHistory(packageName)` | `getAppHistory(packageName, limit)` |
| `list()` reconstruye cada fila | Sigue devolviendo todo, pero las capturas **comparten** los estados que no cambian |
| — | La línea temporal se pagina en SQL y la comparación solo lee su tramo |

`listSnapshots()` sigue en el puente por compatibilidad; el cliente ya no lo usa al arrancar.

---

## El problema, medido

`SnapshotRepository.list()` reconstruye **todas** las capturas con **todas** sus
aplicaciones. Con 90 días a cuatro capturas diarias y 255 aplicaciones son 91.800 objetos
vivos a la vez. Medido en un Galaxy A14:

- **7.499 ms** en devolver.
- Y, al repetirlo en la suite instrumentada, el sistema **mató el proceso**:
  `lowmemorykiller` → `Instrumentation run failed due to Process crashed`.

La aplicación llama a `list()` **al abrir**, a través de `listSnapshots()` en el puente.
Con un año de historial, el usuario no tendría una app lenta: tendría una app que se
cierra al arrancar.

## Lo que ya está hecho (no requiere coordinación)

Tres métodos nuevos en `SnapshotRepository`. **Ninguno cambia el comportamiento de los
que ya existían**, así que el código actual —incluido el de Codex— sigue igual:

| Método | Para qué | Coste |
|---|---|---|
| `listSummaries()` | cabeceras de todas las capturas, **sin aplicaciones** | una consulta agregada |
| `appsOf(snapshotId)` | las aplicaciones de **una** captura, bajo demanda | una consulta por índice |
| `listPage(offset, limit)` | recorrer el historial por tramos | acota por `captured_at_millis` antes de reconstruir |
| `listRecent(limit)` | las N capturas más recientes | ídem |

`SnapshotSummary` lleva lo que las pantallas necesitan de una captura antigua: instante,
estado, espacio total y libre, batería, y **`appCount`** —para poder enseñar «255
aplicaciones» sin cargar 255 objetos—.

## Lo que falta conectar

### 1. Puente nativo (`PhoneLogCollectorModule.kt`)

Añadir dos métodos. **Sin tocar `listSnapshots()`**, que debe seguir existiendo con el
mismo comportamiento mientras haya algo que lo use:

```kotlin
@ReactMethod
fun listSnapshotSummaries(promise: Promise) = runAsync(promise) {
    val array = Arguments.createArray()
    capture.repository().listSummaries().forEach { array.pushMap(CoreWire.summary(it)) }
    array
}

@ReactMethod
fun getSnapshotApps(snapshotId: String?, promise: Promise) = runAsync(promise) {
    val id = snapshotId?.takeIf { it.isNotBlank() }
        ?: throw IllegalArgumentException("snapshotId es obligatorio y llegó vacío")
    val array = Arguments.createArray()
    capture.repository().appsOf(id).forEach { array.pushMap(CoreWire.app(it)) }
    array
}
```

Hace falta un `CoreWire.summary(SnapshotSummary)` nuevo; `CoreWire.app(AppEntry)` ya
existe y se reutiliza tal cual.

### 2. Contrato del cliente (`src/platform/types.ts` y `source.ts`)

```ts
/** Cabecera de una captura, sin sus aplicaciones. */
export interface SnapshotSummary {
  id: string;
  capturedAt: string;
  status: CaptureStatus;
  storageTotalBytes: number | null;
  storageFreeBytes: number | null;
  batteryLevel: number | null;
  batteryCharging: boolean | null;
  /** Cuántas aplicaciones tenía, para enseñarlo sin cargarlas. */
  appCount: number;
}
```

Y en `SnapshotSource`:

```ts
listSnapshotSummaries(): Promise<SnapshotSummary[]>;
getSnapshotApps(snapshotId: string): Promise<AppEntry[]>;
```

`demoSource` las implementa derivándolas de sus fixtures; no necesita datos nuevos.

### 3. Estado del cliente (`AppStateProvider.tsx`)

Aquí está el cambio de verdad. Hoy:

```ts
const [capabilities, snapshots, changes, prefs] = await Promise.all([
  resolved.getCapabilities(),
  resolved.listSnapshots(),   // <- reconstruye TODO el historial
  resolved.listChanges(),
  resolved.getPreferences(),
]);
```

Debería cargar las cabeceras y **solo** las aplicaciones de la captura más reciente, que
es la única que se enseña al abrir:

```ts
const [capabilities, summaries, changes, prefs] = await Promise.all([
  resolved.getCapabilities(),
  resolved.listSnapshotSummaries(),
  resolved.listChanges(),
  resolved.getPreferences(),
]);
const latest = summaries[summaries.length - 1];
const latestApps = latest ? await resolved.getSnapshotApps(latest.id) : [];
```

### 4. Consumidores que sí necesitan aplicaciones

Hay que revisarlos uno a uno, porque cada uno necesita algo distinto:

| Quién | Qué necesita | Cómo se resuelve |
|---|---|---|
| `useOverview` | la captura actual y la del día anterior | dos `getSnapshotApps`, no el historial |
| `useSpaceModel` | la última captura + serie de espacio libre | la serie sale de las **cabeceras** |
| `useBatteryModel` | nivel por captura | sale entero de las **cabeceras** |
| `AppDetailScreen` | la serie de **una** aplicación | conviene un `appHistory(packageName)` en el almacén |
| `InsightsEngine` / `ComparisonEngine` | historial amplio | corren en el dispositivo; ahí se puede usar `listPage` |

`useBatteryModel` y la serie de `useSpaceModel` salen **gratis** de las cabeceras: ya no
necesitan las aplicaciones en absoluto.

## Orden sugerido

1. `CoreWire.summary` + los dos `@ReactMethod` (no rompe nada; solo añade).
2. Tipos y puerto en TypeScript, con `demoSource` al día.
3. `AppStateProvider` a cabeceras + aplicaciones de la última captura.
4. Consumidor a consumidor, empezando por batería y espacio, que son los más fáciles.
5. Cuando nadie use `listSnapshots()`, decidir si se retira o se deja acotado.

## Lo que no hay que hacer

- **No cambiar `list()`.** Sigue siendo correcto para quien de verdad quiera el historial
  entero, y hay código del dispositivo que lo usa legítimamente.
- **No retirar `listSnapshots()` del puente** hasta que no quede ningún consumidor: una
  pantalla que se quede sin su fuente es peor que una pantalla lenta.
