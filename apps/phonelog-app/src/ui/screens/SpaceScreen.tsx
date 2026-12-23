import { useState } from 'react';
import { ScrollView, StyleSheet, View, type LayoutChangeEvent } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatBytes } from '../../domain/format';
import { LineChart, SegmentLegend, SegmentedBar } from '../charts';
import { Card, ChipRow, EmptyState, ScreenHeader, Txt } from '../components';
import { formatCapacity, SPACE_PERIODS, useSpaceModel, type SpacePeriod } from '../model';
import { space, useTheme } from '../theme';

/**
 * Espacio: cuánto queda, en qué se reparte lo ocupado y cómo ha evolucionado.
 *
 * El reparto distingue lo que Android deja medir app por app de lo que no: «Sistema» y
 * «Otros» son el resto no atribuible, no una estimación disfrazada de dato.
 */

export function SpaceScreen({ onBack }: { onBack: () => void }) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const [period, setPeriod] = useState<SpacePeriod>('7 días');
  const model = useSpaceModel(period);

  // El ancho sale de medir el hueco real de la tarjeta, no del viewport: la ventana del
  // navegador no dice nada del ancho disponible dentro de una tarjeta con márgenes.
  const [chartWidth, setChartWidth] = useState(0);
  const measure = (event: LayoutChangeEvent) =>
    setChartWidth(Math.round(event.nativeEvent.layout.width));

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader title="Espacio" subtitle="Cómo se reparte y cómo evoluciona." onBack={onBack} />
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={styles.body}>
        {!model ? (
          <EmptyState message="El dispositivo no ha declarado su almacenamiento." />
        ) : (
          <>
            <Card>
              <Txt token="note" tone="text2">
                Espacio del dispositivo
              </Txt>
              <Txt token="hero" style={styles.free}>
                {formatBytes(model.freeBytes)}
              </Txt>
              <Txt token="sub" tone="text2">
                libres de {formatCapacity(model.totalBytes)}
              </Txt>

              <View style={styles.bar}>
                <SegmentedBar
                  segments={[
                    { label: 'Aplicaciones', bytes: model.appsBytes, color: theme.coral },
                    {
                      label: 'No atribuible',
                      bytes: model.unaccountedBytes,
                      color: theme.blue.fg,
                    },
                  ]}
                />
              </View>

              <SegmentLegend
                segments={[
                  {
                    label: 'Aplicaciones',
                    bytes: model.appsBytes,
                    color: theme.coral,
                    value: model.appsUnmeasured ? 'sin medir' : formatBytes(model.appsBytes),
                  },
                  {
                    label: 'No atribuible',
                    bytes: model.unaccountedBytes,
                    color: theme.blue.fg,
                    value: formatBytes(model.unaccountedBytes),
                  },
                ]}
              />

              {/* Decir de qué está hecha la parte gruesa importa: sin esta línea, «no
                  atribuible» parece un fallo de la app en vez de un límite de Android. */}
              <Txt token="note" tone="text3" style={styles.caveat}>
                {model.appsUnmeasured
                  ? 'Sin Acceso de uso, Android no deja medir el tamaño de cada app: todo lo ocupado queda sin atribuir.'
                  : 'Lo no atribuible incluye el sistema, fotos, descargas y la caché compartida. Android no desglosa esa parte para una app de terceros.'}
              </Txt>
            </Card>

            <Card style={styles.evolution}>
              <View style={styles.evolutionHead}>
                <Txt token="h2">Evolución</Txt>
                <Txt token="note" tone="text3">
                  espacio libre
                </Txt>
              </View>

              <ChipRow
                options={SPACE_PERIODS}
                value={period}
                onChange={setPeriod}
                style={styles.periods}
              />

              <View onLayout={measure}>
                {model.series.length < 2 ? (
                  <EmptyState message="Aún no hay suficientes capturas para dibujar la evolución." />
                ) : chartWidth > 0 ? (
                  <LineChart points={model.series} unit="GB" width={chartWidth} height={158} />
                ) : null}
              </View>

              {model.coveredDays < 2 ? null : (
                <Txt token="note" tone="text3" style={styles.coverage}>
                  {model.coveredDays} capturas en este periodo
                </Txt>
              )}
            </Card>
          </>
        )}
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  head: {
    paddingHorizontal: space.screen,
    paddingBottom: space.lg,
  },
  body: {
    paddingHorizontal: space.screen,
    paddingBottom: space.xxxl,
    gap: space.lg,
  },
  free: {
    marginTop: space.xs,
  },
  bar: {
    marginTop: space.xl,
    marginBottom: space.lg,
  },
  caveat: {
    marginTop: space.lg,
    lineHeight: 18,
  },
  evolution: {
    gap: space.lg,
  },
  evolutionHead: {
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'space-between',
  },
  periods: {
    flexGrow: 0,
  },
  coverage: {
    marginTop: space.xs,
  },
});
