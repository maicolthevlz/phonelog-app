import { Text, type TextProps, type TextStyle, type StyleProp } from 'react-native';
import { color, typeScale, type TypeToken } from '../design/tokens';

/**
 * Texto con tokens. Ningún componente escribe tamaño, peso ni familia: solo el token
 * tipográfico y el color.
 *
 * `Sans` es para texto corrido; `Mono` para etiquetas, cifras y metadatos.
 */

export type ColorToken = keyof typeof color;

interface BaseProps extends TextProps {
  token?: TypeToken;
  tone?: ColorToken;
  style?: StyleProp<TextStyle>;
}

export function Sans({ token = 'body', tone = 'text2', style, ...rest }: BaseProps) {
  return <Text {...rest} style={[typeScale[token], { color: color[tone] }, style]} />;
}

export function Mono({ token = 'monoSm', tone = 'dim', style, ...rest }: BaseProps) {
  return <Text {...rest} style={[typeScale[token], { color: color[tone] }, style]} />;
}
