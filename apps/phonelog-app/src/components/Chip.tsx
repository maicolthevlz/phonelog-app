import { Pressable, StyleSheet } from 'react-native';
import { color, hairline, radius } from '../design/tokens';
import { Mono } from './Text';

/**
 * Chip de filtro u orden. Activo = relleno latón con tinta oscura; inactivo = contorno.
 * Mantiene el área táctil mínima de 34 px del prototipo.
 */

interface ChipProps {
  label: string;
  active?: boolean;
  onPress: () => void;
}

export function Chip({ label, active, onPress }: ChipProps) {
  return (
    <Pressable
      onPress={onPress}
      accessibilityRole="button"
      accessibilityState={{ selected: Boolean(active) }}
      style={({ pressed }) => [
        styles.base,
        active ? styles.active : styles.idle,
        pressed && styles.pressed,
      ]}
    >
      <Mono token="monoMicroWide" tone={active ? 'ink' : 'dim'}>
        {label}
      </Mono>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  base: {
    minHeight: 34,
    paddingHorizontal: 13,
    paddingVertical: 9,
    justifyContent: 'center',
    borderWidth: hairline,
    borderRadius: radius.none,
  },
  active: {
    backgroundColor: color.brass,
    borderColor: color.brass,
  },
  idle: {
    backgroundColor: 'transparent',
    borderColor: color.lineStrong,
  },
  pressed: {
    backgroundColor: color.surfacePressed,
  },
});
