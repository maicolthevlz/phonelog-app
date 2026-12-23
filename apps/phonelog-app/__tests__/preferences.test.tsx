import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import { createDemoSource } from '../src/platform/demoSource';
import { DEMO_SNAPSHOTS } from '../src/platform/fixtures';
import { historyOf } from '../test-support/history';
import type { SnapshotSource } from '../src/platform/source';
import type { CapturePreferences, CaptureResult } from '../src/platform/types';
import { AppStateProvider, useApp } from '../src/state/AppStateProvider';

/**
 * Observación al abrir y preferencias persistidas.
 *
 * Lo que se mide aquí es exactamente lo que faltaba en el dispositivo: abrir la app no
 * observaba nada (el historial dependía de que WorkManager se despertara) y lo que el
 * usuario ajustaba no sobrevivía al cierre del proceso.
 */

const flush = () => new Promise<void>(resolve => setTimeout(resolve, 0));

const DEFAULT_PREFERENCES: CapturePreferences = {
  backgroundEnabled: true,
  intervalHours: 6,
  retentionDays: 365,
  captureOnOpen: true,
  onboardingDone: true,
  themeMode: 'system',
  alertSecurity: false,
  alertStorage: false,
  alertChanges: false,
  alertMinHours: 24,
  loopAlerts: false,
};

function skipped(): CaptureResult {
  return {
    snapshot: null,
    status: 'SKIPPED' as CaptureResult['status'],
    capabilities: { capabilities: [], degraded: false } as unknown as CaptureResult['capabilities'],
    partialErrors: [],
    changeCount: 0,
    captured: false,
  };
}

/**
 * Fuente de prueba compuesta sobre el adaptador de demostración: añadir un método al
 * puerto no debe romper estas pruebas por un motivo ajeno a lo que miden.
 */
function makeSource(overrides: Partial<SnapshotSource> = {}) {
  const snapshot = DEMO_SNAPSHOTS[0]!;
  let stored: CapturePreferences = { ...DEFAULT_PREFERENCES };

  const captureIfStale = jest.fn(async (_minMinutes: number) => skipped());
  const setPreferences = jest.fn(async (values: Partial<CapturePreferences>) => {
    // El módulo nativo acota el intervalo igual que aquí: la prueba comprueba que el
    // cliente muestra lo guardado, no lo pedido.
    stored = { ...stored, ...values };
    if (values.intervalHours !== undefined) {
      stored.intervalHours = Math.min(24, Math.max(1, values.intervalHours));
    }
    return true;
  });

  const source: SnapshotSource = {
    ...createDemoSource(),
    kind: 'native',
    async getCapabilities() {
      return snapshot.capabilities;
    },
    ...historyOf(() => [snapshot]),
    async listChanges() {
      return [];
    },
    captureIfStale,
    async getPreferences() {
      return { ...stored };
    },
    setPreferences,
    ...overrides,
  };

  return { source, captureIfStale, setPreferences, read: () => stored };
}

/** Sonda: expone el contexto para poder afirmar sobre él desde la prueba. */
function Probe({ onReady }: { onReady: (value: ReturnType<typeof useApp>) => void }) {
  const value = useApp();
  onReady(value);
  return null;
}

async function mount(source: SnapshotSource) {
  let latest!: ReturnType<typeof useApp>;
  await ReactTestRenderer.act(async () => {
    ReactTestRenderer.create(
      <AppStateProvider source={source}>
        <Probe onReady={value => (latest = value)} />
      </AppStateProvider>,
    );
  });
  await ReactTestRenderer.act(flush);
  return () => latest;
}

test('abrir la app pide una captura si la última ya está vieja', async () => {
  const { source, captureIfStale } = makeSource();
  await mount(source);

  expect(captureIfStale).toHaveBeenCalledTimes(1);
  // El umbral se declara en el cliente; el nativo decide si captura de verdad.
  expect(captureIfStale.mock.calls[0]![0]).toBe(60);
});

test('un fallo al capturar al abrir no impide mostrar el historial existente', async () => {
  const captureIfStale = jest.fn(async () => {
    throw new Error('Android denegó la lectura');
  });
  const { source } = makeSource({ captureIfStale });
  const get = await mount(source);

  expect(get().state.status).toBe('ready');
  expect(get().state.heads).toHaveLength(1);
  expect(get().state.recent).toHaveLength(1);
  expect(get().captureError).toBe('Android denegó la lectura');
});

test('las preferencias se leen del dispositivo al arrancar', async () => {
  const { source } = makeSource();
  const get = await mount(source);

  expect(get().preferences).toEqual(DEFAULT_PREFERENCES);
});

test('guardar una preferencia la envía al dispositivo y relee lo que quedó guardado', async () => {
  const { source, setPreferences, read } = makeSource();
  const get = await mount(source);

  await ReactTestRenderer.act(async () => {
    await get().savePreferences({ intervalHours: 12 });
  });

  expect(setPreferences).toHaveBeenCalledWith({ intervalHours: 12 });
  expect(read().intervalHours).toBe(12);
  expect(get().preferences?.intervalHours).toBe(12);
});

test('el cliente muestra el valor acotado por el dispositivo, no el que pidió', async () => {
  const { source } = makeSource();
  const get = await mount(source);

  await ReactTestRenderer.act(async () => {
    await get().savePreferences({ intervalHours: 99 });
  });

  // 99 h no es un intervalo válido: el dispositivo lo acota a 24 y la pantalla lo refleja.
  expect(get().preferences?.intervalHours).toBe(24);
});

test('antes de aceptar la presentación no se lee nada del teléfono', async () => {
  const { source, captureIfStale, setPreferences } = makeSource();
  await setPreferences({ onboardingDone: false });
  const get = await mount(source);
  expect(get().state.status).toBe('ready');
  expect(captureIfStale).not.toHaveBeenCalled();

  await ReactTestRenderer.act(async () => {
    await get().savePreferences({ onboardingDone: true });
    get().reload();
  });
  await ReactTestRenderer.act(flush);
  expect(captureIfStale).toHaveBeenCalledTimes(1);
});

test('marcar el onboarding como visto se persiste en el dispositivo', async () => {
  const { source, setPreferences, read } = makeSource();
  await setPreferences({ onboardingDone: false });
  const get = await mount(source);

  expect(get().preferences?.onboardingDone).toBe(false);

  await ReactTestRenderer.act(async () => {
    await get().savePreferences({ onboardingDone: true });
  });

  expect(read().onboardingDone).toBe(true);
  expect(get().preferences?.onboardingDone).toBe(true);
});
