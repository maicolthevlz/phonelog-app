import { useMemo } from 'react';
import { StyleSheet, View } from 'react-native';
import Svg, { Defs, LinearGradient, Path, Stop, Circle as SvgCircle } from 'react-native-svg';
import { Txt } from './components';
import { radius, space, useTheme } from './theme';

/**
 * Gráficas de la identidad crema/coral. Se dibujan con `react-native-svg` en lugar de
 * una biblioteca de charts: son dos formas concretas y muy dirigidas por el diseño, y
 * cualquier librería genérica traería ejes y leyendas que habría que desmontar.
 */

// ── Barra de reparto de almacenamiento ───────────────────────────────────────

export interface Segment {
  label: string;
  bytes: number;
  color: string;
}

/**
 * Barra horizontal apilada. Los segmentos van separados por un hueco real (no un
 * borde), que es lo que da el aspecto de piezas independientes de la referencia.
 */
export function SegmentedBar({ segments, height = 14 }: { segments: Segment[]; height?: number }) {
  const theme = useTheme();
  const total = segments.reduce((sum, segment) => sum + segment.bytes, 0);

  if (total <= 0) {
    return <View style={[styles.barTrack, { height, backgroundColor: theme.inset }]} />;
  }

  return (
    <View style={[styles.bar, { height }]}>
      {segments.map((segment, index) => (
        <View
          key={segment.label}
          style={{
            flex: segment.bytes,
            backgroundColor: segment.color,
            borderTopLeftRadius: index === 0 ? height / 2 : 2,
            borderBottomLeftRadius: index === 0 ? height / 2 : 2,
            borderTopRightRadius: index === segments.length - 1 ? height / 2 : 2,
            borderBottomRightRadius: index === segments.length - 1 ? height / 2 : 2,
          }}
        />
      ))}
    </View>
  );
}

export function SegmentLegend({ segments }: { segments: Array<Segment & { value: string }> }) {
  return (
    <View style={styles.legend}>
      {segments.map(segment => (
        <View key={segment.label} style={styles.legendItem}>
          <View style={styles.legendHead}>
            <View style={[styles.legendDot, { backgroundColor: segment.color }]} />
            <Txt token="note" tone="text2" numberOfLines={1}>
              {segment.label}
            </Txt>
          </View>
          <Txt token="subStrong">{segment.value}</Txt>
        </View>
      ))}
    </View>
  );
}

// ── Gráfica de evolución ─────────────────────────────────────────────────────

export interface SeriesPoint {
  /** Etiqueta del eje X; solo se rotulan algunas. */
  label: string;
  value: number;
}

/** Con un techo pequeño, redondear a enteros repetiría el mismo rótulo. */
function axisValue(value: number, max: number): string {
  const decimals = max >= 4 || value === 0 ? 0 : max >= 1 ? 1 : 2;
  return value.toFixed(decimals).replace('.', ',');
}

/** Redondea el techo del eje a un múltiplo legible (20, 40, 60 GB…). */
function niceCeiling(value: number): number {
  if (value <= 0) {
    return 1;
  }
  const magnitude = 10 ** Math.floor(Math.log10(value));
  const steps = [1, 2, 2.5, 5, 10];
  for (const step of steps) {
    const candidate = step * magnitude;
    if (candidate >= value) {
      return candidate;
    }
  }
  return 10 * magnitude;
}

/**
 * Línea de evolución con relleno degradado.
 *
 * El eje Y arranca en cero a propósito: la pantalla habla de espacio libre, y una
 * escala recortada exageraría variaciones de pocos GB.
 */
export function LineChart({
  points,
  unit,
  height = 150,
  width = 320,
}: {
  points: SeriesPoint[];
  /** Sufijo de las etiquetas del eje Y (`GB`). */
  unit: string;
  height?: number;
  width?: number;
}) {
  const theme = useTheme();

  const chart = useMemo(() => {
    if (points.length < 2) {
      return null;
    }
    // Hueco suficiente para un rótulo tipo «100 GB» sin que pise la zona de trazado.
    const axisWidth = 44;
    const bottomAxis = 20;
    const plotWidth = width - axisWidth;
    const plotHeight = height - bottomAxis;
    const max = niceCeiling(Math.max(...points.map(point => point.value)));

    const x = (index: number) => axisWidth + (index / (points.length - 1)) * plotWidth;
    const y = (value: number) => plotHeight - (value / max) * (plotHeight - 8);

    const line = points.map((point, index) => `${index === 0 ? 'M' : 'L'}${x(index).toFixed(1)},${y(point.value).toFixed(1)}`).join(' ');
    const area = `${line} L${x(points.length - 1).toFixed(1)},${plotHeight} L${x(0).toFixed(1)},${plotHeight} Z`;

    // Tres rótulos en el eje Y y cuatro en el X: más saturaría a 390 px de ancho.
    const yTicks = [0, max / 2, max].map(value => ({ value, y: y(value) }));
    const xTickStep = Math.max(1, Math.floor((points.length - 1) / 3));
    const xTicks = points
      .map((point, index) => ({ point, index }))
      .filter(({ index }) => index % xTickStep === 0 || index === points.length - 1);

    return { axisWidth, plotHeight, line, area, yTicks, xTicks, x, y, max };
  }, [points, height, width]);

  if (!chart) {
    return null;
  }

  const last = points[points.length - 1]!;

  return (
    <View>
      <Svg width={width} height={height}>
        <Defs>
          <LinearGradient id="evolution" x1="0" y1="0" x2="0" y2={chart.plotHeight}>
            <Stop offset="0" stopColor={theme.coral} stopOpacity={0.22} />
            <Stop offset="1" stopColor={theme.coral} stopOpacity={0} />
          </LinearGradient>
        </Defs>

        {chart.yTicks.map(tick => (
          <Path
            key={`grid-${tick.value}`}
            d={`M${chart.axisWidth},${tick.y.toFixed(1)} H${width}`}
            stroke={theme.lineSoft}
            strokeWidth={1}
          />
        ))}

        <Path d={chart.area} fill="url(#evolution)" />
        <Path
          d={chart.line}
          stroke={theme.coral}
          strokeWidth={2.2}
          fill="none"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
        <SvgCircle
          cx={chart.x(points.length - 1)}
          cy={chart.y(last.value)}
          r={4}
          fill={theme.coral}
          stroke={theme.surface}
          strokeWidth={2}
        />
      </Svg>

      {/* Rótulos como texto nativo: en SVG no heredan la tipografía de la app. */}
      <View style={[StyleSheet.absoluteFill, styles.axisLayer]} pointerEvents="none">
        {chart.yTicks.map(tick => (
          <View key={`y-${tick.value}`} style={[styles.yLabel, { top: tick.y - 7 }]}>
            <Txt token="note" tone="text3">
              {axisValue(tick.value, chart.max)} {unit}
            </Txt>
          </View>
        ))}
      </View>

      <View style={[styles.xAxis, { paddingLeft: chart.axisWidth }]}>
        {chart.xTicks.map(({ point, index }) => (
          <Txt key={`x-${index}`} token="note" tone="text3">
            {point.label}
          </Txt>
        ))}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  bar: {
    flexDirection: 'row',
    gap: 3,
    width: '100%',
  },
  barTrack: {
    width: '100%',
    borderRadius: radius.pill,
  },
  legend: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    gap: space.lg,
  },
  legendItem: {
    gap: 2,
    flexShrink: 1,
  },
  legendHead: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.sm,
  },
  legendDot: {
    width: 7,
    height: 7,
    borderRadius: 4,
  },
  axisLayer: {
    justifyContent: 'flex-start',
  },
  yLabel: {
    position: 'absolute',
    left: 0,
  },
  xAxis: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    marginTop: space.xs,
  },
});
