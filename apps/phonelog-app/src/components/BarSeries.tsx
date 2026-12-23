import { StyleSheet, View } from 'react-native';
import { color, space } from '../design/tokens';
import type { UsagePoint } from '../domain/derive';
import { Mono } from './Text';

/**
 * Serie de barras. Normalizada al máximo de la serie por `derive.ts`; la barra acento
 * es siempre la del último punto (el estado actual).
 *
 *  - `home`: barras finas de 7 px junto a una cifra;
 *  - `detail`: barras a todo el ancho con pies de fecha.
 */

interface BarSeriesProps {
  points: UsagePoint[];
  variant?: 'home' | 'detail';
  caption?: { from: string; to: string };
}

export function BarSeries({ points, variant = 'home', caption }: BarSeriesProps) {
  if (variant === 'home') {
    return (
      <View style={styles.homeRow}>
        {points.map((point, index) => (
          <View
            key={`${point.label}-${index}`}
            style={[
              styles.homeBar,
              {
                height: Math.max(2, Math.round((HOME_HEIGHT * point.height) / 100)),
                backgroundColor: point.accent ? color.brass : color.barFaint,
              },
            ]}
          />
        ))}
      </View>
    );
  }

  return (
    <View>
      <View style={styles.detailRow}>
        {points.map((point, index) => (
          <View key={`${point.label}-${index}`} style={styles.detailTrack}>
            <View
              style={{
                height: Math.max(2, Math.round((DETAIL_HEIGHT * point.height) / 100)),
                backgroundColor: point.accent ? color.brass : color.barFaint,
              }}
            />
          </View>
        ))}
      </View>
      {caption ? (
        <View style={styles.captionRow}>
          <Mono token="monoMicro" tone="muted">
            {caption.from}
          </Mono>
          <Mono token="monoMicro" tone="muted">
            {caption.to}
          </Mono>
        </View>
      ) : null}
    </View>
  );
}

const HOME_HEIGHT = 34;
const DETAIL_HEIGHT = 96;

const styles = StyleSheet.create({
  homeRow: {
    flexDirection: 'row',
    alignItems: 'flex-end',
    gap: 3,
    height: HOME_HEIGHT,
  },
  homeBar: {
    width: 7,
  },
  detailRow: {
    flexDirection: 'row',
    alignItems: 'flex-end',
    gap: 5,
    height: DETAIL_HEIGHT,
  },
  detailTrack: {
    flex: 1,
    justifyContent: 'flex-end',
  },
  captionRow: {
    marginTop: space.md,
    flexDirection: 'row',
    justifyContent: 'space-between',
  },
});
