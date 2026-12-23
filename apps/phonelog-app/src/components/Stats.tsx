import type { ReactNode } from 'react';
import { StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import type { ColorToken } from './Text';
import { Mono } from './Text';

/**
 * Rejilla de métricas: celdas separadas por un pelo de 1 px, como el prototipo.
 * Se construye por filas explícitas para que el reparto sea determinista (una celda
 * `full` ocupa la fila entera).
 */

export interface StatItem {
  k: string;
  /** Valor ya formateado. Si hay `children`, se ignora. */
  v?: string;
  /** Texto pequeño bajo el valor (variación, contexto). */
  hint?: string;
  hintTone?: ColorToken;
  /** `false` pinta el valor atenuado: no disponible ≠ cero. */
  available?: boolean;
  /** Contenido propio en lugar de `v`. */
  children?: ReactNode;
  full?: boolean;
}

export function StatGrid({ items }: { items: StatItem[] }) {
  const rows: StatItem[][] = [];
  let pending: StatItem[] = [];
  for (const item of items) {
    if (item.full) {
      if (pending.length > 0) {
        rows.push(pending);
        pending = [];
      }
      rows.push([item]);
    } else {
      pending.push(item);
      if (pending.length === 2) {
        rows.push(pending);
        pending = [];
      }
    }
  }
  if (pending.length > 0) {
    rows.push(pending);
  }

  return (
    <View style={styles.grid}>
      {rows.map((row, index) => (
        <View key={`row-${index}`} style={styles.row}>
          {row.map(item => (
            <StatCell key={item.k} item={item} />
          ))}
        </View>
      ))}
    </View>
  );
}

function StatCell({ item }: { item: StatItem }) {
  return (
    <View style={styles.cell}>
      <Mono token="monoMicro" tone="faint2">
        {item.k}
      </Mono>
      {item.children ?? (
        <Mono
          token="metric"
          tone={item.available === false ? 'ghost' : 'text'}
          style={styles.value}
        >
          {item.v ?? 'no disponible'}
        </Mono>
      )}
      {item.hint ? (
        <Mono token="monoXs" tone={item.hintTone ?? 'faint'} style={styles.hint}>
          {item.hint}
        </Mono>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  grid: {
    borderWidth: hairline,
    borderColor: color.line,
    backgroundColor: color.line,
    gap: hairline,
  },
  row: {
    flexDirection: 'row',
    gap: hairline,
  },
  cell: {
    flex: 1,
    backgroundColor: color.surface,
    paddingHorizontal: space.lg,
    paddingTop: space.lg,
    paddingBottom: space.lg + 2,
  },
  value: {
    marginTop: space.sm + 2,
  },
  hint: {
    marginTop: space.sm,
  },
});
