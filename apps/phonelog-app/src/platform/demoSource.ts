import { KIND_CATEGORY } from '../domain/derive';
import {
  DEMO_EVENTS,
  DEMO_SNAPSHOTS,
} from './fixtures';
import { CollectionError } from './source';
import type { ChangeQuery, SnapshotSource } from './source';
import type {
  DistractionLoop,
  Capabilities,
  Capability,
  CapabilityId,
  CapabilityRegistry,
  CapturePreferences,
  CaptureResult,
  ChangeCategory,
  ChangeEvent,
  ComparisonResult,
  Insight,
  TimelinePage,
  TimelineQuery,
} from './types';
import { headOf } from './validate';

/**
 * Adaptador de demostración: sirve el escenario del prototipo sin tocar el dispositivo.
 * Se usa en desarrollo, en tests y siempre que el módulo nativo no esté disponible.
 */
export function createDemoSource(): SnapshotSource {
  const snapshots = [...DEMO_SNAPSHOTS].sort(
    (a, b) => new Date(a.capturedAt).getTime() - new Date(b.capturedAt).getTime(),
  );
  const latest = snapshots[snapshots.length - 1]!;
  // Los valores por defecto del módulo nativo, para que Ajustes se dibuje igual.
  const preferences: CapturePreferences = {
    backgroundEnabled: false,
    intervalHours: 6,
    retentionDays: 365,
    captureOnOpen: false,
    onboardingDone: false,
    themeMode: 'system',
    alertSecurity: false,
    alertStorage: false,
    alertChanges: false,
    alertMinHours: 24,
    loopAlerts: false,
  };

  function capi(): Capabilities {
    return latest.capabilities;
  }

  function changes(query?: ChangeQuery): ChangeEvent[] {
    const from = query?.fromIso ?? null;
    const to = query?.toIso ?? latest.capturedAt;

    return DEMO_EVENTS.filter(event => {
      const at = new Date(event.at).getTime();
      if (from && at <= new Date(from).getTime()) {
        return false;
      }
      if (to && at > new Date(to).getTime()) {
        return false;
      }
      return true;
    }).sort((a, b) => new Date(b.at).getTime() - new Date(a.at).getTime());
  }

  return {
    kind: 'demo',
    async getCapabilities() {
      return capi();
    },
    async listSnapshots() {
      return snapshots;
    },
    async listHeads() {
      return snapshots.map(headOf);
    },
    async listRecentSnapshots(limit) {
      return snapshots.slice(-Math.max(1, limit));
    },
    async getSnapshot(id) {
      return snapshots.find(snapshot => snapshot.id === id) ?? null;
    },
    async getAppHistory(packageName) {
      return snapshots.flatMap(snapshot => {
        const app = snapshot.apps.find(entry => entry.packageName === packageName);
        return app
          ? [{
              capturedAt: snapshot.capturedAt,
              versionName: app.versionName,
              storageBytes: app.storageBytes,
              foregroundMillis: app.foregroundMillis,
            }]
          : [];
      });
    },
    async listRecentChanges(limit) {
      return changes().slice(0, limit);
    },
    async listChanges(query) {
      return changes(query);
    },
    async capture() {
      // En modo demostración no se inventa un snapshot nuevo: se devuelve el último.
      return latest;
    },
    async openUsageAccessSettings() {
      // En demostración no hay Ajustes que abrir: no se simula una acción del sistema.
      return false;
    },
    async areNotificationsEnabled() {
      return false;
    },
    async openNotificationSettings() {
      return false;
    },

    // ── Motores del núcleo ─────────────────────────────────────────────────
    //
    // Los motores (línea temporal, observaciones, comparación) viven en `phonelog-core`
    // y corren en el dispositivo. La demostración **no los reimplementa en TypeScript**:
    // sería un segundo motor con reglas propias, que es justo lo que la arquitectura
    // prohíbe (regla 3). Lo que hace es declarar lo que no puede responder.

    async getCapabilityRegistry(): Promise<CapabilityRegistry> {
      const base = capi();
      // Los estados se derivan de las capacidades del escenario, sin inventar motivos:
      // en demostración nada se ha comprobado contra un sistema real.
      const describe = (
        id: CapabilityId,
        label: string,
        grants: string,
        granted: boolean,
      ): Capability => ({
        id,
        label,
        grants,
        state: granted ? 'available' : 'requires_authorization',
        detail: granted
          ? 'Escenario de demostración: no se ha comprobado en un dispositivo.'
          : 'No disponible en el escenario de demostración.',
        available: granted,
        actionable: false,
        checkedAtSdkInt: 0,
      });

      return {
        ...base,
        degraded: !base.usageAccess,
        capabilities: [
          describe('usageAccess', 'Acceso de uso', 'Tiempo de uso por aplicación.', base.usageAccess),
          describe(
            'appStorageStats',
            'Tamaño por aplicación',
            'Cuánto ocupa cada app.',
            base.appStorageStats,
          ),
          describe(
            'packageInventory',
            'Inventario de aplicaciones',
            'Qué aplicaciones hay instaladas.',
            base.packageVisibility === 'all',
          ),
          describe('deviceStorage', 'Almacenamiento del dispositivo', 'Espacio libre.', true),
          describe('deviceState', 'Estado del dispositivo', 'Versión y modelo.', true),
          describe(
            'backgroundCapture',
            'Observación en segundo plano',
            'Capturas periódicas.',
            false,
          ),
        ],
      };
    },

    /**
     * Línea temporal del escenario. Agrupa por la bandeja que **ya trae** cada evento de
     * demostración: es reordenar un campo existente, no recalcular una regla.
     */
    async getTimeline(query?: TimelineQuery): Promise<TimelinePage> {
      const all = changes();
      const category = query?.category ?? 'Todo';
      const search = (query?.search ?? '').trim().toLowerCase();
      const matches = all.filter(event => {
        const inCategory = category === 'Todo' || KIND_CATEGORY[event.kind] === category;
        const inSearch =
          search.length === 0 ||
          event.title.toLowerCase().includes(search) ||
          (event.packageName ?? '').toLowerCase().includes(search);
        return inCategory && inSearch;
      });

      const offset = Math.max(0, query?.offset ?? 0);
      const limit = query?.limit && query.limit > 0 ? query.limit : 50;
      const page = matches.slice(offset, offset + limit);

      const buckets: TimelinePage['sections'] = [];
      for (const bucket of ['HOY', 'AYER', 'ESTA SEMANA', 'ANTES'] as const) {
        const events = page.filter(event => event.bucket === bucket);
        if (events.length > 0) {
          buckets.push({ bucket, label: bucket, events });
        }
      }

      const counts = { Todo: 0, Apps: 0, Espacio: 0, Uso: 0, Observación: 0 } as Record<
        ChangeCategory,
        number
      >;
      for (const event of all) {
        counts[KIND_CATEGORY[event.kind]] += 1;
        counts.Todo += 1;
      }

      return {
        sections: buckets,
        total: matches.length,
        offset,
        limit,
        returned: page.length,
        hasMore: offset + page.length < matches.length,
        deduplicated: 0,
        counts,
      };
    },

    async listDistractionLoops(): Promise<DistractionLoop[]> {
      // Escenario sintético, como el resto de la demo: un bucle que acaba de terminar y
      // otro de la mañana, para poder mirar la pantalla sin teléfono.
      return demoLoops(Date.now());
    },

    async getInsights(): Promise<Insight[]> {
      // El motor de observaciones exige una línea base de capturas reales. Inventar
      // tarjetas aquí sería exactamente la clase de dato falso que el producto evita.
      return [];
    },

    async compareRange(fromIso: string, toIso: string): Promise<ComparisonResult> {
      return {
        coverage: {
          requestedFrom: fromIso,
          requestedTo: toIso,
          resolvedFrom: null,
          resolvedTo: null,
          snapshotsInRange: 0,
          usableSnapshots: 0,
          exact: false,
          comparable: false,
          usageComplete: false,
          resolvedSpanMillis: 0,
          requestedSpanMillis: 0,
        },
        comparable: false,
        hasChanges: false,
        from: null,
        to: null,
        storage: {
          freeBefore: null,
          freeAfter: null,
          freeDelta: null,
          usedDelta: null,
          freeDeltaLabel: 'no disponible',
          observable: false,
          changed: false,
        },
        apps: {
          installed: [],
          disappeared: [],
          updated: [],
          grew: [],
          shrank: [],
          hasChanges: false,
        },
        usage: {
          totalMillis: null,
          totalLabel: 'no disponible',
          observable: false,
          complete: false,
          snapshotsCounted: 0,
          snapshotsInRange: 0,
          unavailableReason: 'La comparación se calcula en el dispositivo.',
          perApp: [],
        },
        events: [],
        limitations: [
          'La comparación entre dos momentos la calcula el motor del dispositivo: en la ' +
            'vista previa de demostración no está disponible.',
        ],
      };
    },

    async captureNow(): Promise<CaptureResult> {
      return {
        snapshot: latest,
        status: 'PARTIAL',
        capabilities: await this.getCapabilityRegistry(),
        partialErrors: ['Modo demostración: no se ha observado el dispositivo.'],
        changeCount: 0,
        captured: false,
      };
    },

    async captureIfStale(): Promise<CaptureResult> {
      // En demostración nunca se captura: no hay dispositivo que observar.
      return this.captureNow();
    },

    async getPreferences(): Promise<CapturePreferences> {
      return { ...preferences };
    },

    async setPreferences(values): Promise<boolean> {
      // Valen mientras dure la sesión; no se guardan en ningún sitio.
      Object.assign(preferences, values);
      return true;
    },

    async exportHistory(): Promise<string | null> {
      throw new CollectionError('unavailable', 'La demostración no tiene historial propio que exportar.');
    },

    async getAppIcons() {
      return {};
    },

    async deleteHistory() {
      // No hay historial propio que borrar: el escenario es de solo lectura. Devolver
      // `false` evita que la interfaz informe de un borrado que no ocurrió.
      return false;
    },

    async applyRetention() {
      return 0;
    },

    async setBackgroundCapture() {
      // No se simula haber programado un trabajo que no existe.
      return false;
    },

    async recentAttempts() {
      return [];
    },
  };
}

const MIN = 60_000;

function loop(endMs: number, minutes: number, apps: [string, number, number][]): DistractionLoop {
  const visits = apps.reduce((total, [, v]) => total + v, 0);
  return {
    start: new Date(endMs - minutes * MIN).toISOString(),
    end: new Date(endMs).toISOString(),
    hops: visits,
    returns: visits - apps.length,
    durationMillis: minutes * MIN,
    ongoing: false,
    apps: apps.map(([packageName, v, seconds]) => ({ packageName, visits: v, foregroundMillis: seconds * 1000 })),
  };
}

/** Bucles de la demo, relativos a `now` para que «hace un momento» siga siéndolo. */
export function demoLoops(now: number): DistractionLoop[] {
  return [
    loop(now - 4 * 60 * MIN, 6, [
      ['com.whatsapp', 4, 70],
      ['com.instagram.android', 3, 95],
      ['com.google.youtube', 2, 80],
    ]),
    loop(now - 2 * MIN, 5, [
      ['com.instagram.android', 5, 140],
      ['com.tiktok.app', 4, 110],
      ['com.whatsapp', 2, 25],
    ]),
  ];
}
