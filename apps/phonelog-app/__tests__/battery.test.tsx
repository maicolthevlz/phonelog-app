import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import { createDemoSource } from '../src/platform/demoSource';
import { DEMO_SNAPSHOTS } from '../src/platform/fixtures';
import { historyOf } from '../test-support/history';
import type { SnapshotSource } from '../src/platform/source';
import type { Snapshot } from '../src/platform/types';
import { AppStateProvider } from '../src/state/AppStateProvider';
import { useBatteryModel, type BatteryModel } from '../src/ui/model';

/**
 * Modelo de batería: lo que se puede afirmar del historial propio y lo que no.
 *
 * Las dos reglas que se miden aquí salieron de ver la pantalla en un teléfono real:
 * `cycleCount` llegaba como `0` desde un fabricante que no alimenta el contador (y la
 * pantalla lo enseñaba como «0 ciclos», que es una medición inventada), y la caída de
 * nivel no puede calcularse sobre tramos en los que el teléfono estuvo cargando.
 */

const flush = () => new Promise<void>(resolve => setTimeout(resolve, 0));

function snapshotAt(
  capturedAt: string,
  battery: { levelPercent: number; charging: boolean; cycleCount: number | null } | null,
): Snapshot {
  const base = DEMO_SNAPSHOTS[0]!;
  return {
    ...base,
    id: `snp_${capturedAt}`,
    capturedAt,
    device: { ...base.device, battery },
  };
}

function Probe({ onReady }: { onReady: (model: BatteryModel | null) => void }) {
  onReady(useBatteryModel('7 días'));
  return null;
}

async function modelOf(snapshots: Snapshot[]): Promise<BatteryModel | null> {
  const source: SnapshotSource = {
    ...createDemoSource(),
    kind: 'native',
    ...historyOf(() => snapshots),
    async listChanges() {
      return [];
    },
    async captureIfStale() {
      return {
        snapshot: null,
        status: 'COMPLETE',
        capabilities: { capabilities: [], degraded: false },
        partialErrors: [],
        changeCount: 0,
        captured: false,
      } as never;
    },
  };

  let latest: BatteryModel | null = null;
  await ReactTestRenderer.act(async () => {
    ReactTestRenderer.create(
      <AppStateProvider source={source}>
        <Probe onReady={model => (latest = model)} />
      </AppStateProvider>,
    );
  });
  await ReactTestRenderer.act(flush);
  return latest;
}

test('un contador de ciclos a cero se trata como no declarado', async () => {
  const model = await modelOf([
    snapshotAt('2026-11-19T09:00:00Z', { levelPercent: 80, charging: false, cycleCount: 0 }),
  ]);

  // Un teléfono que ya se ha cargado no tiene cero ciclos: ese cero es «no observable».
  expect(model?.cycleCount).toBeNull();
});

test('un contador de ciclos real se conserva', async () => {
  const model = await modelOf([
    snapshotAt('2026-11-19T09:00:00Z', { levelPercent: 80, charging: false, cycleCount: 142 }),
  ]);

  expect(model?.cycleCount).toBe(142);
});

test('la mayor caída ignora los tramos con carga conectada', async () => {
  const model = await modelOf([
    // Caída grande, pero cargando: no describe un consumo.
    snapshotAt('2026-11-19T06:00:00Z', { levelPercent: 90, charging: true, cycleCount: null }),
    snapshotAt('2026-11-19T08:00:00Z', { levelPercent: 40, charging: false, cycleCount: null }),
    // Caída menor, sin carga en ninguno de los dos extremos: esta sí cuenta.
    snapshotAt('2026-11-19T10:00:00Z', { levelPercent: 25, charging: false, cycleCount: null }),
  ]);

  expect(model?.largestDrop?.percent).toBe(15);
  expect(model?.largestDrop?.hours).toBe(2);
});

test('sin dos lecturas sin carga no se afirma ninguna caída', async () => {
  const model = await modelOf([
    snapshotAt('2026-11-19T06:00:00Z', { levelPercent: 90, charging: true, cycleCount: null }),
    snapshotAt('2026-11-19T08:00:00Z', { levelPercent: 40, charging: true, cycleCount: null }),
  ]);

  expect(model?.largestDrop).toBeNull();
});

test('las capturas sin batería observada no entran en la serie', async () => {
  const model = await modelOf([
    snapshotAt('2026-11-19T06:00:00Z', null),
    snapshotAt('2026-11-19T08:00:00Z', { levelPercent: 40, charging: false, cycleCount: null }),
  ]);

  expect(model?.readings).toHaveLength(1);
  expect(model?.series).toHaveLength(1);
});

test('con todas las capturas del mismo día la serie se rotula por hora', async () => {
  const model = await modelOf([
    snapshotAt('2026-11-19T06:00:00Z', { levelPercent: 90, charging: false, cycleCount: null }),
    snapshotAt('2026-11-19T08:00:00Z', { levelPercent: 70, charging: false, cycleCount: null }),
  ]);

  // Cuatro rótulos «19 nov» seguidos no dicen en qué orden van; la hora sí.
  expect(model?.series.map(point => point.label)).not.toContain('19 nov');
  expect(model?.series[0]!.label).toMatch(/\d/);
});
