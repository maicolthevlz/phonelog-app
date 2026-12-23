import React from 'react';
import ReactTestRenderer from 'react-test-renderer';
import { createDemoSource } from '../src/platform/demoSource';
import { DEMO_SNAPSHOTS } from '../src/platform/fixtures';
import { historyOf } from '../test-support/history';
import type { SnapshotSource } from '../src/platform/source';
import { HomeScreen } from '../src/screens/HomeScreen';
import { AppStateProvider } from '../src/state/AppStateProvider';

/**
 * El primer arranque nativo no tiene snapshots. La Home debe explicarlo y ofrecer la
 * captura; después de capturar, el estado se refresca sin reiniciar la app.
 *
 * `EnterView` se sustituye por su hijo directo: la animación de entrada no aporta nada
 * a esta prueba y mantiene timers vivos en Jest.
 */

jest.mock('../src/components/EnterView', () => ({
  EnterView: ({ children }: { children: React.ReactNode }) => children,
}));

/**
 * Fuente de prueba: parte del adaptador de demostración y sustituye solo lo que esta
 * prueba necesita observar.
 *
 * Se compone en lugar de escribir el objeto entero a mano para que añadir un método al
 * puerto no rompa esta prueba por una razón que no tiene nada que ver con lo que mide.
 */
function makeSource(): { source: SnapshotSource; capture: jest.Mock } {
  const snapshot = DEMO_SNAPSHOTS[0]!;
  let captured = false;
  const capture = jest.fn(async () => {
    captured = true;
    return snapshot;
  });

  const source: SnapshotSource = {
    ...createDemoSource(),
    kind: 'native',
    async getCapabilities() {
      return snapshot.capabilities;
    },
    ...historyOf(() => (captured ? [snapshot] : [])),
    async listChanges() {
      return [];
    },
    capture,
  };

  return { source, capture };
}

const flush = () => new Promise<void>(resolve => setTimeout(resolve, 0));

test('sin snapshots ofrece la primera captura y refresca el estado', async () => {
  const { source, capture } = makeSource();
  let tree!: ReactTestRenderer.ReactTestRenderer;

  ReactTestRenderer.act(() => {
    tree = ReactTestRenderer.create(
      <AppStateProvider source={source}>
        <HomeScreen />
      </AppStateProvider>,
    );
  });
  await ReactTestRenderer.act(flush);

  expect(JSON.stringify(tree.toJSON())).toContain('Todavía no hay observaciones');

  const button = tree.root.findByProps({ testID: 'capture-first' });
  await ReactTestRenderer.act(async () => {
    button.props.onPress();
    await flush();
    await flush();
  });

  expect(capture).toHaveBeenCalledTimes(1);
  const after = JSON.stringify(tree.toJSON());
  expect(after).not.toContain('Todavía no hay observaciones');
  expect(after).toContain('LIBRES');
  // 20 s y no los 5 s por defecto: esta prueba monta el árbol entero dos veces y espera
  // dos ciclos asíncronos. Tarda ~2,5 s en una máquina ociosa, pero se pasa del límite
  // por defecto cuando hay una compilación compitiendo por la CPU, y entonces falla por
  // el reloj y no por una regresión.
}, 20000);
