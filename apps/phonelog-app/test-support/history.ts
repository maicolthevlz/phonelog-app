import type { SnapshotSource } from '../src/platform/source';
import type { ChangeEvent, Snapshot } from '../src/platform/types';
import { headOf } from '../src/platform/validate';

type HistorySource = Pick<
  SnapshotSource,
  'listHeads' | 'listRecentSnapshots' | 'getSnapshot' | 'listSnapshots' | 'listRecentChanges'
>;

/**
 * Un historial simulado para las pruebas del cliente.
 *
 * `listSnapshots()` **lanza** a propósito: cualquier pantalla que vuelva a pedir el
 * historial completo con todas sus aplicaciones hace fallar la suite.
 */
export function historyOf(
  snapshots: () => Snapshot[],
  changes: () => ChangeEvent[] = () => [],
): HistorySource {
  return {
    listHeads: async () => snapshots().map(headOf),
    listRecentSnapshots: async limit => snapshots().slice(-limit),
    getSnapshot: async id => snapshots().find(snapshot => snapshot.id === id) ?? null,
    listRecentChanges: async limit => changes().slice(0, limit),
    listSnapshots: async () => {
      throw new Error('la interfaz no debe cargar el historial completo');
    },
  };
}
