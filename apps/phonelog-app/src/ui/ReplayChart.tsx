import { memo, useMemo, useRef, useState } from 'react';
import { PanResponder, StyleSheet, View } from 'react-native';
import Svg, { Line, Path } from 'react-native-svg';
import type { SnapshotHead } from '../platform/types';
import { Txt } from './components';
import { sampleIndices } from './screens/replayFrames';
import { space, useTheme } from './theme';

export interface ReplayTrack {
  label: string;
  color: string;
  valueOf: (head: SnapshotHead) => number | null;
  format: (value: number | null) => string;
}

const TRACK_HEIGHT = 44;
const MAX_POINTS = 160;

/**
 * Las curvas no dependen del cursor. Van memorizadas aparte para que arrastrar solo mueva
 * una línea, en lugar de recalcular un año de puntos en cada gesto.
 */
const Curve = memo(function Curve({
  frames,
  track,
  width,
}: {
  frames: readonly SnapshotHead[];
  track: ReplayTrack;
  width: number;
}) {
  const path = useMemo(() => {
    const values = frames.map(track.valueOf);
    const indices = sampleIndices(values, MAX_POINTS);
    if (indices.length < 2) {
      return null;
    }
    const observed = indices.map(index => values[index]!);
    const min = Math.min(...observed);
    const range = Math.max(...observed) - min || 1;
    return indices
      .map((index, i) => {
        const x = (index / Math.max(1, frames.length - 1)) * width;
        const y = TRACK_HEIGHT - 4 - ((values[index]! - min) / range) * (TRACK_HEIGHT - 8);
        return `${i === 0 ? 'M' : 'L'}${x.toFixed(1)},${y.toFixed(1)}`;
      })
      .join(' ');
  }, [frames, track, width]);

  return path === null ? null : (
    <Path d={path} stroke={track.color} strokeWidth={1.8} fill="none" strokeLinejoin="round" />
  );
});

/**
 * Gráficos sincronizados: comparten eje temporal y cursor, y se recorren con el dedo.
 *
 * Con TalkBack es un control ajustable: deslizar arriba o abajo cambia de captura, porque
 * arrastrar un gráfico no es una opción para quien no lo ve.
 */
export function ReplayChart({
  frames,
  index,
  tracks,
  onScrub,
  onStep,
  valueText,
}: {
  frames: readonly SnapshotHead[];
  index: number;
  tracks: readonly ReplayTrack[];
  onScrub: (index: number) => void;
  onStep: (direction: 1 | -1) => void;
  valueText: string;
}) {
  const theme = useTheme();
  const [width, setWidth] = useState(0);
  // El respondedor se crea una vez; lee de aquí los valores actuales.
  const live = useRef({ width: 0, count: 0, index: 0, onScrub });
  live.current = { width, count: frames.length, index, onScrub };

  const responder = useRef(
    PanResponder.create({
      onStartShouldSetPanResponder: () => true,
      // Solo los gestos horizontales son del gráfico: los verticales son del scroll.
      onMoveShouldSetPanResponder: (_, g) => Math.abs(g.dx) > Math.abs(g.dy),
      onPanResponderTerminationRequest: () => false,
      onPanResponderGrant: event => seek(event.nativeEvent.locationX),
      onPanResponderMove: event => seek(event.nativeEvent.locationX),
    }),
  ).current;

  function seek(x: number) {
    const { width: w, count, index: current, onScrub: scrub } = live.current;
    if (w <= 0 || count < 2) {
      return;
    }
    const next = Math.round((Math.min(Math.max(x, 0), w) / w) * (count - 1));
    if (next !== current) {
      scrub(next);
    }
  }

  const cursor = (index / Math.max(1, frames.length - 1)) * width;
  const head = frames[index]!;

  return (
    <View
      onLayout={event => setWidth(event.nativeEvent.layout.width)}
      accessible
      accessibilityRole="adjustable"
      accessibilityLabel="Línea temporal del Replay"
      accessibilityValue={{ text: valueText }}
      accessibilityActions={[{ name: 'increment' }, { name: 'decrement' }]}
      onAccessibilityAction={event => onStep(event.nativeEvent.actionName === 'increment' ? 1 : -1)}
      style={styles.tracks}
    >
      {tracks.map(track => (
        <View key={track.label} pointerEvents="none">
          <View style={styles.trackHead}>
            <Txt token="note" tone="text2">{track.label}</Txt>
            <Txt token="noteStrong">{track.format(track.valueOf(head))}</Txt>
          </View>
          {width > 0 ? (
            <Svg width={width} height={TRACK_HEIGHT}>
              <Curve frames={frames} track={track} width={width} />
              <Line x1={cursor} x2={cursor} y1={0} y2={TRACK_HEIGHT} stroke={theme.coral} strokeWidth={1.6} />
            </Svg>
          ) : (
            <View style={styles.placeholder} />
          )}
        </View>
      ))}
      <View style={StyleSheet.absoluteFill} {...responder.panHandlers} />
    </View>
  );
}

const styles = StyleSheet.create({
  tracks: { gap: space.lg },
  trackHead: { flexDirection: 'row', justifyContent: 'space-between' },
  placeholder: { height: TRACK_HEIGHT },
});
