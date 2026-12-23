import React from 'react';
import { act, create, type ReactTestRenderer } from 'react-test-renderer';
import type { Snapshot } from '../src/platform/types';
import { headOf } from '../src/platform/validate';
import { replayFrames, sampleIndices, stepFrom } from '../src/ui/screens/replayFrames';
import { TimeMachineScreen } from '../src/ui/screens/TimeMachineScreen';
import { PrimaryButton, Txt } from '../src/ui/components';

const snapshot = (id: string, capturedAt: string): Snapshot => ({
  id, capturedAt, schemaVersion: '1', apps: [], observations: [],
  capabilities: { usageAccess: false, appStorageStats: false, packageVisibility: 'filtered' },
  device: { manufacturer: 'Samsung', model: 'A14', androidRelease: '15', sdkInt: 35,
    securityPatch: null, storage: null, memory: null, battery: null },
});
const mockFrames = [snapshot('a', '2026-11-18T12:00:00Z'), snapshot('b', '2026-11-19T12:00:00Z')];
const mockState = { heads: mockFrames.map(headOf), recent: mockFrames, sourceKind: 'native' };
const mockGetSnapshot = jest.fn(async (id: string) => mockFrames.find(s => s.id === id) ?? null);
const mockSource = { getSnapshot: mockGetSnapshot };
jest.mock('../src/state/AppStateProvider', () => ({
  useApp: () => ({ state: mockState, source: mockSource }),
}));
jest.mock('react-native-safe-area-context', () => ({ useSafeAreaInsets: () => ({ top: 0, left: 0, right: 0 }) }));

it('orders recorded mockFrames without mutating or filling gaps and excludes invalid timestamps', () => {
  const input = [mockFrames[1], snapshot('bad', 'invalid'), mockFrames[0]].map(headOf);
  expect(replayFrames(input).map(s => s.id)).toEqual(['a', 'b']);
  expect(input[0].id).toBe('b');
  expect(replayFrames([])).toEqual([]);
});

it('jumps by day across gaps and always lands on a recorded capture', () => {
  const at = (day: number, hour: number) => headOf(snapshot(`${day}-${hour}`, new Date(Date.UTC(2026, 0, day, hour)).toISOString()));
  const frames = [at(1, 0), at(1, 6), at(1, 12), at(2, 0), at(9, 0), at(9, 6)];
  expect(stepFrom(frames, 0, 'Captura', 1)).toBe(1);
  expect(stepFrom(frames, 0, 'Día', 1)).toBe(3);
  expect(stepFrom(frames, 3, 'Día', 1)).toBe(4);
  expect(stepFrom(frames, 0, 'Semana', 1)).toBe(4);
  expect(stepFrom(frames, 5, 'Semana', -1)).toBe(3);
  expect(stepFrom(frames, 5, 'Día', 1)).toBe(5);
});

it('keeps a brief spike when a year is reduced to the width of a phone', () => {
  const values: (number | null)[] = Array.from({ length: 1460 }, (_, i) => (i % 9 === 0 ? null : 50));
  values[733] = 900;
  const picked = sampleIndices(values, 160);
  expect(picked.length).toBeLessThanOrEqual(162);
  expect(picked).toContain(733);
  expect(picked.every(i => values[i] !== null)).toBe(true);
});

it('plays observed mockFrames, stops at the end and releases timers on unmount', async () => {
  jest.useFakeTimers();
  const intervals = jest.spyOn(globalThis, 'setInterval');
  const clear = jest.spyOn(globalThis, 'clearInterval');
  let tree!: ReactTestRenderer;
  act(() => { tree = create(<TimeMachineScreen onBack={() => {}} />); });
  const press = (label: string) => act(() => {
    tree.root.findAll(b => b.props.label === label && b.props.onPress)[0]!.props.onPress();
  });
  const displayedText = () => tree.root.findAllByType(Txt).map(node => [node.props.children].flat().join('')).join(' ');
  expect(displayedText()).toContain('Captura 1 de 2');
  press('Reproducir Replay');
  act(() => { jest.advanceTimersByTime(1400); });
  expect(displayedText()).toContain('Captura 2 de 2');
  expect(tree.root.findAllByType(PrimaryButton).some(b => b.props.label === 'Pausar Replay')).toBe(false);
  press('Reproducir Replay');
  expect(displayedText()).toContain('Captura 1 de 2');
  press('Pausar Replay');
  act(() => { jest.advanceTimersByTime(2800); });
  expect(displayedText()).toContain('Captura 1 de 2');
  press('Siguiente');
  press('Usar esta captura como inicio');
  expect(tree.root.findAllByType(PrimaryButton).find(b => b.props.label === 'Reproducir Replay')!.props.onPress).toBeUndefined();
  press('Restablecer rango completo');
  press('Siguiente');
  press('Anterior');
  // Las aplicaciones se piden solo de la captura en la que se detiene.
  mockGetSnapshot.mockClear();
  await act(async () => { jest.advanceTimersByTime(200); });
  expect(mockGetSnapshot).toHaveBeenCalledTimes(1);
  expect(mockGetSnapshot).toHaveBeenCalledWith('a');
  expect(displayedText()).toContain('Android 15 · parche no observable');
  act(() => tree.unmount());
  intervals.mock.results.forEach(result => expect(clear).toHaveBeenCalledWith(result.value));
  intervals.mockRestore(); clear.mockRestore();
  jest.runOnlyPendingTimers();
  jest.useRealTimers();
});
