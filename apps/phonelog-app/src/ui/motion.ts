import { useEffect, useRef, useSyncExternalStore } from 'react';
import { AccessibilityInfo, Animated, Easing } from 'react-native';

/**
 * Movimiento de la identidad crema/coral.
 *
 * Una sola curva y dos duraciones: la interfaz debe sentirse viva sin llamar la
 * atención. Todo pasa por `useReducedMotion`, así que con «reducir movimiento» activado
 * los elementos aparecen ya colocados en lugar de animarse.
 */

export const DURATION = {
  /** Cambios de selección, pulsaciones. */
  quick: 140,
  /** Entrada de pantalla y de filas de la línea temporal. */
  enter: 260,
} as const;

export const EASING = Easing.bezier(0.22, 0.61, 0.36, 1);

// Una sola suscripción para toda la app: una lista monta decenas de filas animadas y cada
// una preguntaría al sistema por su cuenta.
let reducedMotion = false;
let asked = false;
const listeners = new Set<() => void>();

function setReducedMotion(value: boolean) {
  if (value !== reducedMotion) {
    reducedMotion = value;
    listeners.forEach(listener => listener());
  }
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  if (!asked) {
    asked = true;
    AccessibilityInfo.isReduceMotionEnabled()
      .then(setReducedMotion)
      // Si la plataforma no lo expone, se asume movimiento normal.
      .catch(() => {});
    AccessibilityInfo.addEventListener('reduceMotionChanged', setReducedMotion);
  }
  return () => {
    listeners.delete(listener);
  };
}

/** `true` si el sistema pide reducir el movimiento. */
export function useReducedMotion(): boolean {
  return useSyncExternalStore(subscribe, () => reducedMotion, () => false);
}

/**
 * Valor 0 → 1 para una entrada. `delay` escalona las filas de una lista.
 * Con movimiento reducido devuelve 1 directamente, sin animación.
 */
export function useEnter(delay = 0): Animated.Value {
  const reduced = useReducedMotion();
  const value = useRef(new Animated.Value(0)).current;

  useEffect(() => {
    if (reduced) {
      value.setValue(1);
      return;
    }
    const animation = Animated.timing(value, {
      toValue: 1,
      duration: DURATION.enter,
      delay,
      easing: EASING,
      useNativeDriver: true,
    });
    animation.start();
    return () => animation.stop();
  }, [delay, reduced, value]);

  return value;
}
