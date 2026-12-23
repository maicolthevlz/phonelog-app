import type { ReactNode } from 'react';
import { StyleSheet, View, type StyleProp, type ViewStyle } from 'react-native';
import { color, hairline, space } from '../design/tokens';

/**
 * Superficie sobre el lienzo. Tres formas, fieles al prototipo:
 *  - normal: fondo `surface`, borde de 1px;
 *  - `accent`: borde latón (cambio destacado, llamada a la acción);
 *  - `dashed`: solo contorno discontinuo (aviso, hueco sin observaciones).
 *  - `inset`: fondo hundido con filete latón a la izquierda (detalle, nota);
 */

interface PanelProps {
  children?: ReactNode;
  accent?: boolean;
  dashed?: boolean;
  inset?: boolean;
  padded?: boolean;
  style?: StyleProp<ViewStyle>;
}

export function Panel({ children, accent, dashed, inset, padded = true, style }: PanelProps) {
  return (
    <View
      style={[
        styles.base,
        padded && styles.padded,
        accent && styles.accent,
        dashed && styles.dashed,
        inset && styles.inset,
        style,
      ]}
    >
      {children}
    </View>
  );
}

const styles = StyleSheet.create({
  base: {
    backgroundColor: color.surface,
    borderWidth: hairline,
    borderColor: color.line,
  },
  padded: {
    padding: space.lg,
  },
  accent: {
    borderColor: color.brassLine,
  },
  dashed: {
    backgroundColor: 'transparent',
    borderStyle: 'dashed',
    borderColor: color.lineStrong,
  },
  inset: {
    backgroundColor: color.inset,
    borderWidth: 0,
    borderLeftWidth: 2,
    borderLeftColor: color.brass,
    paddingHorizontal: space.lg,
    paddingVertical: 12,
  },
});
