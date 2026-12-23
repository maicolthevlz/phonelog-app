import { NativeModules, TurboModuleRegistry } from 'react-native';
import { createDemoSource } from './demoSource';
import { expansionSource, wasCancelled } from './expansionSource';
import { CollectionError } from './source';
import type { ChangeQuery, SnapshotSource } from './source';
import type {
  CapabilityRegistry,
  CaptureAttempt,
  CapturePreferences,
  CaptureResult,
  ComparisonResult,
  DistractionLoop,
  Insight,
  TimelinePage,
  TimelineQuery,
} from './types';
import {
  parseAppHistory,
  parseCapabilities,
  parseChanges,
  parseHeads,
  parseLoops,
  parseSnapshot,
  parseSnapshots,
} from './validate';

/**
 * Adaptador nativo: habla con el módulo Kotlin `PhoneLogCollector`.
 *
 * Contrato nativo (Kotlin, ver `docs/architecture/ANDROID-DATA-SOURCES.md`):
 *   getCapabilities()            → { usageAccess, appStorageStats, packageVisibility }
 *   listSnapshots()              → Snapshot[]
 *   listChanges(fromId, toId)    → ChangeEvent[]   (calculado por phonelog-core)
 *   capture()                    → Snapshot
 *
 * Si el módulo no existe (tests, desarrollo JS, build sin la capa nativa), la app
 * **degrada a demostración** en lugar de fallar (ADR-0005).
 */

const MODULE_NAME = 'PhoneLogCollector';

interface NativeCollector {
  getCapabilities(): Promise<unknown>;
  listSnapshots(): Promise<unknown>;
  listSnapshotSummaries(): Promise<unknown>;
  listRecentSnapshots(limit: number): Promise<unknown>;
  getSnapshot(id: string): Promise<unknown>;
  getAppHistory(packageName: string, limit: number): Promise<unknown>;
  listRecentChanges(limit: number): Promise<unknown>;
  /** Rango ISO-8601; `null` en ambos extremos devuelve todo el historial de cambios. */
  listChanges(fromIso: string | null, toIso: string | null): Promise<unknown>;
  capture(): Promise<unknown>;
  captureIfStale(minMinutes: number): Promise<unknown>;
  getPreferences(): Promise<unknown>;
  setPreferences(values: Record<string, unknown>): Promise<unknown>;
  openUsageAccessSettings(): Promise<unknown>;
  /** Ausentes en APK anteriores al aviso de bucles. */
  areNotificationsEnabled?(): Promise<unknown>;
  openNotificationSettings?(): Promise<unknown>;
  getTimeline(
    category: string | null,
    search: string | null,
    offset: number,
    limit: number,
  ): Promise<unknown>;
  getInsights(): Promise<unknown>;
  /** Ausente en APK anteriores al detector de bucles. */
  listDistractionLoops?(fromIso: string | null, toIso: string | null): Promise<unknown>;
  compareRange(fromIso: string, toIso: string): Promise<unknown>;
  getAppIcons(packageNames: string[]): Promise<unknown>;
  deleteHistory(): Promise<unknown>;
  applyRetention(days: number): Promise<unknown>;
  setBackgroundCapture(enabled: boolean, intervalHours: number): Promise<unknown>;
  recentAttempts(): Promise<unknown>;
}

function lookupNativeCollector(): NativeCollector | null {
  // `get()` exige que el genérico cumpla `TurboModule`; el contrato del colector
  // es propio, así que la comprobación se hace con una aserción explícita.
  const registered = TurboModuleRegistry.get(MODULE_NAME) as NativeCollector | null;
  if (registered) {
    return registered;
  }
  const legacy = (NativeModules as unknown as Record<string, unknown>)[MODULE_NAME];
  return (legacy as NativeCollector | undefined) ?? null;
}

export function isNativeCollectorAvailable(): boolean {
  return lookupNativeCollector() !== null;
}

export class PermissionRequiredError extends CollectionError {
  constructor(message: string) {
    super('permission', message);
    this.name = 'PermissionRequiredError';
  }
}

export function createNativeSource(): SnapshotSource {
  const collector = lookupNativeCollector();
  if (!collector) {
    throw new CollectionError(
      'unavailable',
      'el módulo nativo PhoneLogCollector no está en este build',
    );
  }

  return {
    kind: 'native',

    async getCapabilities() {
      try {
        return parseCapabilities(await collector.getCapabilities());
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async listSnapshots() {
      try {
        return parseSnapshots(await collector.listSnapshots());
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async listHeads() {
      try {
        return parseHeads(await collector.listSnapshotSummaries());
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async listRecentSnapshots(limit: number) {
      try {
        return parseSnapshots(await collector.listRecentSnapshots(limit));
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async getSnapshot(id: string) {
      try {
        const raw = await collector.getSnapshot(id);
        return raw ? parseSnapshot(raw) : null;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async getAppHistory(packageName: string, limit = 1_000) {
      try {
        return parseAppHistory(await collector.getAppHistory(packageName, limit));
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async listRecentChanges(limit: number) {
      try {
        return parseChanges(await collector.listRecentChanges(limit));
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async listChanges(query?: ChangeQuery) {
      try {
        return parseChanges(
          await collector.listChanges(query?.fromIso ?? null, query?.toIso ?? null),
        );
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async capture() {
      try {
        // El puente devuelve el resultado completo de la captura (estado y errores
        // parciales incluidos); este método del puerto solo necesita el snapshot.
        const result = (await collector.capture()) as { snapshot?: unknown };
        return parseSnapshot(result?.snapshot ?? result);
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async openUsageAccessSettings() {
      try {
        return Boolean(await collector.openUsageAccessSettings());
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async areNotificationsEnabled() {
      if (!collector.areNotificationsEnabled) {
        return false;
      }
      try {
        return (await collector.areNotificationsEnabled()) === true;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async openNotificationSettings() {
      if (!collector.openNotificationSettings) {
        return false;
      }
      try {
        return Boolean(await collector.openNotificationSettings());
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    // ── Motores del núcleo ─────────────────────────────────────────────────
    //
    // Nada se calcula aquí. Cada método invoca su motor en `phonelog-core` a través del
    // puente y devuelve el resultado ya estructurado. Las aserciones de tipo son la
    // frontera declarada del contrato: lo que cruza el puente es JSON sin tipar, y el
    // espejo de tipos vive en `types.ts` (ver nota de deriva de contrato en el roadmap).

    async getCapabilityRegistry(): Promise<CapabilityRegistry> {
      try {
        return (await collector.getCapabilities()) as CapabilityRegistry;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async getTimeline(query?: TimelineQuery): Promise<TimelinePage> {
      try {
        return (await collector.getTimeline(
          query?.category ?? null,
          query?.search ?? null,
          query?.offset ?? 0,
          query?.limit ?? 50,
        )) as TimelinePage;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async getInsights(): Promise<Insight[]> {
      try {
        const raw = await collector.getInsights();
        return Array.isArray(raw) ? (raw as Insight[]) : [];
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async listDistractionLoops(fromIso?: string, toIso?: string): Promise<DistractionLoop[]> {
      if (typeof collector.listDistractionLoops !== 'function') {
        return [];
      }
      try {
        return parseLoops(await collector.listDistractionLoops(fromIso ?? null, toIso ?? null));
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async compareRange(fromIso: string, toIso: string): Promise<ComparisonResult> {
      try {
        return (await collector.compareRange(fromIso, toIso)) as ComparisonResult;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async captureNow(): Promise<CaptureResult> {
      try {
        return (await collector.capture()) as CaptureResult;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async captureIfStale(minMinutes: number): Promise<CaptureResult> {
      try {
        return (await collector.captureIfStale(minMinutes)) as CaptureResult;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async getPreferences(): Promise<CapturePreferences> {
      try {
        const stored = (await collector.getPreferences()) as Partial<CapturePreferences>;
        // Un APK anterior al aviso de bucles no manda el campo: se lee como apagado.
        return { ...stored, loopAlerts: stored.loopAlerts === true } as CapturePreferences;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async setPreferences(values: Partial<CapturePreferences>): Promise<boolean> {
      try {
        return Boolean(await collector.setPreferences(values));
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async exportHistory(kind): Promise<string | null> {
      const result = await expansionSource.saveExport(kind);
      return wasCancelled(result) ? null : result.message;
    },

    async getAppIcons(packageNames): Promise<Record<string, string>> {
      return (await collector.getAppIcons(packageNames)) as Record<string, string>;
    },

    async deleteHistory(): Promise<boolean> {
      try {
        return Boolean(await collector.deleteHistory());
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async applyRetention(days: number): Promise<number> {
      try {
        return Number(await collector.applyRetention(days)) || 0;
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async setBackgroundCapture(enabled: boolean, intervalHours: number): Promise<boolean> {
      try {
        return Boolean(await collector.setBackgroundCapture(enabled, intervalHours));
      } catch (error) {
        throw toCollectionError(error);
      }
    },

    async recentAttempts(): Promise<CaptureAttempt[]> {
      try {
        const raw = await collector.recentAttempts();
        return Array.isArray(raw) ? (raw as CaptureAttempt[]) : [];
      } catch (error) {
        throw toCollectionError(error);
      }
    },
  };
}

/**
 * Elige la mejor fuente disponible: nativa si existe, demostración si no.
 * Nunca lanza: la app siempre puede arrancar.
 */
export function resolveSource(): SnapshotSource {
  return isNativeCollectorAvailable() ? createNativeSource() : createDemoSource();
}

function toCollectionError(error: unknown): CollectionError {
  if (error instanceof CollectionError) {
    return error;
  }
  const message = error instanceof Error ? error.message : String(error);
  if (/permission|securityexception|appops/i.test(message)) {
    return new PermissionRequiredError(
      'Android denegó la lectura. Concede Acceso de uso en Ajustes para ampliar el historial.',
    );
  }
  return new CollectionError('platform', message);
}
