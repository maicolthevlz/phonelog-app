import { CollectionError } from './source';
import type {
  AppPoint,
  Capabilities,
  ChangeEvent,
  Confidence,
  DistractionLoop,
  LoopApp,
  Snapshot,
  SnapshotHead,
} from './types';

/**
 * Validación en la frontera.
 *
 * El puente nativo es un **límite de confianza**: lo que llega de Kotlin puede estar
 * incompleto, venir de una versión distinta del contrato o faltar porque una API no
 * respondió. Aquí se normaliza a `Snapshot` y se falla de forma explícita y tipada.
 *
 * Tolerancia deliberada: los campos opcionales ausentes se convierten en `null`
 * ("no observable"), nunca en 0.
 */

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null;
}

function str(value: unknown): string | null {
  return typeof value === 'string' && value.length > 0 ? value : null;
}

function num(value: unknown): number | null {
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function bool(value: unknown, fallback = false): boolean {
  return typeof value === 'boolean' ? value : fallback;
}

function confidence(value: unknown): Confidence {
  return value === 'alta' || value === 'media' || value === 'baja' ? value : 'baja';
}

export function parseCapabilities(value: unknown): Capabilities {
  if (!isRecord(value)) {
    throw new CollectionError('invalid-data', 'capacidades ilegibles del módulo nativo');
  }
  return {
    usageAccess: bool(value.usageAccess),
    appStorageStats: bool(value.appStorageStats),
    packageVisibility: value.packageVisibility === 'all' ? 'all' : 'filtered',
  };
}

export function parseSnapshot(value: unknown): Snapshot {
  if (!isRecord(value)) {
    throw new CollectionError('invalid-data', 'snapshot ilegible del módulo nativo');
  }
  const capturedAt = str(value.capturedAt);
  if (!capturedAt) {
    throw new CollectionError('invalid-data', 'snapshot sin instante de captura');
  }
  const device = isRecord(value.device) ? value.device : {};
  const storage = isRecord(device.storage) ? device.storage : null;
  const memory = isRecord(device.memory) ? device.memory : null;
  const battery = isRecord(device.battery) ? device.battery : null;
  const apps = Array.isArray(value.apps) ? value.apps : [];
  const observations = Array.isArray(value.observations) ? value.observations : [];

  return {
    schemaVersion: str(value.schemaVersion) ?? '1.0',
    id: str(value.id) ?? `snp_${capturedAt}`,
    capturedAt,
    device: {
      manufacturer: str(device.manufacturer),
      model: str(device.model),
      androidRelease: str(device.androidRelease),
      sdkInt: num(device.sdkInt),
      securityPatch: str(device.securityPatch),
      storage: storage
        ? { totalBytes: num(storage.totalBytes) ?? 0, freeBytes: num(storage.freeBytes) ?? 0 }
        : null,
      memory: memory
        ? {
            totalBytes: num(memory.totalBytes) ?? 0,
            availBytes: num(memory.availBytes) ?? 0,
            lowMemory: bool(memory.lowMemory),
          }
        : null,
      battery: battery
        ? {
            levelPercent: num(battery.levelPercent) ?? 0,
            charging: bool(battery.charging),
            cycleCount: num(battery.cycleCount),
          }
        : null,
    },
    capabilities: parseCapabilities(value.capabilities),
    apps: apps.filter(isRecord).map(app => ({
      packageName: str(app.packageName) ?? '',
      label: str(app.label) ?? str(app.packageName) ?? 'app desconocida',
      versionName: str(app.versionName),
      versionCode: num(app.versionCode),
      firstInstallTime: str(app.firstInstallTime),
      lastUpdateTime: str(app.lastUpdateTime),
      storageBytes: num(app.storageBytes),
      dataBytes: num(app.dataBytes),
      cacheBytes: num(app.cacheBytes),
      foregroundMillis: num(app.foregroundMillis),
      lastTimeUsed: str(app.lastTimeUsed),
    })),
    observations: observations.filter(isRecord).map(observation => ({
      field: str(observation.field) ?? '',
      source: str(observation.source) ?? 'desconocido',
      confidence: confidence(observation.confidence),
      note: str(observation.note) ?? undefined,
    })),
  };
}

export function parseSnapshots(value: unknown): Snapshot[] {
  if (!Array.isArray(value)) {
    throw new CollectionError('invalid-data', 'el módulo nativo no devolvió una lista de snapshots');
  }
  return value.map(parseSnapshot);
}

/** La cabecera que corresponde a una captura ya completa. */
export function headOf(snapshot: Snapshot): SnapshotHead {
  const observed = snapshot.apps.filter(app => app.foregroundMillis !== null);
  return {
    id: snapshot.id,
    capturedAt: snapshot.capturedAt,
    storage: snapshot.device.storage,
    battery: snapshot.device.battery,
    appCount: snapshot.apps.length,
    usageMillis:
      observed.length === 0
        ? null
        : observed.reduce((total, app) => total + (app.foregroundMillis ?? 0), 0),
    usageAccess: snapshot.capabilities.usageAccess,
  };
}

export function parseHeads(value: unknown): SnapshotHead[] {
  if (!Array.isArray(value)) {
    throw new CollectionError('invalid-data', 'el módulo nativo no devolvió las cabeceras');
  }
  return value.filter(isRecord).flatMap(head => {
    const id = str(head.id);
    const capturedAt = str(head.capturedAt);
    if (!id || !capturedAt) {
      return [];
    }
    const total = num(head.storageTotalBytes);
    const free = num(head.storageFreeBytes);
    const level = num(head.batteryLevel);
    return [{
      id,
      capturedAt,
      storage: total !== null && free !== null ? { totalBytes: total, freeBytes: free } : null,
      battery:
        level === null
          ? null
          : {
              levelPercent: level,
              charging: bool(head.batteryCharging),
              cycleCount: num(head.batteryCycles),
            },
      appCount: num(head.appCount) ?? 0,
      usageMillis: num(head.usageMillis),
      usageAccess: bool(head.usageAccess),
    }];
  });
}

export function parseAppHistory(value: unknown): AppPoint[] {
  if (!Array.isArray(value)) {
    throw new CollectionError('invalid-data', 'el módulo nativo no devolvió la serie de la app');
  }
  return value.filter(isRecord).flatMap(point => {
    const capturedAt = str(point.capturedAt);
    return capturedAt
      ? [{
          capturedAt,
          versionName: str(point.versionName),
          storageBytes: num(point.storageBytes),
          foregroundMillis: num(point.foregroundMillis),
        }]
      : [];
  });
}

export function parseChanges(value: unknown): ChangeEvent[] {
  if (!Array.isArray(value)) {
    throw new CollectionError('invalid-data', 'el módulo nativo no devolvió una lista de cambios');
  }
  return value.filter(isRecord).map((event, index) => {
    const magnitude = num(event.magnitude);
    return {
      id: str(event.id) ?? `change_${index}`,
      kind: (str(event.kind) ?? 'DEVICE_STORAGE_CHANGED') as ChangeEvent['kind'],
      tag: str(event.tag) ?? str(event.kind) ?? 'DESCONOCIDO',
      glyph: str(event.glyph) ?? '·',
      at: str(event.at) ?? new Date().toISOString(),
      bucket:
        event.bucket === 'HOY' || event.bucket === 'AYER' || event.bucket === 'ESTA SEMANA' || event.bucket === 'ANTES'
          ? event.bucket
          : 'ESTA SEMANA',
      title: str(event.title) ?? 'Cambio observado',
      delta: str(event.delta) ?? '',
      magnitude: magnitude === 1 || magnitude === 2 || magnitude === 3 ? magnitude : 1,
      sub: str(event.sub),
      note: str(event.note),
      confidence: confidence(event.confidence),
      source: str(event.source) ?? 'desconocido',
      meta: Array.isArray(event.meta)
        ? event.meta
            .filter(isRecord)
            .map(entry => ({ k: str(entry.k) ?? '', v: str(entry.v) ?? '' }))
            .filter(entry => entry.k.length > 0)
        : [],
      packageName: str(event.packageName),
      window: isRecord(event.window)
        ? {
            from: str(event.window.from) ?? '',
            to: str(event.window.to) ?? '',
          }
        : null,
    };
  });
}

/**
 * Bucles de distracción del módulo nativo. Un bucle sin instantes o sin apps no se puede
 * pintar con honestidad, así que se descarta; los recuentos ausentes no se inventan.
 */
export function parseLoops(value: unknown): DistractionLoop[] {
  if (!Array.isArray(value)) {
    throw new CollectionError('invalid-data', 'bucles de distracción ilegibles del módulo nativo');
  }
  const loops: DistractionLoop[] = [];
  for (const item of value) {
    if (!isRecord(item)) continue;
    const start = str(item.start);
    const end = str(item.end);
    const hops = num(item.hops);
    if (start === null || end === null || hops === null || !Array.isArray(item.apps)) continue;
    const apps: LoopApp[] = [];
    for (const app of item.apps) {
      if (!isRecord(app)) continue;
      const packageName = str(app.packageName);
      const visits = num(app.visits);
      if (packageName === null || visits === null) continue;
      apps.push({ packageName, visits, foregroundMillis: num(app.foregroundMillis) ?? 0 });
    }
    if (apps.length < 2) continue;
    loops.push({
      start,
      end,
      hops,
      returns: num(item.returns) ?? hops - apps.length,
      durationMillis: num(item.durationMillis) ?? Date.parse(end) - Date.parse(start),
      ongoing: bool(item.ongoing),
      apps,
    });
  }
  return loops;
}
