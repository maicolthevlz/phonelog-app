import { StyleSheet, View } from 'react-native';
import { color, hairline } from '../design/tokens';
import { Mono } from './Text';

/**
 * Cuadrado con inicial o glifo: sustituye a los iconos de app (PHONELOG no dibuja
 * iconos ajenos). Tres tamaños, los del prototipo: 26 (ficha de evento), 38 (fila de
 * app), 48 (cabecera de detalle).
 */

interface GlyphBadgeProps {
  text: string;
  size?: 26 | 38 | 48;
  /** Color del texto; por defecto `dim`. */
  glyphColor?: string;
}

export function GlyphBadge({ text, size = 38, glyphColor = color.dim }: GlyphBadgeProps) {
  const fontSize = size === 26 ? 13 : size === 38 ? 14 : 18;
  return (
    <View style={[styles.base, { width: size, height: size }]}>
      <Mono token="monoSm" style={{ fontSize, lineHeight: fontSize + 2, color: glyphColor }}>
        {text}
      </Mono>
    </View>
  );
}

const styles = StyleSheet.create({
  base: {
    backgroundColor: color.glyphBg,
    borderWidth: hairline,
    borderColor: color.line,
    alignItems: 'center',
    justifyContent: 'center',
  },
});
