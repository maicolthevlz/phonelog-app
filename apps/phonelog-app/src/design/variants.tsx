import { createContext, useContext, type ReactNode } from 'react';
import type { EventCardVariant } from '../components/EventCard';
import type { TimelineVariant } from '../components/Timeline';
import type { CompareVariant } from '../components/BeforeAfter';
import type { NavVariant } from '../components/TabBar';

/**
 * Variantes visuales del prototipo.
 *
 * El prototipo las exponía como «explorador de variantes» en su barra lateral. En el
 * producto **no** son controles de usuario: son decisiones de diseño (ADR-0005) que se
 * pasan como props. Estos valores son los elegidos para uso real.
 */

export interface DesignVariants {
  timeline: TimelineVariant;
  eventCard: EventCardVariant;
  compare: CompareVariant;
  nav: NavVariant;
}

export const DEFAULT_VARIANTS: DesignVariants = {
  timeline: 'rail',
  eventCard: 'ficha',
  compare: 'columnas',
  nav: 'tabs',
};

const VariantsContext = createContext<DesignVariants>(DEFAULT_VARIANTS);

export function VariantsProvider({
  variants,
  children,
}: {
  variants: DesignVariants;
  children: ReactNode;
}) {
  return <VariantsContext.Provider value={variants}>{children}</VariantsContext.Provider>;
}

export function useVariants(): DesignVariants {
  return useContext(VariantsContext);
}
