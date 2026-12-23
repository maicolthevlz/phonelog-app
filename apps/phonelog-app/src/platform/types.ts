/**
 * Contrato de datos de PHONELOG (cliente).
 *
 * Espejo exacto de `packages/phonelog-core` (Java) y de
 * `docs/architecture/snapshot.schema.json`. Si algo cambia aquí, cambia allí.
 *
 * Regla: `null` significa **no observable**, no cero.
 */

export type Confidence = 'alta' | 'media' | 'baja';

export type PackageVisibility = 'filtered' | 'all';

export interface StorageInfo {
  totalBytes: number;
  freeBytes: number;
}

export interface MemoryInfo {
  totalBytes: number;
  availBytes: number;
  lowMemory: boolean;
}

export interface BatteryInfo {
  levelPercent: number;
  charging: boolean;
  /** API 34+; `null` si el dispositivo no lo expone. */
  cycleCount: number | null;
}

export interface DeviceState {
  manufacturer: string | null;
  model: string | null;
  androidRelease: string | null;
  sdkInt: number | null;
  securityPatch: string | null;
  storage: StorageInfo | null;
  memory: MemoryInfo | null;
  battery: BatteryInfo | null;
}

export interface AppEntry {
  packageName: string;
  label: string;
  versionName: string | null;
  versionCode: number | null;
  /** Instante ISO-8601 UTC, o `null` si no es observable. */
  firstInstallTime: string | null;
  lastUpdateTime: string | null;
  /** `null` sin permiso de uso. */
  storageBytes: number | null;
  dataBytes: number | null;
  cacheBytes: number | null;
  /** Tiempo en primer plano acumulado en la ventana de la captura. */
  foregroundMillis: number | null;
  lastTimeUsed: string | null;
}

export interface Capabilities {
  /** `AppOpsManager.OPSTR_GET_USAGE_STATS` concedido por el usuario en Ajustes. */
  usageAccess: boolean;
  /** `StorageStatsManager.queryStatsForPackage` disponible (mismo permiso). */
  appStorageStats: boolean;
  /** Visibilidad de paquetes: `filtered` desde Android 11 sin `QUERY_ALL_PACKAGES`. */
  packageVisibility: PackageVisibility;
}

/** Procedencia declarada de una familia de datos del snapshot. */
export interface Observation {
  field: string;
  source: string;
  confidence: Confidence;
  note?: string;
}

export interface Snapshot {
  schemaVersion: string;
  id: string;
  capturedAt: string;
  device: DeviceState;
  capabilities: Capabilities;
  apps: AppEntry[];
  observations: Observation[];
}

/**
 * Cabecera de una captura: todo lo que se puede decir de ella **sin cargar sus apps**.
 *
 * Es un tipo aparte, y no un `Snapshot` con `apps` vacío, para que el compilador impida
 * leer «no cargado» como «cero aplicaciones». Las apps de una captura concreta se piden
 * con `getSnapshot(id)`.
 */
export interface SnapshotHead {
  id: string;
  capturedAt: string;
  storage: StorageInfo | null;
  battery: BatteryInfo | null;
  appCount: number;
  /** Uso total de la ventana de la captura; `null` si no se pudo observar. */
  usageMillis: number | null;
  usageAccess: boolean;
}

/** Un punto en la evolución de una aplicación. */
export interface AppPoint {
  capturedAt: string;
  versionName: string | null;
  storageBytes: number | null;
  foregroundMillis: number | null;
}

export type ChangeKind =
  | 'DEVICE_STORAGE_CHANGED'
  | 'APP_INSTALLED'
  | 'APP_REMOVED'
  | 'APP_UPDATED'
  | 'APP_STORAGE_CHANGED'
  | 'APP_USAGE_CHANGED'
  | 'USAGE_PERMISSION_CHANGED';

/**
 * Grupo temporal de presentación. El prototipo dibuja tres bandejas; `ANTES`
 * extiende el contrato para que un cambio de hace más de una semana nunca se
 * etiquete como "ESTA SEMANA" (misma regla que `Buckets.of` en `phonelog-core`).
 */
export type TimeBucket = 'HOY' | 'AYER' | 'ESTA SEMANA' | 'ANTES';

/**
 * Cambio ya detectado por el motor canónico (Java, `phonelog-core`).
 * El cliente **no** detecta cambios: los presenta.
 */
export interface ChangeEvent {
  id: string;
  kind: ChangeKind;
  /** Etiqueta técnica visible (`APP_INSTALLED`), fiel al prototipo. */
  tag: string;
  glyph: string;
  /** Instante ISO-8601 UTC en el que se observó el cambio. */
  at: string;
  bucket: TimeBucket;
  title: string;
  /** Texto de variación ya formateado en es-ES (`+428 MB`, `nueva`, `374.0`). */
  delta: string;
  /** 1–3: decide el peso visual (3 = acento latón). */
  magnitude: 1 | 2 | 3;
  sub: string | null;
  note: string | null;
  confidence: Confidence;
  source: string;
  meta: Array<{ k: string; v: string }>;
  /** Paquete afectado, si el cambio es de una app. */
  packageName: string | null;
  /** Ventana de observación cuando el cambio es un agregado (`ENTRE a → b`). */
  window: { from: string; to: string } | null;
}

// ── Capacidades con estado real (bloque 3) ───────────────────────────────────

/**
 * Los seis estados que puede tener una capacidad.
 *
 * Espejo de `CapabilityState` en `phonelog-core`. Un booleano no bastaba: «todavía no»,
 * «el usuario dijo que no» y «Android no lo permite» llevan a interfaces distintas, y
 * la pantalla de permisos no debe inventar el motivo.
 */
export type CapabilityState =
  | 'available'
  | 'requires_authorization'
  | 'denied'
  | 'restricted_by_android'
  | 'unsupported'
  | 'temporarily_unavailable';

export type CapabilityId =
  | 'usageAccess'
  | 'appStorageStats'
  | 'packageInventory'
  | 'deviceStorage'
  | 'deviceState'
  | 'backgroundCapture';

export interface Capability {
  id: CapabilityId;
  /** Nombre humano, ya en español. */
  label: string;
  /** Qué se gana concediéndola. La pantalla explica el beneficio, no el permiso. */
  grants: string;
  state: CapabilityState;
  /** Razón del estado, tal y como la dio el sistema. */
  detail: string;
  available: boolean;
  /** Si llevar al usuario a Ajustes puede cambiar algo. Falso = no ofrecer botón. */
  actionable: boolean;
  checkedAtSdkInt: number;
}

/** El registro completo, más la proyección que ya consumen las pantallas existentes. */
export interface CapabilityRegistry extends Capabilities {
  capabilities: Capability[];
  /** Si falta alguna capacidad. La interfaz lo declara; no bloquea nada. */
  degraded: boolean;
}

// ── Línea temporal (bloque 6) ────────────────────────────────────────────────

export type ChangeCategory = 'Todo' | 'Apps' | 'Espacio' | 'Uso' | 'Observación';

export interface TimelineSection {
  bucket: TimeBucket;
  label: string;
  events: ChangeEvent[];
}

export interface TimelinePage {
  sections: TimelineSection[];
  /** Eventos que cumplen el filtro, no los de esta página. */
  total: number;
  offset: number;
  limit: number;
  returned: number;
  hasMore: boolean;
  /** Repetidos descartados: se informa en lugar de silenciarse. */
  deduplicated: number;
  counts: Record<ChangeCategory, number>;
}

export interface TimelineQuery {
  category?: ChangeCategory;
  search?: string;
  offset?: number;
  limit?: number;
}

// ── Observaciones estadísticas (bloque 7) ────────────────────────────────────

export type InsightKind =
  | 'app_storage_above_usual'
  | 'app_storage_below_usual'
  | 'app_usage_above_usual'
  | 'app_usage_below_usual'
  | 'device_free_space_below_usual'
  | 'observation_gap';

export interface Insight {
  id: string;
  kind: InsightKind;
  at: string;
  title: string;
  /** El soporte numérico de la frase («habitual 1,2–1,4 GB · ahora 1,9 GB»). */
  detail: string;
  packageName: string | null;
  deviationRatio: number;
  /** Capturas que formaron la línea base. Nunca por debajo del mínimo exigido. */
  sampleCount: number;
  confidence: Confidence;
  magnitude: 1 | 2 | 3;
}

// ── ¿Qué cambió desde…? (bloque 8) ───────────────────────────────────────────

/** Cuánto de lo preguntado se puede responder de verdad. */
export interface Coverage {
  requestedFrom: string;
  requestedTo: string;
  /** Captura realmente usada, que puede no coincidir con la fecha pedida. */
  resolvedFrom: string | null;
  resolvedTo: string | null;
  snapshotsInRange: number;
  usableSnapshots: number;
  exact: boolean;
  comparable: boolean;
  usageComplete: boolean;
  resolvedSpanMillis: number;
  requestedSpanMillis: number;
}

export interface StorageComparison {
  freeBefore: number | null;
  freeAfter: number | null;
  freeDelta: number | null;
  /** `null` si la capacidad total cambió: entonces el ocupado no se puede deducir. */
  usedDelta: number | null;
  freeDeltaLabel: string;
  observable: boolean;
  changed: boolean;
}

export interface AppUpdateComparison {
  packageName: string;
  label: string;
  versionTransition: string;
  before: AppEntry;
  after: AppEntry;
}

export interface AppSizeChange {
  packageName: string;
  label: string;
  deltaBytes: number;
  deltaLabel: string;
}

export interface AppComparison {
  installed: AppEntry[];
  /**
   * Apps que ya no figuran. **No** es «desinstaladas»: Android filtra la visibilidad de
   * paquetes y una app puede salir de la lista sin haberse desinstalado.
   */
  disappeared: AppEntry[];
  updated: AppUpdateComparison[];
  grew: AppSizeChange[];
  shrank: AppSizeChange[];
  hasChanges: boolean;
}

export interface AppUsageTotal {
  packageName: string;
  label: string;
  millis: number;
  millisLabel: string;
  /** Ventanas de captura que aportaron a la suma. */
  windows: number;
}

export interface UsageComparison {
  /** Suma de las ventanas del tramo, o `null` si no es observable. */
  totalMillis: number | null;
  totalLabel: string;
  observable: boolean;
  complete: boolean;
  snapshotsCounted: number;
  snapshotsInRange: number;
  unavailableReason: string | null;
  perApp: AppUsageTotal[];
}

export interface ComparisonResult {
  coverage: Coverage;
  comparable: boolean;
  hasChanges: boolean;
  from: Snapshot | null;
  to: Snapshot | null;
  storage: StorageComparison;
  apps: AppComparison;
  usage: UsageComparison;
  events: ChangeEvent[];
  /** Lo que esta comparación no puede afirmar, en español y listo para mostrar. */
  limitations: string[];
}

// ── Capturas e intentos (bloque 9) ───────────────────────────────────────────

export type CaptureTrigger = 'MANUAL' | 'APP_OPEN' | 'PERIODIC' | 'RECONCILE';
export type CaptureStatus = 'COMPLETE' | 'PARTIAL' | 'FAILED';

export interface CaptureResult {
  snapshot: Snapshot | null;
  status: CaptureStatus;
  capabilities: CapabilityRegistry;
  /** Lecturas que fallaron. Una captura incompleta se declara, no se disimula. */
  partialErrors: string[];
  changeCount: number;
  /**
   * `false` cuando la captura se omitió por ser demasiado reciente.
   *
   * Distingue «no cambió nada» de «ni siquiera se miró», que es la diferencia que
   * `captureIfStale` introduce al abrir la app.
   */
  captured: boolean;
}

/**
 * Preferencias de observación, guardadas en el dispositivo.
 *
 * Viven en `SharedPreferences` (nativo) y no en el estado de React porque el proceso
 * muere: lo que el usuario ajusta tiene que sobrevivir al cierre de la app.
 */
export interface CapturePreferences {
  /** Observación periódica en segundo plano mediante WorkManager. */
  backgroundEnabled: boolean;
  /** Intervalo mínimo entre capturas de fondo, de 1 a 24 h. */
  intervalHours: number;
  /** Días de historial conservados; `0` es «sin límite». */
  retentionDays: number;
  /** Capturar al abrir la app, si la última ya está vieja. */
  captureOnOpen: boolean;
  /** Si el usuario ya pasó por la presentación. */
  onboardingDone: boolean;
  themeMode: ThemePreference;
  /** Avisos opcionales: los tres nacen apagados. */
  alertSecurity: boolean;
  alertStorage: boolean;
  alertChanges: boolean;
  /** Horas mínimas entre dos avisos. */
  alertMinHours: number;
  /**
   * Avisar con una notificación cuando hay un bucle de distracción. Desactivado por defecto:
   * en Android 13+ pide el permiso de notificaciones al encenderlo.
   */
  loopAlerts: boolean;
}

/** `system` sigue al teléfono. */
export type ThemePreference = 'system' | 'light' | 'dark';

/**
 * Un intento de captura, con o sin resultado.
 *
 * Es lo que permite distinguir «no se observó porque Android lo impidió» de «no se
 * observó porque nadie abrió la app» al explicar un hueco del historial.
 */
export interface CaptureAttempt {
  startedAt: string;
  finishedAt: string | null;
  trigger: CaptureTrigger;
  status: CaptureStatus;
  snapshotId: string | null;
  error: string | null;
}

/** Filtros de la pantalla de cambios (fieles al prototipo). */
export type ChangeFilter = 'Todo' | 'Apps' | 'Espacio' | 'Uso';

/** Ordenaciones de la lista de apps (fieles al prototipo). */
export type AppSort = 'recientes' | 'almacenamiento' | 'crecimiento' | 'uso' | 'actualizadas';

/** Una app dentro de un bucle de distracción. */
export interface LoopApp {
  packageName: string;
  /** Visitas a la app dentro del bucle. */
  visits: number;
  /** Tiempo en primer plano dentro del bucle. */
  foregroundMillis: number;
}

/**
 * Bucle de distracción: una racha de saltos cortos entre apps que vuelve una y otra vez a
 * las mismas. Lo detecta el núcleo en el teléfono a partir de los eventos de uso de
 * Android; ni las visitas ni los bucles se guardan en el historial.
 */
export interface DistractionLoop {
  start: string;
  end: string;
  /** Visitas de la racha. */
  hops: number;
  /** Vueltas a una app ya visitada en la racha. */
  returns: number;
  durationMillis: number;
  /** Sigue pasando ahora mismo (terminó hace segundos). */
  ongoing: boolean;
  /** De más visitada a menos. */
  apps: LoopApp[];
}
