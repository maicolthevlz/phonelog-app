import { StyleSheet, View } from 'react-native';
import { color, space } from '../design/tokens';
import type { ChangeEvent } from '../platform/types';
import { Mono, Sans } from './Text';

/**
 * Detalle de un cambio: origen, fecha conocida y confianza, tal como los declara el
 * motor canónico. Es la parte que hace auditable cada cifra de PHONELOG.
 */

export function EventDetails({ event }: { event: ChangeEvent }) {
  return (
    <View style={styles.container}>
      {event.meta.map(entry => (
        <View key={entry.k} style={styles.row}>
          <Mono token="monoMicro" tone="faint2" style={styles.key}>
            {entry.k}
          </Mono>
          <Mono token="monoXs" tone="text3" style={styles.value}>
            {entry.v}
          </Mono>
        </View>
      ))}
      {event.note ? (
        <Sans token="noteSm" tone="faint" style={styles.note}>
          {event.note}
        </Sans>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    marginTop: space.md,
    paddingHorizontal: space.lg,
    paddingVertical: 12,
    backgroundColor: color.inset,
    borderLeftWidth: 2,
    borderLeftColor: color.brass,
    gap: 7,
  },
  row: {
    flexDirection: 'row',
    gap: space.md,
  },
  key: {
    width: 78,
  },
  value: {
    flex: 1,
  },
  note: {
    lineHeight: 16,
  },
});
