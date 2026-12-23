import type { ChangeEvent } from '../platform/types';
import { color } from './tokens';

/**
 * Traducción visual de un cambio.
 *
 * El prototipo decide el peso de cada cambio por su **magnitud** (1–3) y el color del
 * punto por su **categoría**. Eso vive aquí y no en las pantallas, para que la regla sea
 * una sola y no se repita en cada lista.
 */

export function changeDotColor(event: ChangeEvent): string {
  switch (event.kind) {
    case 'DEVICE_STORAGE_CHANGED':
    case 'APP_STORAGE_CHANGED':
      return color.brass;
    case 'APP_USAGE_CHANGED':
      return color.text3;
    case 'USAGE_PERMISSION_CHANGED':
      return color.muted;
    default:
      return color.faint;
  }
}

export function changeIsAccent(event: ChangeEvent): boolean {
  return event.magnitude >= 3;
}

export function changeDeltaColor(event: ChangeEvent): string {
  return changeIsAccent(event) ? color.brass : color.dim;
}

export function changeCardBorder(event: ChangeEvent): string {
  return event.magnitude >= 3 ? color.brassLine : color.line;
}

/** Grosor y alto de la banda de la variante `cinta` (según la magnitud). */
export function changeBand(magnitude: 1 | 2 | 3): { width: number; height: number } {
  if (magnitude >= 3) {
    return { width: 14, height: 30 };
  }
  if (magnitude === 2) {
    return { width: 9, height: 20 };
  }
  return { width: 5, height: 12 };
}
