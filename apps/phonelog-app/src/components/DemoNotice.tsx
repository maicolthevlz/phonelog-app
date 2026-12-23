import { StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import { Mono } from './Text';

/**
 * Declaración de modo demostración. La app nunca debe parecer que muestra datos
 * reales del teléfono si no lo son: esta banda es parte del contrato con el usuario.
 */

export function DemoNotice() {
  return (
    <View style={styles.bar}>
      <Mono token="monoMicro" tone="faint2">
        MODO DEMOSTRACIÓN · DATOS SINTÉTICOS, NO DE TU TELÉFONO
      </Mono>
    </View>
  );
}

const styles = StyleSheet.create({
  bar: {
    paddingHorizontal: space.screen,
    paddingVertical: space.sm,
    backgroundColor: color.inset,
    borderTopWidth: hairline,
    borderTopColor: color.lineSoft,
  },
});
