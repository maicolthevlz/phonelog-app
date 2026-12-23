import type { SnapshotHead } from '../../platform/types';

/** Ordena las capturas observadas, sin fabricar estados entre una y otra. */
export function replayFrames(heads: readonly SnapshotHead[]): SnapshotHead[] {
  return heads
    .map(head => ({ head, at: Date.parse(head.capturedAt) }))
    .filter(entry => Number.isFinite(entry.at))
    .sort((a, b) => a.at - b.at || a.head.id.localeCompare(b.head.id))
    .map(entry => entry.head);
}

export type ReplayStep = 'Captura' | 'Día' | 'Semana';
export const REPLAY_STEPS: readonly ReplayStep[] = ['Captura', 'Día', 'Semana'];

/**
 * A qué captura se salta desde `index`.
 *
 * Por día o semana se busca la primera captura que esté al menos a esa distancia: si hubo
 * un hueco se salta el hueco, no se inventa un día intermedio. Siempre avanza.
 */
export function stepFrom(
  frames: readonly SnapshotHead[],
  index: number,
  step: ReplayStep,
  direction: 1 | -1,
): number {
  const last = frames.length - 1;
  if (step === 'Captura') {
    return Math.min(last, Math.max(0, index + direction));
  }
  const origin = Date.parse(frames[index]!.capturedAt);
  // Media hora de margen: dos capturas «a la misma hora» nunca caen en el mismo segundo.
  const distance = (step === 'Día' ? 1 : 7) * 86_400_000 - 1_800_000;
  for (let i = index + direction; i >= 0 && i <= last; i += direction) {
    if (Math.abs(Date.parse(frames[i]!.capturedAt) - origin) >= distance) {
      return i;
    }
  }
  return direction === 1 ? last : 0;
}

/**
 * Índices que se dibujan cuando hay más capturas que píxeles.
 *
 * En cada tramo conserva el mínimo y el máximo, no uno de cada N: así un pico breve —justo
 * lo que se busca en un historial— no desaparece al reducir.
 */
export function sampleIndices(values: readonly (number | null)[], target: number): number[] {
  const observed = values.flatMap((value, index) => (value === null ? [] : [index]));
  if (observed.length <= target) {
    return observed;
  }
  const buckets = Math.max(1, Math.floor(target / 2));
  const picked = new Set<number>([observed[0]!, observed[observed.length - 1]!]);
  for (let bucket = 0; bucket < buckets; bucket += 1) {
    const from = Math.floor((bucket * observed.length) / buckets);
    const to = Math.floor(((bucket + 1) * observed.length) / buckets);
    let low = observed[from]!;
    let high = low;
    for (let i = from; i < to; i += 1) {
      const index = observed[i]!;
      if (values[index]! < values[low]!) { low = index; }
      if (values[index]! > values[high]!) { high = index; }
    }
    picked.add(low);
    picked.add(high);
  }
  return [...picked].sort((a, b) => a - b);
}
