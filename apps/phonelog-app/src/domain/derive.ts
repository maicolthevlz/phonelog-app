import type {
  AppSort,
  Capabilities,
  ChangeEvent,
  ChangeFilter,
  ChangeKind,
  Snapshot,
} from '../platform/types';
import {
  daysBetween,
  describeAge,
  formatBytes,
  formatBytesDelta,
  formatClock,
  formatDayStamp,
  formatDuration,
  formatDurationShort,
  formatObservedAt,
  formatShortDate,
} from './format';

/**
 * Derivación de vistas a partir de datos.
 *
 * Aquí **no hay reglas de negocio**: los cambios ya vienen detectados por el motor
 * canónico (`phonelog-core`, Java). Este módulo solo agrupa, ordena, compara y formatea.
 * Es intencionadamente aritmética de presentación y se puede testear sin dispositivo
 * (ver `__tests__/derive.test.ts`).
 */

export type ChangeCategory = 'Apps' | 'Espacio' | 'Uso' | 'Observación';

export const KIND_CATEGORY: Record<ChangeKind, ChangeCategory> = {
  APP_INSTALLED: 'Apps',
  APP_REMOVED: 'Apps',
  APP_UPDATED: 'Apps',
  APP_STORAGE_CHANGED: 'Espacio',
  DEVICE_STORAGE_CHANGED: 'Espacio',
  APP_USAGE_CHANGED: 'Uso',
  USAGE_PERMISSION_CHANGED: 'Observación',
};

export function categoryOf(event: ChangeEvent): ChangeCategory {
  return KIND_CATEGORY[event.kind];
}

/** Orden de los bloques temporales en pantalla. */
const BUCKET_ORDER: ChangeEvent['bucket'][] = ['HOY', 'AYER', 'ESTA SEMANA', 'ANTES'];

const FILTERS: ChangeFilter[] = ['Todo', 'Apps', 'Espacio', 'Uso'];

function matchesFilter(event: ChangeEvent, filter: ChangeFilter): boolean {
  return filter === 'Todo' || categoryOf(event) === filter;
}

export function visibleChanges(changes: ChangeEvent[], filter: ChangeFilter): ChangeEvent[] {
  return changes.filter(change => matchesFilter(change, filter));
}

/** Cuántos cambios caen en cada filtro (para mostrar el peso real de cada uno). */
export function filterCounts(changes: ChangeEvent[]): Record<ChangeFilter, number> {
  const counts = {} as Record<ChangeFilter, number>;
  for (const filter of FILTERS) {
    counts[filter] = changes.filter(change => matchesFilter(change, filter)).length;
  }
  return counts;
}

export interface ChangeGroup {
  label: string;
  changes: ChangeEvent[];
}

export function groupChanges(changes: ChangeEvent[], filter: ChangeFilter): ChangeGroup[] {
  const filtered = visibleChanges(changes, filter);
  return BUCKET_ORDER.map(label => ({
    label,
    changes: filtered.filter(change => change.bucket === label),
  })).filter(group => group.changes.length > 0);
}

/** Etiqueta de la ventana observada de un cambio agregado. */
export function windowLabel(event: ChangeEvent): string | null {
  if (!event.window) {
    return null;
  }
  return `${formatObservedAt(event.window.from)} → ${formatObservedAt(event.window.to)}`;
}

/** Color del delta: acento solo para magnitud 3 (como el prototipo). */
export function deltaIsAccent(magnitude: 1 | 2 | 3): boolean {
  return magnitude >= 3;
}

export function confidenceLabel(event: ChangeEvent): string {
  return `${event.confidence.charAt(0).toUpperCase()}${event.confidence.slice(1)}`;
}

// ── Inicio ────────────────────────────────────────────────────────────────────

export interface UsagePoint {
  label: string;
  /** Porcentaje 0–100 respecto al máximo de la serie. */
  height: number;
  accent: boolean;
}

export interface HomeModel {
  dayStamp: string;
  title: string;
  subtitle: string;
  freeBytes: number | null;
  freeDelta: number | null;
  freeDeltaDays: number;
  appsObserved: number;
  appsDelta: number;
  updatedRecently: number;
  usageMillis: number | null;
  usageBars: UsagePoint[];
  lastObservedClock: string;
  hasUsageAccess: boolean;
  /** Cambios desde el snapshot anterior (no un número escrito a mano). */
  changesSincePrevious: number;
}

export function sumUsage(snapshot: Snapshot): number | null {
  const observed = snapshot.apps
    .map(app => app.foregroundMillis)
    .filter((value): value is number => value !== null);
  if (observed.length === 0) {
    return null;
  }
  return observed.reduce((total, value) => total + value, 0);
}

/** Barras normalizadas al máximo de la serie; la última siempre es la actual. */
export function usageBars(snapshots: Snapshot[], window = 7): UsagePoint[] {
  const slice = snapshots.slice(Math.max(0, snapshots.length - window));
  const totals = slice.map(snapshot => ({ snapshot, total: sumUsage(snapshot) ?? 0 }));
  const max = totals.reduce((peak, item) => Math.max(peak, item.total), 0);
  return totals.map((item, index) => ({
    label: formatShortDate(item.snapshot.capturedAt),
    height: max === 0 ? 0 : Math.round((item.total / max) * 100),
    accent: index === totals.length - 1,
  }));
}

export function buildHomeModel(
  snapshots: Snapshot[],
  changes: ChangeEvent[],
  capabilities: Capabilities,
  now: Date = new Date(),
): HomeModel | null {
  const latest = snapshots[snapshots.length - 1];
  if (!latest) {
    return null;
  }
  const previous = snapshots[snapshots.length - 2] ?? null;
  const sevenDaysAgo =
    snapshots.slice().reverse().find(candidate => {
      return daysBetween(candidate.capturedAt, latest.capturedAt) >= 7;
    }) ?? previous;

  const freeBytes = latest.device.storage?.freeBytes ?? null;
  const freeDelta =
    freeBytes !== null && sevenDaysAgo?.device.storage
      ? freeBytes - sevenDaysAgo.device.storage.freeBytes
      : null;

  const appsObserved = latest.apps.length;
  const appsDelta = previous ? appsObserved - previous.apps.length : 0;

  const sevenDayEvents = changes.filter(
    change => daysBetween(change.at, latest.capturedAt) <= 7 && daysBetween(change.at, latest.capturedAt) >= 0,
  );
  const updatedRecently = sevenDayEvents.filter(change => change.kind === 'APP_UPDATED').length;

  const changesSincePrevious = previous
    ? changes.filter(change => new Date(change.at).getTime() > new Date(previous.capturedAt).getTime())
        .length
    : changes.length;

  const usageMillis = capabilities.usageAccess ? sumUsage(latest) : null;
  const age = describeAge(latest.capturedAt, now.toISOString());

  return {
    dayStamp: formatDayStamp(latest.capturedAt),
    title: age === 'hoy' ? 'Hoy' : age === 'ayer' ? 'Ayer' : `Estado de ${age}`,
    subtitle: previous
      ? `${changesSincePrevious} ${changesSincePrevious === 1 ? 'cambio' : 'cambios'} desde ${describeAge(
          previous.capturedAt,
          latest.capturedAt,
        )}`
      : 'primer estado observado',
    freeBytes,
    freeDelta,
    freeDeltaDays: sevenDaysAgo
      ? Math.max(1, daysBetween(sevenDaysAgo.capturedAt, latest.capturedAt))
      : 0,
    appsObserved,
    appsDelta,
    updatedRecently,
    usageMillis,
    usageBars: usageBars(snapshots),
    lastObservedClock: formatClock(latest.capturedAt),
    hasUsageAccess: capabilities.usageAccess,
    changesSincePrevious,
  };
}

// ── Apps ─────────────────────────────────────────────────────────────────────

/**
 * Cambio más reciente de un paquete. El orden de `changes` no está garantizado por el
 * contrato, así que se busca por instante y no por posición.
 */
export function latestChangeFor(
  changes: ChangeEvent[],
  packageName: string,
): ChangeEvent | null {
  let latest: ChangeEvent | null = null;
  for (const change of changes) {
    if (change.packageName !== packageName) {
      continue;
    }
    if (!latest || new Date(change.at).getTime() > new Date(latest.at).getTime()) {
      latest = change;
    }
  }
  return latest;
}

/**
 * Índice de corte de la banda "habitual": la serie **anterior** a la ventana del último
 * cambio observado. Así la banda no incluye la anomalía que el propio cambio describe.
 * Sin ventana declarada, solo se excluye el valor actual.
 */
export function bandCutoffIndex(snapshots: Snapshot[], change: ChangeEvent | null): number {
  const last = snapshots.length - 1;
  if (!change?.window || last < 1) {
    return last;
  }
  const from = new Date(change.window.from).getTime();
  const index = snapshots.findIndex(
    snapshot => new Date(snapshot.capturedAt).getTime() >= from,
  );
  return index > 0 ? index : last;
}

export interface AppRow {
  packageName: string;
  label: string;
  initial: string;
  sizeBytes: number | null;
  /** Variación de almacenamiento respecto al snapshot anterior, si se conoce. */
  storageDeltaBytes: number | null;
  usageMillis: number | null;
  lastEvent: ChangeEvent | null;
  lastUpdateTime: string | null;
  versionName: string | null;
  /** Magnitud del último cambio asociado: decide el acento visual. */
  magnitude: 1 | 2 | 3;
}

export function buildAppRows(snapshots: Snapshot[], changes: ChangeEvent[]): AppRow[] {
  const latest = snapshots[snapshots.length - 1];
  if (!latest) {
    return [];
  }
  const previousById = new Map(
    (snapshots[snapshots.length - 2]?.apps ?? []).map(app => [app.packageName, app]),
  );

  // Una sola pasada por los cambios: buscar por cada app era apps × cambios.
  const lastByPackage = new Map<string, { at: number; change: ChangeEvent }>();
  for (const change of changes) {
    if (change.packageName) {
      const at = new Date(change.at).getTime();
      const known = lastByPackage.get(change.packageName);
      if (!known || at > known.at) {
        lastByPackage.set(change.packageName, { at, change });
      }
    }
  }

  return latest.apps.map(app => {
    const previous = previousById.get(app.packageName);
    const storageDeltaBytes =
      app.storageBytes !== null && previous?.storageBytes !== null && previous !== undefined
        ? app.storageBytes - (previous.storageBytes ?? 0)
        : null;
    const lastEvent = lastByPackage.get(app.packageName)?.change ?? null;
    return {
      packageName: app.packageName,
      label: app.label,
      initial: app.label.slice(0, 1).toUpperCase(),
      sizeBytes: app.storageBytes,
      storageDeltaBytes: storageDeltaBytes === 0 ? null : storageDeltaBytes,
      usageMillis: app.foregroundMillis,
      lastEvent,
      lastUpdateTime: app.lastUpdateTime,
      versionName: app.versionName,
      magnitude: lastEvent?.magnitude ?? 1,
    };
  });
}

export function sortAppRows(rows: AppRow[], sort: AppSort): AppRow[] {
  const copy = [...rows];
  switch (sort) {
    case 'almacenamiento':
      return copy.sort((a, b) => (b.sizeBytes ?? -1) - (a.sizeBytes ?? -1));
    case 'crecimiento':
      return copy.sort((a, b) => (b.storageDeltaBytes ?? 0) - (a.storageDeltaBytes ?? 0));
    case 'uso':
      return copy.sort((a, b) => (b.usageMillis ?? -1) - (a.usageMillis ?? -1));
    case 'actualizadas':
      return copy.sort(
        (a, b) =>
          new Date(b.lastUpdateTime ?? 0).getTime() - new Date(a.lastUpdateTime ?? 0).getTime(),
      );
    case 'recientes':
    default:
      return copy.sort(
        (a, b) =>
          new Date(b.lastEvent?.at ?? b.lastUpdateTime ?? 0).getTime() -
          new Date(a.lastEvent?.at ?? a.lastUpdateTime ?? 0).getTime(),
      );
  }
}

/** Texto de "último evento" de una fila de la lista de apps. */
export function lastEventLabel(row: AppRow, now: Date = new Date()): string {
  if (row.lastEvent) {
    return `${categoryOf(row.lastEvent)} · ${describeAge(row.lastEvent.at, now.toISOString())} ${formatClock(
      row.lastEvent.at,
    )}`;
  }
  if (row.lastUpdateTime) {
    return `Sin cambios · actualizada ${formatObservedAt(row.lastUpdateTime, false)}`;
  }
  return 'Sin eventos observados';
}

/** Variación mostrada en la lista de apps: el delta del último cambio manda. */
export function rowDeltaLabel(row: AppRow): string {
  if (row.lastEvent && row.lastEvent.kind !== 'APP_UPDATED') {
    return row.lastEvent.delta.length > 0 ? row.lastEvent.delta : formatBytesDelta(row.storageDeltaBytes);
  }
  if (row.storageDeltaBytes !== null) {
    return formatBytesDelta(row.storageDeltaBytes);
  }
  if (row.lastEvent?.kind === 'APP_UPDATED') {
    return row.lastEvent.delta;
  }
  return 'sin cambios';
}

// ── Detalle de app ───────────────────────────────────────────────────────────

export interface MetricCell {
  k: string;
  v: string;
  /** `null` = dato no disponible (se pinta atenuado, nunca como cero). */
  available: boolean;
}

export interface ContextBand {
  k: string;
  habitualLabel: string;
  actualLabel: string;
  /** Posición y ancho de la banda y del marcador, en porcentaje. */
  bandLeft: number;
  bandWidth: number;
  markLeft: number;
}

export interface HistoryRow {
  when: string;
  title: string;
  delta: string;
  accent: boolean;
}

export interface AppDetailModel {
  packageName: string;
  label: string;
  initial: string;
  versionName: string | null;
  lastUpdateLabel: string;
  now: MetricCell[];
  series: UsagePoint[];
  seriesCaption: { from: string; to: string };
  context: ContextBand[];
  history: HistoryRow[];
  hasUsageAccess: boolean;
}

/**
 * Recorrido (min/max) del tramo **histórico** de una serie. El tramo se elige fuera
 * (ver `bandCutoffIndex`), de modo que aquí no se descarta ningún punto.
 */
export function computeBand(values: number[]): { min: number; max: number } {
  const usable = values.filter(value => Number.isFinite(value));
  if (usable.length === 0) {
    return { min: 0, max: 0 };
  }
  return { min: Math.min(...usable), max: Math.max(...usable) };
}

function bandPlacement(min: number, max: number, actual: number): Omit<ContextBand, 'k' | 'habitualLabel' | 'actualLabel'> {
  const scale = Math.max(max, actual) * 1.08 || 1;
  return {
    bandLeft: Math.round((min / scale) * 1000) / 10,
    bandWidth: Math.round(((max - min) / scale) * 1000) / 10,
    markLeft: Math.round((actual / scale) * 1000) / 10,
  };
}

export function buildAppDetail(
  snapshots: Snapshot[],
  changes: ChangeEvent[],
  packageName: string,
  capabilities: Capabilities,
): AppDetailModel | null {
  const latest = snapshots[snapshots.length - 1];
  if (!latest) {
    return null;
  }
  const app = latest.apps.find(candidate => candidate.packageName === packageName);
  if (!app) {
    return null;
  }

  const storageSeries = snapshots
    .map(snapshot => snapshot.apps.find(candidate => candidate.packageName === packageName))
    .map(entry => entry?.storageBytes ?? null);
  const usageSeries = snapshots
    .map(snapshot => snapshot.apps.find(candidate => candidate.packageName === packageName))
    .map(entry => entry?.foregroundMillis ?? null);

  const hasUsage = capabilities.usageAccess && usageSeries.some(value => value !== null);
  const chartSource = hasUsage ? usageSeries : storageSeries;
  const numeric = chartSource.map(value => value ?? 0);
  const max = Math.max(...numeric, 1);
  const series: UsagePoint[] = chartSource.map((value, index) => ({
    label: formatShortDate(snapshots[index]!.capturedAt),
    height: value === null ? 0 : Math.round((value / max) * 100),
    accent: index >= chartSource.length - 2,
  }));

  const sevenDayUsage = hasUsage ? usageSeries.slice(-7) : [];
  const sevenDayTotal = sevenDayUsage.some(value => value !== null)
    ? sevenDayUsage.reduce<number>((total, value) => total + (value ?? 0), 0)
    : null;

  const now: MetricCell[] = [
    {
      k: 'ALMACENAMIENTO',
      v: app.storageBytes === null ? 'no disponible' : formatBytes(app.storageBytes),
      available: app.storageBytes !== null,
    },
    {
      k: 'USO 7 DÍAS',
      v: sevenDayTotal === null ? 'no disponible' : formatDuration(sevenDayTotal),
      available: sevenDayTotal !== null,
    },
    {
      k: 'VERSIÓN',
      v: app.versionName ?? 'no disponible',
      available: app.versionName !== null,
    },
    {
      k: 'ÚLTIMA ACTUALIZACIÓN',
      v: app.lastUpdateTime ? formatObservedAt(app.lastUpdateTime, false) : 'no disponible',
      available: app.lastUpdateTime !== null,
    },
  ];

  const lastEvent = latestChangeFor(changes, packageName);
  const cutoff = bandCutoffIndex(snapshots, lastEvent);

  /** Banda de contexto: min/max de la serie hasta `cutoff`, frente al valor actual. */
  function pushBand(
    key: string,
    raw: Array<number | null>,
    format: (value: number) => string,
  ): void {
    if (!raw.some(value => value !== null)) {
      return;
    }
    const values = raw.map(value => value ?? 0);
    const historical = values.slice(0, Math.max(1, cutoff));
    const { min, max } = computeBand(historical);
    const actual = values[values.length - 1] ?? 0;
    context.push({
      k: key,
      habitualLabel: `${format(min)} – ${format(max)}`,
      actualLabel: format(actual),
      ...bandPlacement(min, max, actual),
    });
  }

  const context: ContextBand[] = [];
  pushBand('ALMACENAMIENTO', storageSeries, formatBytes);
  if (hasUsage) {
    pushBand('USO DIARIO', usageSeries, formatDuration);
  }

  const history: HistoryRow[] = changes
    .filter(change => change.packageName === packageName)
    .slice()
    .sort((a, b) => new Date(b.at).getTime() - new Date(a.at).getTime())
    .map(change => ({
      when: `${formatObservedAt(change.at)}`,
      title: change.title,
      delta: change.delta,
      accent: deltaIsAccent(change.magnitude),
    }));

  return {
    packageName: app.packageName,
    label: app.label,
    initial: app.label.slice(0, 1).toUpperCase(),
    versionName: app.versionName,
    lastUpdateLabel: app.lastUpdateTime ? formatObservedAt(app.lastUpdateTime, false) : 'no disponible',
    now,
    series,
    seriesCaption: {
      from: formatShortDate(snapshots[0]!.capturedAt),
      to: formatShortDate(latest.capturedAt),
    },
    context,
    history,
    hasUsageAccess: capabilities.usageAccess,
  };
}

// ── Comparar ─────────────────────────────────────────────────────────────────

export interface CompareOption {
  id: string;
  label: string;
  sub: string;
  /** Fecha de referencia del momento elegido. */
  capturedAt: string;
  isMarker: boolean;
}

export interface CompareGroup {
  label: string;
  summary: string;
  rows: Array<{ label: string; delta: string; accent: boolean }>;
}

export interface CompareModel {
  fromLabel: string;
  before: MetricCell[];
  after: MetricCell[];
  pairs: Array<{ k: string; from: string; to: string; delta: string; accent: boolean }>;
  groups: CompareGroup[];
  unknowns: string[];
  eventCount: number;
}

/**
 * Opciones del selector "¿Qué cambió desde…?".
 * `marker` es el punto de referencia que marca el usuario (estado de la app, no un dato).
 */
export function compareOptions(
  snapshots: Snapshot[],
  marker: { capturedAt: string; label: string } | null,
): CompareOption[] {
  const latest = snapshots[snapshots.length - 1];
  if (!latest) {
    return [];
  }
  const options: CompareOption[] = [];
  const daily = snapshots.filter(
    snapshot => daysBetween(snapshot.capturedAt, latest.capturedAt) >= 1,
  );

  const yesterdaySnapshot = daily[daily.length - 1];
  if (yesterdaySnapshot) {
    options.push({
      id: yesterdaySnapshot.id,
      label: 'Ayer',
      sub: `${formatObservedAt(yesterdaySnapshot.capturedAt)} · snapshot anterior`,
      capturedAt: yesterdaySnapshot.capturedAt,
      isMarker: false,
    });
  }
  const twoDaysAgo = daily[daily.length - 2];
  if (twoDaysAgo) {
    options.push({
      id: twoDaysAgo.id,
      label: `Hace 2 días`,
      sub: formatObservedAt(twoDaysAgo.capturedAt),
      capturedAt: twoDaysAgo.capturedAt,
      isMarker: false,
    });
  }
  const sevenDaysAgoThem = snapshots
    .slice()
    .reverse()
    .find(snapshot => daysBetween(snapshot.capturedAt, latest.capturedAt) >= 7);
  if (sevenDaysAgoThem) {
    options.push({
      id: sevenDaysAgoThem.id,
      label: 'Hace 7 días',
      sub: formatObservedAt(sevenDaysAgoThem.capturedAt),
      capturedAt: sevenDaysAgoThem.capturedAt,
      isMarker: false,
    });
  }
  options.push({
    id: 'marker',
    label: 'Mi punto de referencia',
    sub: marker
      ? `${formatObservedAt(marker.capturedAt)} · «${marker.label}»`
      : 'aún no has marcado un momento',
    capturedAt: marker?.capturedAt ?? latest.capturedAt,
    isMarker: true,
  });
  return options;
}

export function buildCompareModel(
  from: Snapshot,
  to: Snapshot,
  changes: ChangeEvent[],
  capabilities: Capabilities,
): CompareModel {
  const fromFree = from.device.storage?.freeBytes ?? null;
  const toFree = to.device.storage?.freeBytes ?? null;
  const freeDelta = fromFree !== null && toFree !== null ? toFree - fromFree : null;

  const usageTo = capabilities.usageAccess ? sumUsage(to) : null;
  const usageFrom = capabilities.usageAccess ? sumUsage(from) : null;
  const usageDelta = usageFrom !== null && usageTo !== null ? usageTo - usageFrom : null;

  const appsFrom = from.apps.length;
  const appsTo = to.apps.length;

  const metric = (key: string, value: string, available: boolean): MetricCell => ({
    k: key,
    v: value,
    available,
  });

  const before: MetricCell[] = [
    metric('libres', fromFree === null ? '—' : formatBytes(fromFree), fromFree !== null),
    metric('apps observadas', String(appsFrom), true),
    metric('uso', usageFrom === null ? '—' : formatDurationShort(usageFrom), usageFrom !== null),
  ];
  const after: MetricCell[] = [
    metric('libres', toFree === null ? '—' : formatBytes(toFree), toFree !== null),
    metric('apps observadas', String(appsTo), true),
    metric('uso', usageTo === null ? '—' : formatDurationShort(usageTo), usageTo !== null),
  ];

  const pairs: CompareModel['pairs'] = [
    {
      k: 'ESPACIO LIBRE',
      from: fromFree === null ? '—' : formatBytes(fromFree),
      to: toFree === null ? '—' : formatBytes(toFree),
      delta: freeDelta === null ? 'no disponible' : formatBytesDelta(freeDelta),
      accent: freeDelta !== null && Math.abs(freeDelta) > 512 * 1024 * 1024,
    },
    {
      k: 'APPS OBSERVADAS',
      from: String(appsFrom),
      to: String(appsTo),
      delta: appsTo === appsFrom ? 'sin cambios' : `${appsTo - appsFrom > 0 ? '+' : ''}${appsTo - appsFrom}`,
      accent: appsTo !== appsFrom,
    },
    {
      k: 'USO',
      from: usageFrom === null ? '—' : formatDurationShort(usageFrom),
      to: usageTo === null ? '—' : formatDurationShort(usageTo),
      delta: usageDelta === null ? 'sin permiso' : formatDurationShort(usageDelta),
      accent: usageDelta !== null && Math.abs(usageDelta) > 30 * 60000,
    },
  ];

  const inWindow = changes.filter(
    change =>
      new Date(change.at).getTime() > new Date(from.capturedAt).getTime() &&
      new Date(change.at).getTime() <= new Date(to.capturedAt).getTime(),
  );

  const installed = inWindow.filter(change => change.kind === 'APP_INSTALLED');
  const updated = inWindow.filter(change => change.kind === 'APP_UPDATED');
  const storageChanges = inWindow.filter(
    change => change.kind === 'APP_STORAGE_CHANGED' || change.kind === 'DEVICE_STORAGE_CHANGED',
  );
  const usageChanges = inWindow.filter(change => change.kind === 'APP_USAGE_CHANGED');

  const groups: CompareGroup[] = [];
  if (installed.length || updated.length) {
    const parts: string[] = [];
    if (installed.length) {
      parts.push(`+${installed.length} instalada${installed.length === 1 ? '' : 's'}`);
    }
    if (updated.length) {
      parts.push(`${updated.length} actualizada${updated.length === 1 ? '' : 's'}`);
    }
    groups.push({
      label: 'Apps',
      summary: parts.join(' · '),
      rows: [
        ...installed.map(change => ({
          label: change.title,
          delta: change.delta || 'nueva',
          accent: deltaIsAccent(change.magnitude),
        })),
        ...updated.map(change => ({
          label: change.title,
          delta: change.delta,
          accent: deltaIsAccent(change.magnitude),
        })),
      ],
    });
  }
  if (storageChanges.length) {
    groups.push({
      label: 'Espacio',
      summary: freeDelta === null ? 'sin medición' : `${formatBytesDelta(freeDelta)} libres`,
      rows: storageChanges.map(change => ({
        label: change.title,
        delta: change.delta,
        accent: deltaIsAccent(change.magnitude),
      })),
    });
  }
  if (capabilities.usageAccess) {
    groups.push({
      label: 'Uso',
      summary: usageDelta === null ? 'sin medición' : `${formatDurationShort(usageDelta)} de uso`,
      rows:
        usageChanges.length > 0
          ? usageChanges.map(change => ({
              label: change.title,
              delta: change.delta,
              accent: deltaIsAccent(change.magnitude),
            }))
          : [{ label: 'Sin cambios de uso relevantes', delta: '—', accent: false }],
    });
  } else {
    groups.push({
      label: 'Uso',
      summary: 'requiere Acceso de uso',
      rows: [{ label: 'Uso por aplicación no disponible', delta: 'sin permiso', accent: false }],
    });
  }

  const gaps: string[] = [];
  if (!capabilities.usageAccess) {
    gaps.push('PHONELOG no puede ver el uso por aplicación sin Acceso de uso.');
  }
  if (capabilities.packageVisibility === 'filtered') {
    gaps.push(
      'Android limita qué aplicaciones puede observar PHONELOG: una app puede desaparecer de la lista sin haber sido desinstalada.',
    );
  }
  gaps.push(
    'PHONELOG no puede saber qué aplicación ralentizó el teléfono ni la actividad de CPU de otras apps.',
  );

  return {
    fromLabel: formatObservedAt(from.capturedAt),
    before,
    after,
    pairs,
    groups,
    unknowns: gaps,
    eventCount: inWindow.length,
  };
}

/**
 * Aviso del inicio del historial (el prototipo muestra aquí el hueco sin observaciones).
 * Describe un hueco real: todo lo anterior al primer snapshot guardado.
 */
export function historyStartNotice(snapshots: Snapshot[]): string {
  const first = snapshots[0];
  if (!first) {
    return 'Todavía no hay ninguna observación registrada.';
  }
  return `Sin observaciones antes del ${formatObservedAt(
    first.capturedAt,
  )} · el historial empieza en el primer estado guardado`;
}
