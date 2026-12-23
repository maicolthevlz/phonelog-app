import type { DistractionLoop } from '../platform/types';
import { formatClock, formatDuration } from './format';

/**
 * Cómo se cuenta un bucle de distracción en la interfaz. Puro, sin React, para probarlo.
 *
 * El detector vive en el núcleo Java; aquí solo se decide qué decir y cuándo.
 */

/** Un bucle terminado hace menos que esto se cuenta como «acabas de…». */
export const RECENT_LOOP_MS = 15 * 60_000;

export interface LoopSummary {
  /** Bucles del periodo. */
  count: number;
  /** Tiempo total dentro de bucles. */
  totalMillis: number;
  /** Saltos totales. */
  hops: number;
  /** El bucle que está pasando o acaba de pasar, si lo hay. */
  recent: DistractionLoop | null;
}

export function summarizeLoops(loops: readonly DistractionLoop[], nowMs: number): LoopSummary {
  let totalMillis = 0;
  let hops = 0;
  let recent: DistractionLoop | null = null;
  for (const loop of loops) {
    totalMillis += loop.durationMillis;
    hops += loop.hops;
    const endedAgo = nowMs - Date.parse(loop.end);
    if (loop.ongoing || (endedAgo >= 0 && endedAgo <= RECENT_LOOP_MS)) {
      if (recent === null || Date.parse(loop.end) > Date.parse(recent.end)) {
        recent = loop;
      }
    }
  }
  return { count: loops.length, totalMillis, hops, recent };
}

/** `Instagram, TikTok y WhatsApp`. Más de tres: `Instagram, TikTok y 2 más`. */
export function joinApps(names: readonly string[]): string {
  if (names.length <= 1) {
    return names[0] ?? '';
  }
  if (names.length <= 3) {
    return `${names.slice(0, -1).join(', ')} y ${names[names.length - 1]}`;
  }
  return `${names.slice(0, 2).join(', ')} y ${names.length - 2} más`;
}

/** `11 saltos entre Instagram, TikTok y WhatsApp en 5 min`. */
export function describeLoop(loop: DistractionLoop, labelOf: (packageName: string) => string): string {
  const names = loop.apps.map(app => labelOf(app.packageName));
  return `${loop.hops} saltos entre ${joinApps(names)} en ${formatDuration(loop.durationMillis)}`;
}

/** `Ahora mismo`, `Hace 2 min` o la hora a la que terminó. */
export function loopWhen(loop: DistractionLoop, nowMs: number): string {
  if (loop.ongoing) {
    return 'Ahora mismo';
  }
  const ago = nowMs - Date.parse(loop.end);
  if (ago >= 0 && ago < 60_000) {
    return 'Hace un momento';
  }
  if (ago >= 0 && ago <= RECENT_LOOP_MS) {
    return `Hace ${Math.round(ago / 60_000)} min`;
  }
  return `${formatClock(loop.start)}–${formatClock(loop.end)}`;
}

/** Texto corto para el atajo de Inicio. */
export function loopsCaption(summary: LoopSummary | null, available: boolean): string {
  if (!available) {
    return 'Necesita acceso de uso';
  }
  if (summary === null) {
    return 'Leyendo el uso reciente…';
  }
  if (summary.count === 0) {
    return 'Sin bucles en las últimas 24 h';
  }
  const noun = summary.count === 1 ? 'bucle' : 'bucles';
  return `${summary.count} ${noun} · ${formatDuration(summary.totalMillis)} en las últimas 24 h`;
}

/** Nombre visible de un paquete sin etiqueta conocida: `com.zhiliaoapp.musically` → `Musically`. */
export function fallbackLabel(packageName: string): string {
  const last = packageName.split('.').filter(Boolean).pop() ?? packageName;
  return last.charAt(0).toUpperCase() + last.slice(1);
}
