import { useEffect, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import type { AnalysisRow } from '../../platform/expansionSource';
import { Card, EmptyState, QuietButton, Txt } from '../components';
import { AppIcon } from '../icons/AppIcon';
import { space } from '../theme';

const PAGE = 20;

/** Resultados en frases: cada uno lleva su explicación y, si es de una app, su icono. */
export function AnalysisRows({ rows }: { rows: AnalysisRow[] }) {
  const [limit, setLimit] = useState(PAGE);
  useEffect(() => setLimit(PAGE), [rows]);

  if (rows.length === 0) {
    return <EmptyState message="No hay resultados con lo observado hasta ahora. Lo que falta no se rellena." />;
  }
  return (
    <View style={styles.list}>
      {rows.slice(0, limit).map((row, index) => (
        <Card key={index} style={styles.card}>
          {row.packageName ? <AppIcon packageName={row.packageName} label={row.title} size={32} /> : null}
          <View style={styles.body}>
            <Txt token="rowTitle">{row.title}</Txt>
            <Txt token="body" tone="text2">
              {row.detail}
            </Txt>
          </View>
        </Card>
      ))}
      {rows.length > limit ? (
        <QuietButton label={`Ver más (${rows.length - limit} restantes)`} onPress={() => setLimit(value => value + PAGE)} />
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  list: {
    gap: space.lg,
  },
  card: {
    flexDirection: 'row',
    gap: space.lg,
  },
  body: {
    flex: 1,
    gap: space.xs,
  },
});
