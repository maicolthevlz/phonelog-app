import type { ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import { changeBand } from '../design/visuals';
import { Mono } from './Text';

/**
 * Estructura temporal de la lista de cambios. Tres variantes del prototipo, las tres
 * con la hora a la izquierda y el contenido a la derecha:
 *
 *  - `rail`: filete vertical con el punto de cada cambio sobre la línea;
 *  - `surco`: la hora dentro de una columna con borde derecho (sin línea continua);
 *  - `cinta`: una cinta de superficie y una banda de color por magnitud.
 *
 * La variante es una prop: en el producto se usa `rail` (ver ADR-0005).
 */

export type TimelineVariant = 'rail' | 'surco' | 'cinta';

export interface TimelineEntry {
  id: string;
  /** Hora ya formateada, o sello corto (`10 AGO`). */
  time: string;
  dotColor: string;
  magnitude: 1 | 2 | 3;
}

interface TimelineProps<T extends TimelineEntry> {
  variant?: TimelineVariant;
  entries: T[];
  renderItem: (entry: T) => ReactNode;
}

export function Timeline<T extends TimelineEntry>({
  variant = 'rail',
  entries,
  renderItem,
}: TimelineProps<T>) {
  return (
    <View style={styles.container}>
      {variant === 'rail' ? <View style={styles.railLine} /> : null}
      {variant === 'cinta' ? <View style={styles.tape} /> : null}
      {entries.map(entry => (
        <View key={entry.id} style={styles.row}>
          {variant === 'rail' ? (
            <View style={styles.railColumn}>
              <Mono token="monoMicro">{entry.time}</Mono>
              <View
                style={[
                  styles.railDot,
                  {
                    backgroundColor: entry.dotColor,
                  },
                ]}
              />
            </View>
          ) : null}
          {variant === 'surco' ? (
            <View style={styles.surcoColumn}>
              <Mono token="monoMicro">{entry.time}</Mono>
            </View>
          ) : null}
          {variant === 'cinta' ? (
            <View style={styles.cintaColumn}>
              <View
                style={{
                  ...changeBand(entry.magnitude),
                  backgroundColor: entry.dotColor,
                }}
              />
            </View>
          ) : null}
          <View style={styles.body}>{renderItem(entry)}</View>
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    position: 'relative',
  },
  railLine: {
    position: 'absolute',
    left: 47,
    top: 2,
    bottom: 8,
    width: hairline,
    backgroundColor: color.lineTrack,
  },
  tape: {
    position: 'absolute',
    left: 14,
    top: 0,
    bottom: 0,
    width: 20,
    backgroundColor: color.surface,
    borderLeftWidth: hairline,
    borderRightWidth: hairline,
    borderColor: color.lineSoft,
  },
  row: {
    flexDirection: 'row',
    gap: space.lg,
    paddingBottom: space.lg,
  },
  railColumn: {
    width: 47,
    alignItems: 'flex-end',
    gap: space.sm,
    paddingTop: 3,
  },
  railDot: {
    width: 9,
    height: 9,
    marginRight: -5,
    borderWidth: hairline,
    borderColor: color.bg,
  },
  surcoColumn: {
    width: 47,
    paddingTop: 2,
    borderRightWidth: hairline,
    borderRightColor: color.line,
  },
  cintaColumn: {
    width: 48,
    alignItems: 'center',
    paddingTop: 4,
  },
  body: {
    flex: 1,
    minWidth: 0,
  },
});
