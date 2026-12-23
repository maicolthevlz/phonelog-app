import { Pressable, StyleSheet } from 'react-native';
import { space } from '../design/tokens';
import { Mono } from './Text';

/**
 * Enlace textual monoespaciado («← Apps», «ver todo»). Mantiene el área táctil del
 * prototipo sin dibujar botón.
 */

interface LinkTextProps {
  label: string;
  onPress: () => void;
  tone?: 'brass' | 'dim';
  glyph?: string;
}

export function LinkText({ label, onPress, tone = 'dim', glyph }: LinkTextProps) {
  return (
    <Pressable
      onPress={onPress}
      accessibilityRole="button"
      hitSlop={8}
      style={({ pressed }) => [styles.base, pressed && styles.pressed]}
    >
      <Mono token="monoSm" tone={tone}>
        {glyph ? `${glyph} ${label}` : label}
      </Mono>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  base: {
    paddingVertical: space.sm,
  },
  pressed: {
    opacity: 0.7,
  },
});
