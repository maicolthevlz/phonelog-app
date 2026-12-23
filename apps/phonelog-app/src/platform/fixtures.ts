import {
  daysBetween,
  formatBytes,
  formatBytesDelta,
  formatDuration,
  formatObservedAt,
  formatPercentDelta,
  formatShortDate,
} from '../domain/format';
import type { ChangeEvent, Snapshot, TimeBucket } from './types';

/**
 * Datos de demostración.
 *
 * Reproducen el escenario del prototipo visual de forma **coherente entre sí**: las
 * cifras que muestra la app no están escritas a mano en las pantallas, se derivan de
 * estos snapshots. Cualquier número visible tiene su origen aquí.
 *
 * Son datos sintéticos y la UI lo declara (`modo demostración`). No son estadísticas
 * reales de ningún dispositivo.
 *
 * Semántica temporal: el último snapshot es *ahora* y los 13 anteriores son los días
 * previos a la misma hora local.
 */

const DAYS = 14;

/**
 * El escenario es **relativo al momento de ejecución**: el último snapshot es "ahora",
 * y los 13 anteriores, el mismo día del mes hacia atrás a la misma hora local.
 * Así la demostración siempre es coherente (el historial termina hoy) sin fechas fijas.
 */
const NOW = new Date();

/** Hora local de captura del escenario (la hora actual, sin segundos). */
const CAPTURE_CLOCK = { hour: NOW.getHours(), minute: NOW.getMinutes() };

function isoForDaysAgo(daysAgo: number): string {
  return new Date(
    NOW.getFullYear(),
    NOW.getMonth(),
    NOW.getDate() - daysAgo,
    CAPTURE_CLOCK.hour,
    CAPTURE_CLOCK.minute,
  ).toISOString();
}

/** Serie (de más antigua a más reciente) normalizada a `DAYS` puntos. */
function series(values: number[]): number[] {
  if (values.length !== DAYS) {
    throw new Error(`la serie de demostración debe tener ${DAYS} puntos, tiene ${values.length}`);
  }
  return values;
}

/** Recorrido de una serie en MB, al estilo del prototipo: `480–718 MB`. */
function rangeMB(values: number[]): string {
  return `${Math.min(...values)}–${Math.max(...values)} MB`;
}

/** Recorrido de una serie en minutos: `36–58 min`. */
function rangeMinutes(values: number[]): string {
  return `${Math.min(...values)}–${Math.max(...values)} min`;
}

/** Mediana entera de una serie (línea base del escenario). */
function median(values: number[]): number {
  const sorted = [...values].sort((a, b) => a - b);
  const mid = Math.floor(sorted.length / 2);
  return sorted.length % 2 === 0
    ? Math.round((sorted[mid - 1]! + sorted[mid]!) / 2)
    : sorted[mid]!;
}

const GB = 1024 ** 3;
const MB = 1024 ** 2;

/** Espacio libre del dispositivo (GB). El desplome final es el evento del día: −4,6 GB. */
const FREE_GB = series([
  46.2, 46.0, 45.6, 45.2, 44.9, 44.5, 43.8, 43.8, 43.8, 43.8, 43.8, 43.8, 43.8, 39.2,
]);

/**
 * Almacenamiento de Spotify (MB). El anómalo es hoy: ayer ya había subido a 1.006 MB
 * (por eso el delta observado es +428 MB) y el histórico "habitual" termina antes de
 * esa subida (480–718 MB).
 */
const SPOTIFY_MB = series([
  480, 512, 495, 540, 568, 552, 610, 596, 640, 672, 700, 718, 1006, 1434,
]);

/** Almacenamiento de TikTok (MB): +760 MB repartido en tres días (índices 8 → 10). */
const TIKTOK_MB = series([
  2380, 2396, 2410, 2430, 2450, 2480, 2510, 2540, 2568, 2900, 3328, 3328, 3328, 3328,
]);

/** Uso diario total del dispositivo (minutos). Ayer 3 h 42 · hoy 5 h 03. */
const USAGE_MIN = series([
  140, 150, 170, 160, 190, 180, 210, 150, 220, 190, 260, 200, 222, 303,
]);

/** Uso diario de YouTube (minutos): habitual 36–58 · hoy 1 h 43. */
const YOUTUBE_MIN = series([36, 44, 41, 52, 47, 58, 50, 49, 55, 52, 48, 51, 47, 103]);

interface FixtureApp {
  packageName: string;
  label: string;
  /** Tamaño en MB, constante salvo que haya serie. */
  sizeMB: number;
  seriesMB?: number[];
  usageSeriesMin?: number[];
  /** Versión por tramo: `[desdeIndice, versionName, versionCode]` de más antiguo a más nuevo. */
  versions: Array<[number, string, number]>;
  /** Índice del snapshot en el que aparece por primera vez (alta). */
  presentFrom: number;
  /** Último snapshot en el que se observa (baja por pérdida de visibilidad). */
  presentUntil?: number;
  /** Peso en el reparto del uso diario restante. 0 = sin uso declarado. */
  usageWeight?: number;
  /** Instante real de instalación/actualización declarado por el sistema. */
  firstInstallTime?: string;
  lastUpdateTime?: string;
}

const NAMED_APPS: FixtureApp[] = [
  {
    packageName: 'com.spotify.music',
    label: 'Spotify',
    sizeMB: SPOTIFY_MB[DAYS - 1]!,
    seriesMB: SPOTIFY_MB,
    versions: [
      [0, '8.9.40', 8940],
      // Actualización observada el 9 AGO (índice 8 ⇒ 5 días antes del último).
      [8, '8.9.62', 8962],
    ],
    presentFrom: 0,
    firstInstallTime: '2024-02-01T10:00:00.000Z',
    lastUpdateTime: isoForDaysAgo(4),
  },
  {
    packageName: 'com.tiktok.app',
    label: 'TikTok',
    sizeMB: TIKTOK_MB[DAYS - 1]!,
    seriesMB: TIKTOK_MB,
    versions: [[0, '41.2.5', 4125]],
    presentFrom: 0,
    firstInstallTime: '2023-11-14T18:20:00.000Z',
    lastUpdateTime: isoForDaysAgo(11),
  },
  {
    packageName: 'com.google.youtube',
    label: 'YouTube',
    sizeMB: 842,
    usageSeriesMin: YOUTUBE_MIN,
    versions: [[0, '19.32.36', 1932]],
    presentFrom: 0,
    firstInstallTime: '2022-06-03T09:10:00.000Z',
    lastUpdateTime: isoForDaysAgo(9),
  },
  {
    packageName: 'com.notion.app',
    label: 'Notion',
    sizeMB: 96,
    // Se instala hoy: no existe en días anteriores.
    versions: [[DAYS - 1, '0.9.14', 914]],
    presentFrom: DAYS - 1,
    firstInstallTime: isoForDaysAgo(0),
    lastUpdateTime: isoForDaysAgo(0),
  },
  {
    packageName: 'com.instagram.android',
    label: 'Instagram',
    sizeMB: 1126,
    versions: [
      [0, '371.2', 3712],
      // Actualización observada ayer a las 22:31, después del snapshot de ayer.
      [DAYS - 1, '374.0', 3740],
    ],
    presentFrom: 0,
    firstInstallTime: '2021-09-21T12:00:00.000Z',
    lastUpdateTime: isoForDaysAgo(1),
  },
  {
    packageName: 'com.whatsapp',
    label: 'WhatsApp',
    sizeMB: 2355,
    versions: [[0, '2.26.14', 22614]],
    presentFrom: 0,
    firstInstallTime: '2020-04-02T08:30:00.000Z',
    lastUpdateTime: isoForDaysAgo(13),
  },
  {
    packageName: 'com.google.maps',
    label: 'Maps',
    sizeMB: 318,
    versions: [
      [0, '11.140', 11140],
      [11, '11.148', 11148],
    ],
    presentFrom: 0,
    firstInstallTime: '2022-01-19T07:45:00.000Z',
    lastUpdateTime: isoForDaysAgo(2),
  },
];

/** Generador determinista (LCG) para el relleno: mismas cifras en cada ejecución. */
function lcg(seed: number): () => number {
  let state = seed >>> 0;
  return () => {
    state = (state * 1664525 + 1013904223) >>> 0;
    return state / 0xffffffff;
  };
}

/**
 * Apps observadas de relleno: completan las 88 que muestra el prototipo.
 * Doce de ellas concentran el uso diario restante (las que Android reporta como usadas),
 * con pesos fijos para que el reparto sea reproducible.
 */
function fillerApps(count: number): FixtureApp[] {
  const random = lcg(20260813);
  const apps: FixtureApp[] = [];
  for (let i = 0; i < count; i += 1) {
    const n = String(i + 1).padStart(2, '0');
    const isUsed = i < 12;
    apps.push({
      packageName: `com.demo.observada.${n}`,
      label: `App observada ${n}`,
      sizeMB: Math.round(8 + random() * 880),
      versions: [[0, `1.${Math.round(random() * 40)}.0`, 100 + i]],
      presentFrom: 0,
      usageWeight: isUsed ? 1 + (i % 5) : 0,
    });
  }
  return apps;
}

const ALL_APPS: FixtureApp[] = [
  ...NAMED_APPS,
  // 81 apps de relleno + 7 nombradas + 1 retirada = 89 definidas; 88 observadas hoy.
  ...fillerApps(81),
  {
    packageName: 'com.demo.retirada.01',
    label: 'App observada retirada',
    sizeMB: 240,
    versions: [[0, '3.2.1', 321]],
    presentFrom: 0,
    // Deja de observarse hace 5 días (entre los snapshots 8 y 9): el evento APP_REMOVED.
    presentUntil: DAYS - 6,
    firstInstallTime: '2023-05-30T15:40:00.000Z',
    lastUpdateTime: isoForDaysAgo(12),
  },
];

/** Apps con uso declarado (pesos), en orden estable. */
const USAGE_APPS = ALL_APPS.filter(app => (app.usageWeight ?? 0) > 0);

/** Suma de pesos de uso, para repartir el uso diario que no es de YouTube. */
const USAGE_WEIGHT_TOTAL = USAGE_APPS.reduce((sum, app) => sum + (app.usageWeight ?? 0), 0);

/** Minutos de uso diario que no corresponden a YouTube. */
function remainingUsageMinutes(dayIndex: number): number {
  return Math.max(0, USAGE_MIN[dayIndex]! - YOUTUBE_MIN[dayIndex]!);
}

/**
 * Reparto **exacto** del uso restante del día: la suma de las partes coincide con el
 * total del día (los milisegundos sobrantes van a las fracciones mayores). Así el total
 * que ve el usuario es el del snapshot y no arrastra deriva de redondeo.
 */
function distributeUsage(dayIndex: number): Map<string, number> {
  const total = remainingUsageMinutes(dayIndex) * 60000;
  const parts = USAGE_APPS.map(app => {
    const exact =
      USAGE_WEIGHT_TOTAL > 0 ? (total * (app.usageWeight ?? 0)) / USAGE_WEIGHT_TOTAL : 0;
    const base = Math.floor(exact);
    return { packageName: app.packageName, millis: base, fraction: exact - base };
  });
  let leftover = total - parts.reduce((sum, part) => sum + part.millis, 0);
  for (const part of [...parts].sort((a, b) => b.fraction - a.fraction)) {
    if (leftover <= 0) {
      break;
    }
    part.millis += 1;
    leftover -= 1;
  }
  return new Map(parts.map(part => [part.packageName, part.millis]));
}

const USAGE_BY_DAY: Array<Map<string, number>> = Array.from({ length: DAYS }, (_unused, dayIndex) =>
  distributeUsage(dayIndex),
);

function usageForDay(app: FixtureApp, dayIndex: number): number | null {
  if (app.usageSeriesMin) {
    return app.usageSeriesMin[dayIndex]! * 60000;
  }
  return USAGE_BY_DAY[dayIndex]!.get(app.packageName) ?? null;
}

function versionForDay(app: FixtureApp, dayIndex: number): { versionName: string; versionCode: number } {
  let chosen = app.versions[0]!;
  for (const candidate of app.versions) {
    if (candidate[0] <= dayIndex) {
      chosen = candidate;
    }
  }
  return { versionName: chosen[1], versionCode: chosen[2] };
}

function buildSnapshots(): Snapshot[] {
  const snapshots: Snapshot[] = [];
  for (let dayIndex = 0; dayIndex < DAYS; dayIndex += 1) {
    const daysAgo = DAYS - 1 - dayIndex;
    const capturedAt = isoForDaysAgo(daysAgo);

    const apps = ALL_APPS.filter(
      app =>
        app.presentFrom <= dayIndex &&
        (app.presentUntil === undefined || dayIndex <= app.presentUntil),
    ).map(app => {
      const { versionName, versionCode } = versionForDay(app, dayIndex);
      const storageMB = app.seriesMB ? app.seriesMB[dayIndex]! : app.sizeMB;
      const storageBytes = Math.round(storageMB * MB);
      const usage = usageForDay(app, dayIndex);
      return {
        packageName: app.packageName,
        label: app.label,
        versionName,
        versionCode,
        firstInstallTime: app.firstInstallTime ?? null,
        lastUpdateTime: app.lastUpdateTime ?? null,
        storageBytes,
        dataBytes: Math.round(storageBytes * 0.62),
        cacheBytes: Math.round(storageBytes * 0.14),
        foregroundMillis: usage,
        lastTimeUsed: usage !== null ? capturedAt : null,
      };
    });

    snapshots.push({
      schemaVersion: '1.0',
      id: `snp_demo_${capturedAt.slice(0, 10)}`,
      capturedAt,
      device: {
        manufacturer: 'Google',
        model: 'Pixel 8',
        androidRelease: '15',
        sdkInt: 35,
        securityPatch: '2026-08-05',
        storage: {
          totalBytes: Math.round(128 * GB),
          freeBytes: Math.round(FREE_GB[dayIndex]! * GB),
        },
        memory: {
          totalBytes: Math.round(7.6 * GB),
          availBytes: Math.round((2.9 + (dayIndex % 5) * 0.1) * GB),
          lowMemory: false,
        },
        battery: { levelPercent: 62, charging: false, cycleCount: null },
      },
      capabilities: {
        usageAccess: true,
        appStorageStats: true,
        packageVisibility: 'filtered',
      },
      apps,
      observations: [
        {
          field: 'device.storage.freeBytes',
          source: 'StatFs',
          confidence: 'alta',
          note: 'Medición directa en el instante de la captura.',
        },
        {
          field: 'apps[].storageBytes',
          source: 'StorageStatsManager',
          confidence: 'media',
          note: 'Agregado por intervalos; no hay instante exacto por sesión.',
        },
        {
          field: 'apps[].foregroundMillis',
          source: 'UsageStatsManager',
          confidence: 'media',
          note: 'Datos agregados por intervalo; Android puede descartar eventos.',
        },
        {
          field: 'apps[].versionName',
          source: 'PackageManager',
          confidence: 'alta',
          note: 'lastUpdateTime lo proporciona el sistema.',
        },
        {
          field: 'capabilities.usageAccess',
          source: 'AppOpsManager',
          confidence: 'alta',
          note: 'Estado declarado por el sistema.',
        },
      ],
    });
  }
  return snapshots;
}

export const DEMO_SNAPSHOTS: Snapshot[] = buildSnapshots();

export const DEMO_TODAY_ISO = isoForDaysAgo(0);
export const DEMO_YESTERDAY_ISO = isoForDaysAgo(1);

/**
 * Instante relativo a ahora: `hoursAgo(7, 45)` = hace 7 h y 45 min.
 *
 * Anclar los eventos al momento de ejecución (y no a horas fijas del reloj) evita que
 * la demostración muestre un evento "del futuro" si se abre por la mañana.
 */
function hoursAgo(hours: number, minutes = 0): string {
  return new Date(NOW.getTime() - (hours * 60 + minutes) * 60000).toISOString();
}

/**
 * Bandeja de presentación de un cambio, con la misma regla que `Buckets.of` de
 * `phonelog-core`: 0 días → HOY · 1 día → AYER · 2–7 días → ESTA SEMANA ·
 * más de 7 días → ANTES, contando días de calendario.
 */
function bucketFor(at: string): TimeBucket {
  const days = daysBetween(at, DEMO_TODAY_ISO);
  if (days <= 0) {
    return 'HOY';
  }
  if (days === 1) {
    return 'AYER';
  }
  if (days <= 7) {
    return 'ESTA SEMANA';
  }
  return 'ANTES';
}

// Instantes de los eventos del escenario (relativos a ahora).
const AT_USAGE = hoursAgo(2, 15);
const AT_DEVICE_STORAGE = hoursAgo(5, 30);
const AT_SPOTIFY_STORAGE = hoursAgo(7, 45);
const AT_NOTION_INSTALL = hoursAgo(13, 10);
const AT_INSTAGRAM_UPDATE = hoursAgo(26, 5);
const AT_MAPS_UPDATE = hoursAgo(50, 20);
const AT_TIKTOK_STORAGE = hoursAgo(72, 40);
const AT_SPOTIFY_UPDATE = hoursAgo(98, 15);
const AT_APP_REMOVED = hoursAgo(122, 25);
const AT_USAGE_PERMISSION = hoursAgo(146, 35);

/**
 * Instante de un snapshot del escenario, para declarar ventanas de observación que
 * coincidan **exactamente** con dos estados guardados (y no con horas sueltas).
 */
function snapshotIsoForDaysAgo(daysAgo: number): string {
  return DEMO_SNAPSHOTS[DAYS - 1 - daysAgo]!.capturedAt;
}

/** Estado "antes" de un cambio observado hoy: el snapshot de ayer. */
const PREVIOUS_SNAPSHOT_ISO = snapshotIsoForDaysAgo(1);

/**
 * Cambios ya detectados (por el motor canónico, `phonelog-core`).
 * En modo demostración vienen precalculados: el cliente no implementa reglas de diff.
 */
export const DEMO_EVENTS: ChangeEvent[] = [
  {
    id: 'ev_youtube_usage',
    kind: 'APP_USAGE_CHANGED',
    tag: 'APP_USAGE_CHANGED',
    glyph: '◔',
    at: AT_USAGE,
    bucket: bucketFor(AT_USAGE),
    title: 'YouTube se usó bastante más de lo habitual',
    delta: formatPercentDelta(
      YOUTUBE_MIN[DAYS - 1]! / Math.max(...YOUTUBE_MIN.slice(0, -1)) - 1,
    ),
    magnitude: 3,
    sub: `Uso diario habitual ${rangeMinutes(
      YOUTUBE_MIN.slice(0, -1),
    )} · hoy ${formatDuration(YOUTUBE_MIN[DAYS - 1]! * 60000)}`,
    note: 'El uso se agrega por intervalos; Android no expone el minuto exacto de cada sesión.',
    confidence: 'media',
    source: 'UsageStatsManager',
    packageName: 'com.google.youtube',
    window: null,
    meta: [
      { k: 'ORIGEN', v: 'UsageStatsManager' },
      { k: 'OBSERVADO', v: formatObservedAt(AT_USAGE) },
      { k: 'BASELINE', v: `${DAYS} días · mediana ${median(YOUTUBE_MIN.slice(0, -1))} min` },
      { k: 'CONFIANZA', v: 'Media' },
    ],
  },
  {
    id: 'ev_spotify_storage',
    kind: 'APP_STORAGE_CHANGED',
    tag: 'APP_STORAGE_CHANGED',
    glyph: '▤',
    at: AT_SPOTIFY_STORAGE,
    bucket: bucketFor(AT_SPOTIFY_STORAGE),
    title: 'Spotify ocupa más espacio',
    delta: formatBytesDelta((SPOTIFY_MB[DAYS - 1]! - SPOTIFY_MB[DAYS - 2]!) * MB),
    magnitude: 3,
    sub: `Habitual ${rangeMB(SPOTIFY_MB.slice(0, DAYS - 2))} · actual ${formatBytes(
      SPOTIFY_MB[DAYS - 1]! * MB,
    )}`,
    note: `Entre dos observaciones su almacenamiento aumentó aproximadamente ${formatBytes(
      (SPOTIFY_MB[DAYS - 1]! - SPOTIFY_MB[DAYS - 2]!) * MB,
    )}. No significa que descargara esa cantidad en un instante concreto.`,
    confidence: 'media',
    source: 'StorageStatsManager',
    packageName: 'com.spotify.music',
    window: { from: PREVIOUS_SNAPSHOT_ISO, to: AT_SPOTIFY_STORAGE },
    meta: [
      { k: 'ORIGEN', v: 'StorageStatsManager' },
      {
        k: 'ENTRE',
        v: `${formatObservedAt(PREVIOUS_SNAPSHOT_ISO)} → ${formatObservedAt(AT_SPOTIFY_STORAGE)}`,
      },
      { k: 'CONFIANZA', v: 'Media' },
    ],
  },
  {
    id: 'ev_notion_installed',
    kind: 'APP_INSTALLED',
    tag: 'APP_INSTALLED',
    glyph: '＋',
    at: AT_NOTION_INSTALL,
    bucket: bucketFor(AT_NOTION_INSTALL),
    title: 'Se instaló Notion',
    delta: 'nueva',
    magnitude: 2,
    sub: 'Detectada como nueva respecto al snapshot anterior',
    note: 'firstInstallTime lo proporciona Android directamente.',
    confidence: 'alta',
    source: 'PackageManager',
    packageName: 'com.notion.app',
    window: null,
    meta: [
      { k: 'ORIGEN', v: 'Package metadata' },
      { k: 'FECHA CONOCIDA', v: formatObservedAt(AT_NOTION_INSTALL) },
      { k: 'CONFIANZA', v: 'Alta' },
    ],
  },
  {
    id: 'ev_instagram_updated',
    kind: 'APP_UPDATED',
    tag: 'APP_UPDATED',
    glyph: '↻',
    at: AT_INSTAGRAM_UPDATE,
    bucket: bucketFor(AT_INSTAGRAM_UPDATE),
    title: 'Instagram se actualizó',
    delta: '374.0',
    magnitude: 1,
    sub: 'Versión 371.2 → 374.0',
    note: 'lastUpdateTime es un dato del sistema, no una estimación.',
    confidence: 'alta',
    source: 'PackageManager',
    packageName: 'com.instagram.android',
    window: null,
    meta: [
      { k: 'ORIGEN', v: 'Package metadata' },
      { k: 'FECHA CONOCIDA', v: formatObservedAt(AT_INSTAGRAM_UPDATE) },
      { k: 'CONFIANZA', v: 'Alta' },
    ],
  },
  {
    id: 'ev_device_storage',
    kind: 'DEVICE_STORAGE_CHANGED',
    tag: 'DEVICE_STORAGE_CHANGED',
    glyph: '▽',
    at: AT_DEVICE_STORAGE,
    bucket: bucketFor(AT_DEVICE_STORAGE),
    title: 'El almacenamiento libre bajó',
    delta: formatBytesDelta((FREE_GB[DAYS - 1]! - FREE_GB[DAYS - 2]!) * GB),
    magnitude: 3,
    sub: `${formatBytes(FREE_GB[DAYS - 2]! * GB)} → ${formatBytes(FREE_GB[DAYS - 1]! * GB)} libres`,
    note: 'El total libre del dispositivo es directamente observable en cualquier versión de Android.',
    confidence: 'alta',
    source: 'StatFs',
    packageName: null,
    window: { from: PREVIOUS_SNAPSHOT_ISO, to: AT_DEVICE_STORAGE },
    meta: [
      { k: 'ORIGEN', v: 'StatFs' },
      { k: 'OBSERVADO', v: formatObservedAt(AT_DEVICE_STORAGE) },
      { k: 'CONFIANZA', v: 'Alta' },
    ],
  },
  {
    id: 'ev_tiktok_storage',
    kind: 'APP_STORAGE_CHANGED',
    tag: 'APP_STORAGE_CHANGED',
    glyph: '▤',
    at: AT_TIKTOK_STORAGE,
    bucket: bucketFor(AT_TIKTOK_STORAGE),
    title: 'TikTok creció durante tres días',
    delta: formatBytesDelta((TIKTOK_MB[10]! - TIKTOK_MB[8]!) * MB),
    magnitude: 3,
    sub: 'Crecimiento sostenido en tres snapshots consecutivos',
    note: 'Agregado de varios intervalos de observación.',
    confidence: 'media',
    source: 'StorageStatsManager',
    packageName: 'com.tiktok.app',
    window: { from: snapshotIsoForDaysAgo(5), to: AT_TIKTOK_STORAGE },
    meta: [
      { k: 'ORIGEN', v: 'StorageStatsManager' },
      {
        k: 'ENTRE',
        v: `${formatShortDate(snapshotIsoForDaysAgo(5))} → ${formatShortDate(AT_TIKTOK_STORAGE)}`,
      },
      { k: 'CONFIANZA', v: 'Media' },
    ],
  },
  {
    id: 'ev_app_removed',
    kind: 'APP_REMOVED',
    tag: 'APP_REMOVED',
    glyph: '\u2212',
    at: AT_APP_REMOVED,
    bucket: bucketFor(AT_APP_REMOVED),
    title: 'Una app observada ya no aparece',
    delta: `${DEMO_SNAPSHOTS[DAYS - 5]!.apps.length} apps`,
    magnitude: 1,
    sub: 'Puede tratarse de una pérdida temporal de visibilidad',
    note: 'Package Visibility puede ocultar una app sin que haya sido desinstalada. PHONELOG lo registra como observación, no como certeza.',
    confidence: 'baja',
    source: 'Package diff',
    packageName: null,
    window: null,
    meta: [
      { k: 'ORIGEN', v: 'Package diff' },
      { k: 'OBSERVADO', v: formatObservedAt(AT_APP_REMOVED) },
      { k: 'CONFIANZA', v: 'Baja' },
    ],
  },
  {
    id: 'ev_usage_permission',
    kind: 'USAGE_PERMISSION_CHANGED',
    tag: 'USAGE_PERMISSION_CHANGED',
    glyph: '◇',
    at: AT_USAGE_PERMISSION,
    bucket: bucketFor(AT_USAGE_PERMISSION),
    title: 'Concediste Acceso de uso',
    delta: '',
    magnitude: 1,
    sub: 'Desde este momento el historial incluye uso por aplicación',
    note: 'Antes de esta fecha no existe historial de uso.',
    confidence: 'alta',
    source: 'AppOpsManager',
    packageName: null,
    window: null,
    meta: [
      { k: 'ORIGEN', v: 'AppOpsManager' },
      { k: 'OBSERVADO', v: formatObservedAt(AT_USAGE_PERMISSION) },
      { k: 'CONFIANZA', v: 'Alta' },
    ],
  },
  {
    id: 'ev_spotify_updated',
    kind: 'APP_UPDATED',
    tag: 'APP_UPDATED',
    glyph: '↻',
    at: AT_SPOTIFY_UPDATE,
    bucket: bucketFor(AT_SPOTIFY_UPDATE),
    title: 'Spotify se actualizó',
    delta: '8.9.62',
    magnitude: 1,
    sub: 'Versión 8.9.40 → 8.9.62',
    note: 'lastUpdateTime es un dato del sistema, no una estimación.',
    confidence: 'alta',
    source: 'PackageManager',
    packageName: 'com.spotify.music',
    window: null,
    meta: [
      { k: 'ORIGEN', v: 'Package metadata' },
      { k: 'FECHA CONOCIDA', v: formatObservedAt(AT_SPOTIFY_UPDATE) },
      { k: 'CONFIANZA', v: 'Alta' },
    ],
  },
  {
    id: 'ev_maps_updated',
    kind: 'APP_UPDATED',
    tag: 'APP_UPDATED',
    glyph: '↻',
    at: AT_MAPS_UPDATE,
    bucket: bucketFor(AT_MAPS_UPDATE),
    title: 'Maps se actualizó',
    delta: '11.148',
    magnitude: 1,
    sub: 'Versión 11.140 → 11.148',
    note: 'lastUpdateTime es un dato del sistema, no una estimación.',
    confidence: 'alta',
    source: 'PackageManager',
    packageName: 'com.google.maps',
    window: null,
    meta: [
      { k: 'ORIGEN', v: 'Package metadata' },
      { k: 'FECHA CONOCIDA', v: formatObservedAt(AT_MAPS_UPDATE) },
      { k: 'CONFIANZA', v: 'Alta' },
    ],
  },
];
