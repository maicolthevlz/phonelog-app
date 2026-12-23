import { StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import { Mono, Sans } from './Text';

/**
 * Timeline corta de la pantalla de inicio: filete vertical con un punto por cambio.
 * El punto se colorea según la categoría del cambio (ver `design/visuals.ts`).
 */

export interface MiniTimelineItem {
  id: string;
  time: string;
  tag: string;
  title: string;
  delta: string;
  dotColor: string;
  accent: boolean;
}

export function MiniTimeline({ items }: { items: MiniTimelineItem[] }) {
  return (
    <View style={styles.container}>
      <View style={styles.rail} />
      {items.map(item => (
        <View key={item.id} style={styles.row}>
          <View style={styles.dotColumn}>
            <View style={[styles.dot, { backgroundColor: item.dotColor }]} />
          </View>
          <View style={styles.body}>
            <View style={styles.metaRow}>
              <Mono token="monoMicro">{item.time}</Mono>
              <Mono token="monoMicroWide" tone="faint">
                {item.tag}
              </Mono>
            </View>
            <View style={styles.titleRow}>
              <Sans token="bodyStrong" tone="text" style={styles.title} numberOfLines={2}>
                {item.title}
              </Sans>
              <Mono token="monoXs" tone={item.accent ? 'brass' : 'dim'}>
                {item.delta}
              </Mono>
            </View>
          </View>
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    position: 'relative',
    paddingLeft: 2,
  },
  rail: {
    position: 'absolute',
    left: 5,
    top: 6,
    bottom: 14,
    width: hairline,
    backgroundColor: color.lineTrack,
  },
  row: {
    flexDirection: 'row',
    gap: space.lg + 2,
    paddingBottom: space.xl,
  },
  dotColumn: {
    width: 11,
    alignItems: 'center',
    paddingTop: 5,
  },
  dot: {
    width: 7,
    height: 7,
  },
  body: {
    flex: 1,
    minWidth: 0,
  },
  metaRow: {
    flexDirection: 'row',
    alignItems: 'baseline',
    gap: space.md - 2,
  },
  titleRow: {
    marginTop: space.sm,
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'space-between',
    gap: space.md,
  },
  title: {
    flex: 1,
  },
});
