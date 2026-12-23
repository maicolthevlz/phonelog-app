import type { ReactNode } from 'react';
import Svg, { Circle, Path, Rect } from 'react-native-svg';

/**
 * Iconografía de interfaz, al estilo Lucide (trazo de 2, extremos redondeados, lienzo 24).
 *
 * Se dibuja aquí en lugar de depender de `lucide-react` porque esa biblioteca emite SVG
 * del DOM y la app es React Native: solo funcionaría en el preview web. Las marcas de
 * aplicaciones viven aparte, en `brands.tsx`.
 */

export type UiIconName =
  | 'home'
  | 'apps'
  | 'storage'
  | 'history'
  | 'settings'
  | 'chevronRight'
  | 'arrowLeft'
  | 'search'
  | 'calendar'
  | 'swap'
  | 'shieldCheck'
  | 'lock'
  | 'user'
  | 'sliders'
  | 'arrowUp'
  | 'arrowDown'
  | 'clock'
  | 'sun'
  | 'moon'
  | 'check'
  | 'package'
  | 'battery'
  | 'sparkle';

interface Shape {
  /** Trazo (por defecto). */
  stroke?: ReactNode;
  /** Variante rellena, para el estado activo de la navegación. */
  filled?: ReactNode;
}

const SHAPES: Record<UiIconName, Shape> = {
  home: {
    stroke: (
      <>
        <Path d="M3 9.8 12 3l9 6.8V20a1.6 1.6 0 0 1-1.6 1.6H4.6A1.6 1.6 0 0 1 3 20z" />
        <Path d="M9.2 21.6V13.4h5.6v8.2" />
      </>
    ),
    filled: (
      <Path
        d="M3 9.8 12 3l9 6.8V20a1.6 1.6 0 0 1-1.6 1.6h-4.3v-7.4H8.9v7.4H4.6A1.6 1.6 0 0 1 3 20z"
        fillRule="evenodd"
      />
    ),
  },
  apps: {
    stroke: (
      <>
        <Rect x={3.5} y={3.5} width={7} height={7} rx={2} />
        <Rect x={13.5} y={3.5} width={7} height={7} rx={2} />
        <Rect x={3.5} y={13.5} width={7} height={7} rx={2} />
        <Rect x={13.5} y={13.5} width={7} height={7} rx={2} />
      </>
    ),
    filled: (
      <>
        <Rect x={3.5} y={3.5} width={7} height={7} rx={2} strokeWidth={0} />
        <Rect x={13.5} y={3.5} width={7} height={7} rx={2} strokeWidth={0} />
        <Rect x={3.5} y={13.5} width={7} height={7} rx={2} strokeWidth={0} />
        <Rect x={13.5} y={13.5} width={7} height={7} rx={2} strokeWidth={0} />
      </>
    ),
  },
  storage: {
    stroke: (
      <>
        <Path d="M22 12H2" />
        <Path d="M5.45 5.11 2 12v6a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2v-6l-3.45-6.89A2 2 0 0 0 16.76 4H7.24a2 2 0 0 0-1.79 1.11z" />
        <Path d="M6 16h.02" />
        <Path d="M10 16h.02" />
      </>
    ),
  },
  history: {
    stroke: (
      <>
        <Circle cx={12} cy={12} r={9} />
        <Path d="M12 7.2V12l3.2 2" />
      </>
    ),
    filled: (
      <>
        <Circle cx={12} cy={12} r={9} strokeWidth={0} />
        <Path d="M12 7.2V12l3.2 2" stroke="#FFFFFF" />
      </>
    ),
  },
  settings: {
    stroke: (
      <>
        <Path d="M12.22 2h-.44a2 2 0 0 0-2 2v.18a2 2 0 0 1-1 1.73l-.43.25a2 2 0 0 1-2 0l-.15-.08a2 2 0 0 0-2.73.73l-.22.38a2 2 0 0 0 .73 2.73l.15.1a2 2 0 0 1 1 1.72v.51a2 2 0 0 1-1 1.74l-.15.09a2 2 0 0 0-.73 2.73l.22.38a2 2 0 0 0 2.73.73l.15-.08a2 2 0 0 1 2 0l.43.25a2 2 0 0 1 1 1.73V20a2 2 0 0 0 2 2h.44a2 2 0 0 0 2-2v-.18a2 2 0 0 1 1-1.73l.43-.25a2 2 0 0 1 2 0l.15.08a2 2 0 0 0 2.73-.73l.22-.39a2 2 0 0 0-.73-2.73l-.15-.08a2 2 0 0 1-1-1.74v-.5a2 2 0 0 1 1-1.74l.15-.09a2 2 0 0 0 .73-2.73l-.22-.38a2 2 0 0 0-2.73-.73l-.15.08a2 2 0 0 1-2 0l-.43-.25a2 2 0 0 1-1-1.73V4a2 2 0 0 0-2-2z" />
        <Circle cx={12} cy={12} r={3} />
      </>
    ),
  },
  chevronRight: { stroke: <Path d="m9.5 18 6-6-6-6" /> },
  arrowLeft: {
    stroke: (
      <>
        <Path d="m12 19-7-7 7-7" />
        <Path d="M19 12H5" />
      </>
    ),
  },
  search: {
    stroke: (
      <>
        <Circle cx={11} cy={11} r={7.5} />
        <Path d="m21 21-4.6-4.6" />
      </>
    ),
  },
  calendar: {
    stroke: (
      <>
        <Path d="M8 2.5v4" />
        <Path d="M16 2.5v4" />
        <Rect x={3} y={4.5} width={18} height={17} rx={2.5} />
        <Path d="M3 10h18" />
      </>
    ),
  },
  swap: {
    stroke: (
      <>
        <Path d="M8 3.5 4 7.5l4 4" />
        <Path d="M4 7.5h16" />
        <Path d="m16 20.5 4-4-4-4" />
        <Path d="M20 16.5H4" />
      </>
    ),
  },
  shieldCheck: {
    stroke: (
      <>
        <Path d="M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z" />
        <Path d="m9 12.2 2.2 2.2 4.2-4.2" />
      </>
    ),
    filled: (
      <>
        <Path d="M20 13c0 5-3.5 7.5-7.66 8.95a1 1 0 0 1-.67-.01C7.5 20.5 4 18 4 13V6a1 1 0 0 1 1-1c2 0 4.5-1.2 6.24-2.72a1.17 1.17 0 0 1 1.52 0C14.51 3.81 17 5 19 5a1 1 0 0 1 1 1z" strokeWidth={0} />
        <Path d="m9 12.2 2.2 2.2 4.2-4.2" stroke="#FFFFFF" strokeWidth={2.4} />
      </>
    ),
  },
  lock: {
    stroke: (
      <>
        <Rect x={3.5} y={10.5} width={17} height={11} rx={2.5} />
        <Path d="M7.5 10.5V7a4.5 4.5 0 0 1 9 0v3.5" />
      </>
    ),
  },
  user: {
    stroke: (
      <>
        <Path d="M19 21v-1.8a4 4 0 0 0-4-4H9a4 4 0 0 0-4 4V21" />
        <Circle cx={12} cy={7.2} r={4} />
      </>
    ),
  },
  sliders: {
    stroke: (
      <>
        <Path d="M3 6.5h4.5" />
        <Path d="M12.5 6.5H21" />
        <Circle cx={10} cy={6.5} r={2.4} />
        <Path d="M3 17.5h8.5" />
        <Path d="M16.5 17.5H21" />
        <Circle cx={14} cy={17.5} r={2.4} />
      </>
    ),
  },
  arrowUp: {
    stroke: (
      <>
        <Path d="M12 20V4.5" />
        <Path d="m5.5 11 6.5-6.5 6.5 6.5" />
      </>
    ),
  },
  arrowDown: {
    stroke: (
      <>
        <Path d="M12 4v15.5" />
        <Path d="m18.5 13-6.5 6.5L5.5 13" />
      </>
    ),
  },
  clock: {
    stroke: (
      <>
        <Circle cx={12} cy={12} r={9} />
        <Path d="M12 7.2V12l3.2 2" />
      </>
    ),
  },
  sun: {
    stroke: (
      <>
        <Circle cx={12} cy={12} r={4} />
        <Path d="M12 2.5v2.2M12 19.3v2.2M4.2 4.2l1.6 1.6M18.2 18.2l1.6 1.6M2.5 12h2.2M19.3 12h2.2M4.2 19.8l1.6-1.6M18.2 5.8l1.6-1.6" />
      </>
    ),
  },
  moon: { stroke: <Path d="M20.5 14.3A8.5 8.5 0 0 1 9.7 3.5a8.5 8.5 0 1 0 10.8 10.8z" /> },
  check: { stroke: <Path d="m5 12.5 4.5 4.5L19 7.5" /> },
  package: {
    stroke: (
      <>
        <Path d="m12 2.8 8.5 4.7v9L12 21.2 3.5 16.5v-9z" />
        <Path d="M3.7 7.4 12 12l8.3-4.6" />
        <Path d="M12 12v9.2" />
      </>
    ),
  },
  battery: {
    stroke: (
      <>
        <Rect x={2} y={7} width={16} height={10} rx={2.5} />
        <Path d="M21 10.5v3" />
      </>
    ),
    filled: (
      <>
        <Rect x={2} y={7} width={16} height={10} rx={2.5} />
        <Path d="M21 10.5v3" />
        <Rect x={4.5} y={9.5} width={8} height={5} rx={1} fill="currentColor" stroke="none" />
      </>
    ),
  },
  /** Destello: los hallazgos de Discover, que son lectura del historial, no un dato crudo. */
  sparkle: {
    stroke: (
      <>
        <Path d="M12 3.2 13.7 9l5.8 1.7-5.8 1.7L12 18.2l-1.7-5.8L4.5 10.7 10.3 9z" />
        <Path d="M18.5 3v3M20 4.5h-3" />
      </>
    ),
  },
};

export interface UiIconProps {
  name: UiIconName;
  size?: number;
  color: string;
  strokeWidth?: number;
  /** Usa la variante rellena cuando exista (navegación activa). */
  filled?: boolean;
}

export function UiIcon({ name, size = 22, color, strokeWidth = 2, filled = false }: UiIconProps) {
  const shape = SHAPES[name];
  const useFilled = filled && shape.filled != null;
  const body = useFilled ? shape.filled : shape.stroke;
  return (
    <Svg
      // En Android, pasar de relleno a trazo sobre el mismo Svg deja los trazos a medio
      // actualizar: el reloj perdía las agujas. Con otra clave se dibuja de nuevo.
      key={useFilled ? 'filled' : 'stroke'}
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill={useFilled ? color : 'none'}
      stroke={useFilled ? 'none' : color}
      strokeWidth={strokeWidth}
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      {body}
    </Svg>
  );
}
