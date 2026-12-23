import type { ChangeEvent } from '../src/platform/types';
import { describeEvent } from '../src/ui/model';

/**
 * Cómo se redacta un cambio para el usuario.
 *
 * La regla que se mide aquí salió de ver el historial real del teléfono: Android no da
 * nombre visible a sus componentes internos, así que la etiqueta que llega es un
 * identificador (`com.google.android.federatedcompute`) o incluso el nombre de la clase
 * `Application`. Mostrarlo a secas hace pensar que el usuario instaló algo.
 */

function event(overrides: Partial<ChangeEvent>): ChangeEvent {
  return {
    id: 'evt_1',
    kind: 'APP_UPDATED',
    tag: 'APP_UPDATED',
    glyph: '',
    at: '2026-11-19T15:22:00Z',
    bucket: 'HOY',
    title: 'título',
    delta: '17',
    magnitude: 1,
    sub: null,
    note: null,
    confidence: 'alta',
    source: 'PackageManager',
    meta: [],
    packageName: 'com.example.app',
    ...overrides,
  } as ChangeEvent;
}

test('un nombre real no lleva ninguna marca', () => {
  const copy = describeEvent(event({ packageName: 'com.android.vending' }), 'Google Play Store');

  expect(copy.headline).toBe('Google Play Store');
  expect(copy.detail).toBe('Actualizada a v17');
});

test('un nombre de una sola palabra tampoco se marca', () => {
  // «WhatsApp» no tiene puntos: es un nombre, no un identificador.
  const copy = describeEvent(event({}), 'WhatsApp');

  expect(copy.detail).not.toContain('sin nombre');
});

test('una etiqueta con forma de paquete se marca como sin nombre visible', () => {
  const copy = describeEvent(
    event({ packageName: 'com.google.android.federatedcompute' }),
    'com.google.android.federatedcompute',
  );

  expect(copy.detail).toBe('Actualizada a v17 · sin nombre visible');
});

test('el nombre de la clase Application también se marca', () => {
  // El caso que la primera versión de la heurística no cazaba: la clase lleva el paquete
  // de prefijo, así que nunca es **igual** a `packageName`.
  const copy = describeEvent(
    event({ packageName: 'com.android.ondevicepersonalization.services' }),
    'com.android.ondevicepersonalization.services.OnDevicePersonalizationApplication',
  );

  expect(copy.detail).toBe('Actualizada a v17 · sin nombre visible');
});

test('una app nueva sin nombre visible se distingue de una con nombre, sin suponer su origen', () => {
  const interno = describeEvent(
    event({ kind: 'APP_INSTALLED', packageName: 'com.google.android.webview' }),
    'com.google.android.webview',
  );
  const propia = describeEvent(
    event({ kind: 'APP_INSTALLED', packageName: 'com.spotify.music' }),
    'Spotify',
  );

  expect(interno.detail).toBe('Nueva aplicación · sin nombre visible');
  expect(propia.detail).toBe('Nueva aplicación');
});

test('los cambios que no son de una app no se tocan', () => {
  const copy = describeEvent(
    event({ kind: 'DEVICE_STORAGE_CHANGED', delta: '+623 MB', packageName: null }),
  );

  expect(copy.headline).toBe('Espacio del dispositivo');
  expect(copy.detail).toBe('+623 MB libres');
});
