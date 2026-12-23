import { StyleSheet, TextInput, View } from 'react-native';
import { color, fontFamily, hairline, space } from '../design/tokens';
import { Mono } from './Text';

/**
 * Campo de búsqueda de la pantalla de apps: glifo mono a la izquierda, texto sin
 * tipografía propia a la derecha. Filtra la lista ya observada, no consulta nada.
 */

interface SearchFieldProps {
  value: string;
  onChangeText: (value: string) => void;
  placeholder: string;
}

export function SearchField({ value, onChangeText, placeholder }: SearchFieldProps) {
  return (
    <View style={styles.container}>
      <Mono token="monoSm" tone="faint2">
        ⌕
      </Mono>
      <TextInput
        value={value}
        onChangeText={onChangeText}
        placeholder={placeholder}
        placeholderTextColor={color.faint2}
        style={styles.input}
        returnKeyType="search"
        autoCorrect={false}
        autoCapitalize="none"
        accessibilityLabel={placeholder}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
    paddingHorizontal: 13,
    paddingVertical: 12,
    backgroundColor: color.surface,
    borderWidth: hairline,
    borderColor: color.line,
  },
  input: {
    flex: 1,
    padding: 0,
    fontFamily: fontFamily.sans400,
    fontSize: 13,
    lineHeight: 17,
    color: color.text2,
  },
});
