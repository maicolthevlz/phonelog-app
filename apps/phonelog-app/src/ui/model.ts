import { useMemo } from 'react';
import { categoryOf, type ChangeCategory } from '../domain/derive';
import { daysBetween, formatBytes, formatClock, formatShortDate } from '../domain/format';
import type { ChangeEvent, SnapshotHead } from '../platform/types';
import { useApp } from '../state/AppStateProvider';
import type { UiIconName } from './icons/UiIcon';
import type { Accent, Theme } from './theme';

/**
 * Modelos de pantalla de la identidad crema/coral.
 *
 * Toma los datos ya validados de `AppStateProvider` (los mismos que alimentan las
 * pantallas latón) y los adapta a lo que piden estas pantallas. No detecta cambios ni
 * recalcula reglas: eso es del motor Java, y el cliente solo presenta.
 */

const GB = 1024 ** 3;
const DAY_MS = 24 * 60 * 60_000;

// ── Selector de día ──────────────────────────────────────────────────────────

export interface DayOption {
  /** Índice del snapshot dentro de `snapshots`. */
  index: number;
  /** `Hoy`, `Ayer`, `Mar`… */
  label: string;
  /** `14 ago` */
  date: string;
  capturedAt: string;
}

const WEEKDAYS = ['Dom', 'Lun', 'Mar', 'Mié', 'Jue', 'Vie', 'Sáb'] as const;

/** `13 AGO` → `13 ago`, que es como lo rotula la referencia. */
function softDate(iso: string): string {
  const [day, month] = formatShortDate(iso).split(' ');
  return month ? `${day} ${month.toLowerCase()}` : formatShortDate(iso);
}

/** Día de calendario local, como clave estable (`2026-11-19`). */
function dayKey(iso: string): string {
  const when = new Date(iso);
  const month = String(when.getMonth() + 1).padStart(2, '0');
  const day = String(when.getDate()).padStart(2, '0');
  return `${when.getFullYear()}-${month}-${day}`;
}

/**
 * Índice de la última captura de cada día, del más reciente al más antiguo.
 *
 * Es por **día**, no por captura: con la observación al abrir y la periódica, un mismo día
 * reúne varias capturas, y antes cada una producía su propio botón «Hoy» en el selector.
 */
function lastIndexPerDay(snapshots: readonly SnapshotHead[]): number[] {
  const byDay = new Map<string, number>();
  snapshots.forEach((snapshot, index) => {
    // Se queda con el mayor índice de cada día, que es la captura más reciente del día.
    byDay.set(dayKey(snapshot.capturedAt), index);
  });
  return [...byDay.values()].sort((a, b) => b - a);
}

export function useDayOptions(count = 4): DayOption[] {
  const { state } = useApp();
  return useMemo(() => {
    const { heads: snapshots } = state;
    const latest = snapshots[snapshots.length - 1];
    if (!latest) {
      return [];
    }
    return lastIndexPerDay(snapshots)
      .slice(0, count)
      .map(index => {
        const snapshot = snapshots[index]!;
        const age = daysBetween(snapshot.capturedAt, latest.capturedAt);
        const label =
          age === 0 ? 'Hoy' : age === 1 ? 'Ayer' : WEEKDAYS[new Date(snapshot.capturedAt).getDay()]!;
        return {
          index,
          label,
          date: softDate(snapshot.capturedAt),
          capturedAt: snapshot.capturedAt,
        };
      });
  }, [state, count]);
}

// ── Resumen de estado ────────────────────────────────────────────────────────

export interface Overview {
  freeBytes: number | null;
  totalBytes: number | null;
  /** Variación frente a la referencia descrita por `comparedToLabel`. */
  freeDelta: number | null;
  appsObserved: number;
  appsDelta: number;
  usageMillis: number | null;
  /**
   * Desde cuándo cuenta `usageMillis`. Cada captura mide el tramo desde la anterior, no el día
   * entero, y esos tramos duran distinto: no se comparan entre sí.
   */
  usageLabel: string;
  observedAt: string | null;
  /**
   * Contra qué se compara, en palabras: `respecto a ayer`, `respecto al 15 nov`, o `null`
   * si no hay día anterior observado.
   *
   * La pantalla lo rotula tal cual en lugar de dar por hecho «ayer»: con dos capturas del
   * mismo día la referencia anterior podía ser de hacía veinte minutos, y llamar a eso
   * «ayer» era sencillamente falso.
   */
  comparedToLabel: string | null;
}

/**
 * Resumen de un día frente al **último día observado antes que él**.
 *
 * La referencia no es «la captura anterior de la lista»: con varias capturas por día eso
 * comparaba un momento con otro del mismo día. Se busca la última captura de un día de
 * calendario anterior, que es lo que el usuario entiende por «lo de antes».
 */
export function useOverview(dayIndex?: number): Overview | null {
  const { state } = useApp();
  return useMemo(() => {
    const { heads: snapshots } = state;
    const index = dayIndex ?? snapshots.length - 1;
    const current = snapshots[index];
    if (!current) {
      return null;
    }

    const currentDay = dayKey(current.capturedAt);
    let previous: SnapshotHead | null = null;
    for (let i = index - 1; i >= 0; i -= 1) {
      const candidate = snapshots[i]!;
      if (dayKey(candidate.capturedAt) !== currentDay) {
        previous = candidate;
        break;
      }
    }

    const freeBytes = current.storage?.freeBytes ?? null;
    const previousFree = previous?.storage?.freeBytes ?? null;
    const usageMillis = current.usageMillis;
    const before = snapshots[index - 1];
    const recent = before && Date.parse(current.capturedAt) - Date.parse(before.capturedAt) < DAY_MS;
    const usageLabel = !before
      ? 'uso, últimas 24 h'
      : recent
        ? `uso desde las ${formatClock(before.capturedAt)}`
        : `uso desde el ${softDate(before.capturedAt)}`;

    let comparedToLabel: string | null = null;
    if (previous) {
      const age = daysBetween(previous.capturedAt, current.capturedAt);
      comparedToLabel =
        age === 1 ? 'respecto a ayer' : `respecto al ${softDate(previous.capturedAt)}`;
    }

    return {
      freeBytes,
      totalBytes: current.storage?.totalBytes ?? null,
      freeDelta: freeBytes !== null && previousFree !== null ? freeBytes - previousFree : null,
      appsObserved: current.appCount,
      appsDelta: previous ? current.appCount - previous.appCount : 0,
      usageMillis,
      usageLabel,
      observedAt: current.capturedAt,
      comparedToLabel,
    };
  }, [state, dayIndex]);
}

// ── Sucesos ──────────────────────────────────────────────────────────────────

/** Cómo se dibuja un suceso: con la marca de su app o con un glifo de interfaz. */
export interface EventVisual {
  packageName: string | null;
  glyph: UiIconName | null;
  category: ChangeCategory;
}

export function eventVisual(event: ChangeEvent): EventVisual {
  const category = categoryOf(event);
  if (event.packageName) {
    return { packageName: event.packageName, glyph: null, category };
  }
  const glyph: UiIconName =
    category === 'Espacio' ? 'storage' : category === 'Uso' ? 'clock' : 'shieldCheck';
  return { packageName: null, glyph, category };
}

/**
 * Capacidad nominal, sin decimal: `128,0 GB` → `128 GB`.
 * `formatBytes` siempre da un decimal en GB, y está cubierto por pruebas; el ajuste es
 * de presentación y vive aquí.
 */
export function formatCapacity(bytes: number | null): string {
  return formatBytes(bytes).replace(',0 ', ' ');
}

/** Etiquetas visibles por paquete, tomadas de la última captura. */
export function useAppLabels(): Map<string, string> {
  const { state } = useApp();
  return useMemo(() => {
    const latest = state.recent[state.recent.length - 1];
    return new Map((latest?.apps ?? []).map(app => [app.packageName, app.label]));
  }, [state.recent]);
}

export interface EventCopy {
  /** Titular: el nombre de la app cuando el cambio es de una app. */
  headline: string;
  /** Qué cambió, en una línea. */
  detail: string;
}

/**
 * Parte el suceso en titular y detalle, que es como lo presenta la referencia
 * («Instagram» / «Actualizada a v374.0») en lugar de una frase larga truncada.
 *
 * El texto sale del propio suceso: no se inventa nada que el motor no haya declarado.
 */
export function describeEvent(event: ChangeEvent, label?: string): EventCopy {
  const name = label ?? event.title;

  /**
   * Cuando Android no da nombre visible, la etiqueta que llega **tiene forma de
   * identificador**, no de nombre: `com.google.android.federatedcompute`, o incluso el
   * nombre de la clase `…services.OnDevicePersonalizationApplication`.
   *
   * Suele pasar con componentes internos, pero también con una app instalada a mano: se dice
   * solo lo observable —que no tiene nombre visible— y no de dónde salió.
   *
   * La prueba es la forma del texto y no la igualdad con `packageName`, porque la clase
   * `Application` lleva el paquete de prefijo pero no coincide con él. Un nombre real
   * nunca encaja: «Google Play Store» tiene espacios y «WhatsApp» no tiene puntos.
   */
  const unnamed = !name.includes(' ') && (name.match(/\./g)?.length ?? 0) >= 2;
  const note = (text: string) => (unnamed ? `${text} · sin nombre visible` : text);

  switch (event.kind) {
    case 'APP_UPDATED':
      return {
        headline: name,
        detail: note(event.delta ? `Actualizada a v${event.delta}` : 'Actualizada'),
      };
    case 'APP_INSTALLED':
      return { headline: name, detail: note('Nueva aplicación') };
    case 'APP_REMOVED':
      return { headline: name, detail: note('Dejó de observarse') };
    case 'APP_STORAGE_CHANGED':
      return { headline: name, detail: note(event.delta || 'Cambió de tamaño') };
    case 'APP_USAGE_CHANGED':
      return {
        headline: name,
        detail: event.delta ? `Uso ${event.delta} sobre lo habitual` : 'Uso fuera de lo habitual',
      };
    case 'DEVICE_STORAGE_CHANGED':
      return { headline: 'Espacio del dispositivo', detail: `${event.delta} libres` };
    case 'USAGE_PERMISSION_CHANGED':
    default:
      return { headline: event.title, detail: event.delta || event.sub || '' };
  }
}

/** Acento de color del nodo y de la pastilla, por categoría. */
export function categoryAccent(category: ChangeCategory, theme: Theme): Accent {
  switch (category) {
    case 'Espacio':
      return theme.green;
    case 'Uso':
      return theme.blue;
    case 'Observación':
      return theme.grey;
    case 'Apps':
    default:
      return theme.coralAccent;
  }
}

/** Sucesos observados el día del snapshot indicado, del más reciente al más antiguo. */
export function useDayEvents(dayIndex?: number): ChangeEvent[] {
  const { state } = useApp();
  return useMemo(() => {
    const { heads: snapshots, changes } = state;
    const index = dayIndex ?? snapshots.length - 1;
    const day = snapshots[index];
    if (!day) {
      return [];
    }
    return changes
      .filter(event => daysBetween(event.at, day.capturedAt) === 0)
      .sort((a, b) => new Date(b.at).getTime() - new Date(a.at).getTime());
  }, [state, dayIndex]);
}

// ── Historial agrupado por día ───────────────────────────────────────────────

export type HistoryFilter = 'Todos' | 'Apps' | 'Espacio' | 'Uso';

export interface HistoryGroup {
  /** `Hoy · 14 de agosto` */
  title: string;
  events: ChangeEvent[];
}

const MONTHS_LONG = [
  'enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio',
  'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre',
] as const;

export function useHistoryGroups(filter: HistoryFilter): HistoryGroup[] {
  const { state } = useApp();
  return useMemo(() => {
    const { heads: snapshots, changes } = state;
    const latest = snapshots[snapshots.length - 1];
    if (!latest) {
      return [];
    }

    const selected =
      filter === 'Todos' ? changes : changes.filter(event => categoryOf(event) === filter);

    const byDay = new Map<number, ChangeEvent[]>();
    for (const event of selected) {
      const age = daysBetween(event.at, latest.capturedAt);
      const bucket = byDay.get(age);
      if (bucket) {
        bucket.push(event);
      } else {
        byDay.set(age, [event]);
      }
    }

    return [...byDay.entries()]
      .sort((a, b) => a[0] - b[0])
      .map(([age, events]) => {
        const when = new Date(events[0]!.at);
        const long = `${when.getDate()} de ${MONTHS_LONG[when.getMonth()]}`;
        const prefix = age === 0 ? 'Hoy' : age === 1 ? 'Ayer' : WEEKDAYS[when.getDay()]!;
        return {
          title: `${prefix} · ${long}`,
          events: events.sort((a, b) => new Date(b.at).getTime() - new Date(a.at).getTime()),
        };
      });
  }, [state, filter]);
}

// ── Espacio ──────────────────────────────────────────────────────────────────

export type SpacePeriod = '7 días' | '30 días' | '3 meses';

export const SPACE_PERIODS: readonly SpacePeriod[] = ['7 días', '30 días', '3 meses'];

export interface SpaceModel {
  freeBytes: number | null;
  totalBytes: number | null;
  /** Suma del tamaño de las apps que Android dejó medir. */
  appsBytes: number;
  /**
   * Espacio ocupado que **no** se puede atribuir app por app.
   *
   * Es una sola cifra a propósito. Antes se partía en «Sistema» y «Otros» multiplicando
   * por 0,69, un reparto que no sale de ninguna medición: Android no entrega ese desglose
   * a una app de terceros. Dos cifras inventadas con aspecto de dato son peores que una
   * cifra honesta.
   */
  unaccountedBytes: number;
  /** `true` si el tamaño por app no es observable (sin acceso de uso). */
  appsUnmeasured: boolean;
  series: Array<{ label: string; value: number }>;
  /** Días que realmente cubre la serie, que puede ser menos que el periodo pedido. */
  coveredDays: number;
}

function periodDays(period: SpacePeriod): number {
  switch (period) {
    case '30 días':
      return 30;
    case '3 meses':
      return 90;
    case '7 días':
    default:
      return 7;
  }
}

/**
 * Las capturas de los últimos N **días**, contados desde la más reciente.
 *
 * Antes se tomaban las últimas N capturas: con cuatro al día, «7 días» enseñaba menos de
 * dos. El periodo es tiempo, no cantidad de lecturas.
 */
export function withinPeriod(
  snapshots: readonly SnapshotHead[],
  period: SpacePeriod,
): SnapshotHead[] {
  const latest = snapshots[snapshots.length - 1];
  if (!latest) {
    return [];
  }
  const from = new Date(latest.capturedAt).getTime() - periodDays(period) * 86_400_000;
  return snapshots.filter(snapshot => new Date(snapshot.capturedAt).getTime() > from);
}

/** Para dibujar: una lectura por día, la última, cuando la serie abarca varios. */
function thin(snapshots: SnapshotHead[], perDay: boolean): SnapshotHead[] {
  return perDay
    ? [...new Map(snapshots.map(s => [dayKey(s.capturedAt), s] as const)).values()]
    : snapshots;
}

export function useSpaceModel(period: SpacePeriod): SpaceModel | null {
  const { state } = useApp();
  return useMemo(() => {
    const { heads: snapshots } = state;
    const latest = snapshots[snapshots.length - 1];
    if (!latest?.storage) {
      return null;
    }

    const { totalBytes, freeBytes } = latest.storage;
    const apps = state.recent[state.recent.length - 1]?.apps ?? [];
    const measured = apps.filter(app => app.storageBytes !== null);
    const appsBytes = measured.reduce((sum, app) => sum + (app.storageBytes ?? 0), 0);
    // El resto del espacio ocupado no es observable app por app, y se queda como **una**
    // cifra no atribuible: Android no dice qué parte es del sistema y qué parte son
    // fotos, descargas o caché compartida.
    const used = Math.max(0, totalBytes - freeBytes);
    const unaccountedBytes = Math.max(0, used - appsBytes);

    const window = withinPeriod(snapshots, period);
    const days = new Set(window.map(snapshot => dayKey(snapshot.capturedAt)));
    // Con varios días, la última lectura de cada uno; dentro de un solo día, todas.
    const observed = thin(window.filter(snapshot => snapshot.storage !== null), days.size > 1);
    // Mismo criterio que en batería: con todas las capturas del mismo día, la fecha
    // repetida no ordena nada y la hora sí.
    const sameDay =
      observed.length > 0 &&
      observed.every(
        snapshot => dayKey(snapshot.capturedAt) === dayKey(observed[0]!.capturedAt),
      );
    const series = observed.map(snapshot => ({
      label: sameDay ? formatClock(snapshot.capturedAt) : softDate(snapshot.capturedAt),
      value: snapshot.storage!.freeBytes / GB,
    }));

    return {
      freeBytes,
      totalBytes,
      appsBytes,
      unaccountedBytes,
      appsUnmeasured: measured.length === 0,
      series,
      coveredDays: days.size,
    };
  }, [state, period]);
}

// ── Batería ──────────────────────────────────────────────────────────────────

export interface BatteryReading {
  capturedAt: string;
  levelPercent: number;
  charging: boolean;
}

export interface BatteryModel {
  levelPercent: number | null;
  charging: boolean;
  /**
   * Ciclos de carga. Solo existe desde API 34 y **no todos los fabricantes lo exponen**:
   * `null` significa «este teléfono no lo declara», nunca cero.
   */
  cycleCount: number | null;
  observedAt: string | null;
  /** Lecturas con nivel observado, de la más antigua a la más reciente. */
  readings: BatteryReading[];
  series: Array<{ label: string; value: number }>;
  /** Capturas en las que el teléfono estaba cargando. */
  chargingCount: number;
  /**
   * Mayor caída de nivel entre dos capturas consecutivas sin carga de por medio, con las
   * horas que separaron esas capturas. `null` si no hay dos lecturas comparables.
   *
   * No es «consumo por hora» del sistema: es lo que PHONELOG vio entre dos capturas
   * suyas. La diferencia importa y la pantalla la declara.
   */
  largestDrop: { percent: number; hours: number; at: string } | null;
}

/**
 * Lo que Android deja saber de la batería, y nada más.
 *
 * Android **no da histórico de batería a las apps de terceros**: `BatteryManager` dice
 * cómo está ahora, no cómo estuvo. Por eso la evolución que se ve aquí es exactamente la
 * que PHONELOG registró en sus propias capturas, con los huecos que eso implique.
 */
export function useBatteryModel(period: SpacePeriod): BatteryModel | null {
  const { state } = useApp();
  return useMemo(() => {
    const { heads: snapshots } = state;
    const latest = snapshots[snapshots.length - 1];
    if (!latest) {
      return null;
    }

    const toReading = (snapshot: SnapshotHead): BatteryReading => ({
      capturedAt: snapshot.capturedAt,
      levelPercent: snapshot.battery!.levelPercent,
      charging: snapshot.battery!.charging,
    });
    const observed = withinPeriod(snapshots, period).filter(s => s.battery !== null);
    const readings = observed.map(toReading);

    let largestDrop: BatteryModel['largestDrop'] = null;
    for (let i = 1; i < readings.length; i += 1) {
      const before = readings[i - 1]!;
      const after = readings[i]!;
      // Si en alguno de los dos extremos estaba cargando, la diferencia no describe un
      // consumo: describe una carga a medias.
      if (before.charging || after.charging) {
        continue;
      }
      const drop = before.levelPercent - after.levelPercent;
      if (drop <= 0) {
        continue;
      }
      const hours =
        (new Date(after.capturedAt).getTime() - new Date(before.capturedAt).getTime()) / 3_600_000;
      if (largestDrop === null || drop > largestDrop.percent) {
        largestDrop = { percent: drop, hours, at: after.capturedAt };
      }
    }

    // Cuando todo el periodo cae en un día, la fecha repetida no informa de nada: cuatro
    // rótulos «19 nov» seguidos no dicen en qué orden van. Entonces se rotula la hora.
    const sameDay =
      readings.length > 0 &&
      readings.every(reading => dayKey(reading.capturedAt) === dayKey(readings[0]!.capturedAt));

    return {
      levelPercent: latest.battery?.levelPercent ?? null,
      charging: latest.battery?.charging ?? false,
      // Un cero aquí es «el fabricante no lo declara», no «cero ciclos»: el probe ya lo
      // filtra, y esto cubre las capturas guardadas antes de esa corrección.
      cycleCount: latest.battery?.cycleCount || null,
      observedAt: latest.capturedAt,
      readings,
      series: thin(observed, !sameDay && period !== '7 días').map(toReading).map(reading => ({
        label: sameDay ? formatClock(reading.capturedAt) : softDate(reading.capturedAt),
        value: reading.levelPercent,
      })),
      chargingCount: readings.filter(reading => reading.charging).length,
      largestDrop,
    };
  }, [state, period]);
}

// ── Comparación «¿Qué cambió?» ───────────────────────────────────────────────

export interface ComparisonRow {
  label: string;
  from: string;
  to: string;
  delta: string;
  /** `true` si la variación empeora (menos espacio libre, más uso). */
  negative: boolean;
  glyph: UiIconName;
  accentOf: (theme: Theme) => Accent;
}

/** Capturas disponibles como extremos de la comparación, de la más antigua a la actual. */
export function useComparableSnapshots(): SnapshotHead[] {
  const { state } = useApp();
  return state.heads;
}
