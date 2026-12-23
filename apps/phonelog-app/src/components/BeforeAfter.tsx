import { StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import type { CompareModel, MetricCell } from '../domain/derive';
import { Mono } from './Text';

/**
 * Comparación "antes ↔ ahora". Dos variantes del prototipo:
 *
 *  - `columnas`: dos bloques enfrentados (el de ahora con borde latón);
 *  - `transicion`: una fila por métrica con el valor antiguo, un filete y el actual.
 */

export type CompareVariant = 'columnas' | 'transicion';

interface BeforeAfterProps {
  variant?: CompareVariant;
  fromLabel: string;
  before: MetricCell[];
  after: MetricCell[];
  pairs: CompareModel['pairs'];
}

export function BeforeAfter({
  variant = 'columnas',
  fromLabel,
  before,
  after,
  pairs,
}: BeforeAfterProps) {
  if (variant === 'transicion') {
    return (
      <View style={styles.transitionBox}>
        <View style={styles.transitionHead}>
          <Mono token="monoMicroWide" tone="faint">
            {fromLabel}
          </Mono>
          <Mono token="monoMicroWide" tone="brass">
            AHORA
          </Mono>
        </View>
        {pairs.map(pair => (
          <View key={pair.k} style={styles.transitionRow}>
            <Mono token="monoMicro" tone="faint2">
              {pair.k}
            </Mono>
            <View style={styles.transitionValues}>
              <Mono token="valueSm" tone="faint2">
                {pair.from}
              </Mono>
              <View style={styles.transitionRule} />
              <Mono token="valueLg" tone={pair.accent ? 'brass' : 'text'}>
                {pair.to}
              </Mono>
            </View>
            <Mono token="monoXs" tone={pair.accent ? 'brass' : 'dim'} style={styles.transitionDelta}>
              {pair.delta}
            </Mono>
          </View>
        ))}
      </View>
    );
  }

  return (
    <View style={styles.columnsRow}>
      <View style={styles.column}>
        <Mono token="monoMicroWide" tone="faint2" style={styles.columnLabel}>
          {fromLabel}
        </Mono>
        <View style={styles.columnValues}>
          {before.map(cell => (
            <View key={cell.k}>
              <Mono token="value" tone={cell.available ? 'text3' : 'ghost'}>
                {cell.v}
              </Mono>
              <Mono token="monoMicro" tone="faint2" style={styles.columnKey}>
                {cell.k}
              </Mono>
            </View>
          ))}
        </View>
      </View>
      <View style={styles.arrow}>
        <Mono token="mono13" tone="brass">
          →
        </Mono>
      </View>
      <View style={[styles.column, styles.columnNow]}>
        <Mono token="monoMicroWide" tone="brass" style={styles.columnLabel}>
          AHORA
        </Mono>
        <View style={styles.columnValues}>
          {after.map(cell => (
            <View key={cell.k}>
              <Mono token="value" tone={cell.available ? 'text' : 'ghost'}>
                {cell.v}
              </Mono>
              <Mono token="monoMicro" tone="faint2" style={styles.columnKey}>
                {cell.k}
              </Mono>
            </View>
          ))}
        </View>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  columnsRow: {
    flexDirection: 'row',
    alignItems: 'stretch',
  },
  column: {
    flex: 1,
    paddingHorizontal: space.lg,
    paddingVertical: space.xl - 2,
    backgroundColor: color.surface,
    borderWidth: hairline,
    borderColor: color.line,
  },
  columnNow: {
    borderColor: color.brass,
  },
  columnLabel: {
    marginBottom: space.lg,
  },
  columnValues: {
    gap: 12,
  },
  columnKey: {
    marginTop: space.xs,
  },
  arrow: {
    width: 24,
    alignItems: 'center',
    justifyContent: 'center',
  },
  transitionBox: {
    borderWidth: hairline,
    borderColor: color.line,
    backgroundColor: color.line,
    gap: hairline,
  },
  transitionHead: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    backgroundColor: color.surface,
    paddingHorizontal: space.lg,
    paddingVertical: 11,
  },
  transitionRow: {
    backgroundColor: color.surface,
    paddingHorizontal: space.lg,
    paddingVertical: space.lg,
  },
  transitionValues: {
    marginTop: 9,
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
  },
  transitionRule: {
    flex: 1,
    height: hairline,
    backgroundColor: color.lineStrong,
  },
  transitionDelta: {
    marginTop: 7,
    textAlign: 'right',
  },
});
