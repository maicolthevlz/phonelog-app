import {
  buildAppDetail,
  buildAppRows,
  buildCompareModel,
  buildHomeModel,
  compareOptions,
  filterCounts,
  groupChanges,
  rowDeltaLabel,
  sortAppRows,
} from '../src/domain/derive';
import { daysBetween, formatBytesDelta, formatDuration } from '../src/domain/format';
import { DEMO_EVENTS, DEMO_SNAPSHOTS } from '../src/platform/fixtures';
import type { Capabilities } from '../src/platform/types';

/**
 * Estas pruebas son el contrato de la demostración: las cifras que ve el usuario se
 * derivan de los snapshots, no están escritas en las pantallas. Si una derivación se
 * rompe, aquí se ve antes de que nadie mire una pantalla.
 */

const [FIRST, , , , , , , , , , , , YESTERDAY, LATEST] = DEMO_SNAPSHOTS;
const CAPS: Capabilities = LATEST!.capabilities;
const eventById = (id: string) => DEMO_EVENTS.find(event => event.id === id)!;

describe('fixtures de demostración', () => {
  it('tiene 14 snapshots consecutivos y ninguno en el futuro', () => {
    expect(DEMO_SNAPSHOTS).toHaveLength(14);
    const now = Date.now() + 60000;
    for (const snapshot of DEMO_SNAPSHOTS) {
      expect(new Date(snapshot.capturedAt).getTime()).toBeLessThanOrEqual(now);
    }
    for (let index = 1; index < DEMO_SNAPSHOTS.length; index += 1) {
      expect(new Date(DEMO_SNAPSHOTS[index]!.capturedAt).getTime()).toBeGreaterThan(
        new Date(DEMO_SNAPSHOTS[index - 1]!.capturedAt).getTime(),
      );
    }
  });

  it('observa 87 apps ayer y 88 hoy (alta de Notion, baja por visibilidad)', () => {
    expect(YESTERDAY!.apps).toHaveLength(87);
    expect(LATEST!.apps).toHaveLength(88);
    expect(DEMO_SNAPSHOTS[9]!.apps).toHaveLength(87);
  });

  it('declara el origen y la confianza de cada cambio', () => {
    expect(DEMO_EVENTS).toHaveLength(10);
    for (const event of DEMO_EVENTS) {
      expect(event.source.length).toBeGreaterThan(0);
      expect(['alta', 'media', 'baja']).toContain(event.confidence);
      expect(event.meta.length).toBeGreaterThan(0);
    }
  });

  it('sitúa cada cambio en la bandeja que le corresponde por fecha', () => {
    for (const event of DEMO_EVENTS) {
      // La bandeja se cuenta en días de calendario, igual que en la app (y que en
      // `phonelog-core`): no es "horas transcurridas redondeadas".
      const days = daysBetween(event.at, LATEST!.capturedAt);
      if (days <= 0) {
        expect(event.bucket).toBe('HOY');
      } else if (days === 1) {
        expect(event.bucket).toBe('AYER');
      } else {
        expect(event.bucket).toBe('ESTA SEMANA');
      }
    }
  });

  it('deriva las cifras de cada cambio, sin literales', () => {
    expect(eventById('ev_youtube_usage').delta).toBe('+78%');
    expect(eventById('ev_spotify_storage').delta).toBe('+428 MB');
    expect(eventById('ev_spotify_storage').delta).not.toContain('+428 MB ');
    expect(eventById('ev_device_storage').delta).toBe('\u22124,6 GB');
    expect(eventById('ev_tiktok_storage').delta).toBe('+760 MB');
    expect(eventById('ev_app_removed').delta).toBe('87 apps');
  });
});

describe('buildHomeModel', () => {
  const model = buildHomeModel(DEMO_SNAPSHOTS, DEMO_EVENTS, CAPS)!;

  it('resume el último estado sin escribir cifras a mano', () => {
    expect(model.title).toBe('Hoy');
    expect(model.subtitle).toBe('4 cambios desde ayer');
    expect(model.freeBytes).toBe(Math.round(39.2 * 1024 ** 3));
    expect(formatBytesDelta(model.freeDelta)).toBe('\u22124,6 GB');
    expect(model.freeDeltaDays).toBe(7);
    expect(model.appsObserved).toBe(88);
    expect(model.appsDelta).toBe(1);
    expect(model.updatedRecently).toBe(3);
  });

  it('suma el uso del día y lo formatea como el prototipo', () => {
    expect(formatDuration(model.usageMillis)).toBe('5 h 03 min');
    expect(model.usageMillis).toBe(303 * 60000);
  });

  it('normaliza las barras y marca la última como actual', () => {
    expect(model.usageBars).toHaveLength(7);
    expect(model.usageBars[model.usageBars.length - 1]!.accent).toBe(true);
    expect(model.usageBars[model.usageBars.length - 1]!.height).toBe(100);
    expect(model.usageBars.filter(point => point.accent)).toHaveLength(1);
  });

  it('no muestra uso si falta el permiso', () => {
    const noPermission = buildHomeModel(DEMO_SNAPSHOTS, DEMO_EVENTS, {
      ...CAPS,
      usageAccess: false,
    })!;
    expect(noPermission.usageMillis).toBeNull();
    expect(noPermission.hasUsageAccess).toBe(false);
  });
});

describe('lista de apps', () => {
  const rows = buildAppRows(DEMO_SNAPSHOTS, DEMO_EVENTS);

  it('tiene una fila por app observada en el último snapshot', () => {
    expect(rows).toHaveLength(88);
  });

  it('mide el crecimiento de Spotify contra el snapshot anterior', () => {
    const spotify = rows.find(row => row.packageName === 'com.spotify.music')!;
    expect(spotify.storageDeltaBytes).toBe(428 * 1024 ** 2);
    expect(rowDeltaLabel(spotify)).toBe('+428 MB');
    expect(spotify.magnitude).toBe(3);
  });

  it('no inventa crecimiento en TikTok fuera de su ventana', () => {
    const tiktok = rows.find(row => row.packageName === 'com.tiktok.app')!;
    // La serie de TikTok ya no cambia en los dos últimos snapshots.
    expect(tiktok.storageDeltaBytes).toBeNull();
  });

  it('ordena por tamaño y por crecimiento', () => {
    const bySize = sortAppRows(rows, 'almacenamiento');
    expect(bySize[0]!.label).toBe('TikTok');
    const byGrowth = sortAppRows(rows, 'crecimiento');
    expect(byGrowth[0]!.packageName).toBe('com.spotify.music');
  });
});

describe('detalle de app', () => {
  it('excluye la anomalía de la banda "habitual"', () => {
    const detail = buildAppDetail(DEMO_SNAPSHOTS, DEMO_EVENTS, 'com.spotify.music', CAPS)!;
    const storage = detail.context.find(band => band.k === 'ALMACENAMIENTO')!;
    expect(storage.habitualLabel).toBe('480 MB – 718 MB');
    expect(storage.actualLabel).toBe('1,4 GB');
    expect(detail.now[0]!.v).toBe('1,4 GB');
  });

  it('usa el recorrido completo cuando el cambio no declara ventana', () => {
    const detail = buildAppDetail(DEMO_SNAPSHOTS, DEMO_EVENTS, 'com.google.youtube', CAPS)!;
    const usage = detail.context.find(band => band.k === 'USO DIARIO')!;
    expect(usage.habitualLabel).toBe('36 min – 58 min');
    expect(usage.actualLabel).toBe('1 h 43 min');
    expect(detail.now[1]!.v).toBe(formatDuration(405 * 60000));
  });

  it('ordena el historial de la app de más reciente a más antiguo', () => {
    const detail = buildAppDetail(DEMO_SNAPSHOTS, DEMO_EVENTS, 'com.spotify.music', CAPS)!;
    expect(detail.history).toHaveLength(2);
    expect(detail.history[0]!.delta).toBe('+428 MB');
    expect(detail.history[1]!.delta).toBe('8.9.62');
  });

  it('pinta la serie con los 14 puntos y acento en los dos últimos', () => {
    const detail = buildAppDetail(DEMO_SNAPSHOTS, DEMO_EVENTS, 'com.spotify.music', CAPS)!;
    expect(detail.series).toHaveLength(14);
    expect(detail.series.filter(point => point.accent)).toHaveLength(2);
    expect(detail.series[13]!.height).toBe(100);
  });
});

describe('pantalla de cambios', () => {
  it('reparte los cambios en tres bandejas y en las categorías de filtro', () => {
    const groups = groupChanges(DEMO_EVENTS, 'Todo');
    const labels = groups.map(group => group.label);
    expect(new Set(labels).size).toBe(labels.length);
    expect(groups.reduce((total, group) => total + group.changes.length, 0)).toBe(
      DEMO_EVENTS.length,
    );
    expect(filterCounts(DEMO_EVENTS)).toEqual({ Todo: 10, Apps: 5, Espacio: 3, Uso: 1 });
  });

  it('deja fuera del filtro lo que no es apps, espacio ni uso', () => {
    const usage = groupChanges(DEMO_EVENTS, 'Uso');
    expect(usage.flatMap(group => group.changes)).toHaveLength(1);
    expect(usage[0]!.changes[0]!.kind).toBe('APP_USAGE_CHANGED');
  });
});

describe('comparar dos momentos', () => {
  const model = buildCompareModel(YESTERDAY!, LATEST!, DEMO_EVENTS, CAPS);

  it('calcula los pares antes/ahora', () => {
    expect(model.pairs[0]!.from).toBe('43,8 GB');
    expect(model.pairs[0]!.to).toBe('39,2 GB');
    expect(model.pairs[0]!.delta).toBe('\u22124,6 GB');
    expect(model.pairs[1]!.delta).toBe('+1');
    expect(model.pairs[2]!.delta).toBe('1 h 21');
  });

  it('solo cuenta los cambios ocurridos entre ambos momentos', () => {
    expect(model.eventCount).toBe(4);
    expect(model.groups[0]!.summary).toBe('+1 instalada');
    expect(model.groups[1]!.summary).toBe('\u22124,6 GB libres');
    expect(model.groups[2]!.summary).toBe('1 h 21 de uso');
  });

  it('declara lo que no puede observar', () => {
    expect(model.unknowns.length).toBeGreaterThanOrEqual(2);
    expect(model.unknowns.join(' ')).toContain('CPU');
  });

  it('ofrece ayer, hace 2 días, hace 7 días y el punto de referencia', () => {
    const options = compareOptions(DEMO_SNAPSHOTS, null);
    expect(options.map(option => option.label)).toEqual([
      'Ayer',
      'Hace 2 días',
      'Hace 7 días',
      'Mi punto de referencia',
    ]);
    expect(options[options.length - 1]!.isMarker).toBe(true);
  });
});

describe('cobertura del historial', () => {
  it('empieza en el primer snapshot guardado', () => {
    expect(FIRST!.capturedAt).toBe(DEMO_SNAPSHOTS[0]!.capturedAt);
  });
});
