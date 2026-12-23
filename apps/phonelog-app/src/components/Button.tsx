import { Pressable, StyleSheet, type StyleProp, type ViewStyle } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import { Mono, Sans } from './Text';

/**
 * Dos botones, los dos del prototipo:
 *  - `solid`: llamada principal de onboarding (latón, 52 px de alto);
 *  - `outline`: acción secundaria monoespaciada (contorno latón).
 */

interface ButtonProps {
  label: string;
  onPress: () => void;
  variant?: 'solid' | 'outline';
  disabled?: boolean;
  testID?: string;
  style?: StyleProp<ViewStyle>;
}

export function Button({ label, onPress, variant = 'solid', disabled, testID, style }: ButtonProps) {
  const solid = variant === 'solid';
  return (
    <Pressable
      onPress={onPress}
      disabled={disabled}
      testID={testID}
      accessibilityRole="button"
      accessibilityState={{ disabled: Boolean(disabled) }}
      style={({ pressed }) => [
        styles.base,
        solid ? styles.solid : styles.outline,
        pressed && (solid ? styles.solidPressed : styles.outlinePressed),
        disabled && styles.disabled,
        style,
      ]}
    >
      {solid ? (
        <Sans token="cta" tone="ink">
          {label}
        </Sans>
      ) : (
        <Mono token="monoMicroWide" tone="brass">
          {label.toUpperCase()}
        </Mono>
      )}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  base: {
    alignItems: 'center',
    justifyContent: 'center',
  },
  solid: {
    height: 52,
    backgroundColor: color.brass,
  },
  solidPressed: {
    backgroundColor: color.brassHi,
  },
  outline: {
    paddingVertical: 11,
    paddingHorizontal: space.lg,
    borderWidth: hairline,
    borderColor: color.brass,
  },
  outlinePressed: {
    backgroundColor: color.surfacePressed,
  },
  disabled: {
    opacity: 0.5,
  },
});
