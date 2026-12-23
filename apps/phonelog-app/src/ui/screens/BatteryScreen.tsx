import { useState } from 'react';
import { ScrollView, StyleSheet, View, type LayoutChangeEvent } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatObservedAt } from '../../domain/format';
import { LineChart } from '../charts';
import { Card, ChipRow, EmptyState, ScreenHeader, Txt } from '../components';
import { EventTile } from '../icons/AppIcon';
import { UiIcon } from '../icons/UiIcon';
import { SPACE_PERIODS, useBatteryModel, type SpacePeriod } from '../model';
import { space, useTheme } from '../theme';

/**
 * Batería: el estado actual y la evolución **que PHONELOG registró**.
 *
 * El límite que gobierna toda la pantalla: Android no da histórico de batería a las apps
 * de terceros. `BatteryManager` responde cómo está la batería *ahora*; no existe una API
 * que devuelva la curva de las últimas semanas. Lo que se dibuja aquí son las lecturas de
 * las capturas propias, con sus huecos, y la pantalla lo dice en lugar de presentarlo
 * como si fuera la curva real del sistema.
 */

function Stat({
  icon,
  label,
  value,
  note,
}: {
  icon: 'battery' | 'clock' | 'history';
  label: string;
  value: string;
  note?: string;
}) {
  const theme = useTheme();
  return (
    <View style={styles.stat}>
      <EventTile size={32} bg={theme.grey.bg}>
        <UiIcon name={icon} size={16} color={theme.text2} strokeWidth={2} />
      </EventTile>
      <View style={styles.statBody}>
        <Txt token="note" tone="text2">
          {label}
        </Txt>
        <Txt token="rowTitle">{value}</Txt>
        {note ? (
          <Txt token="note" tone="text3">
            {note}
          </Txt>
        ) : null}
      </View>
    </View>
  );
}

export function BatteryScreen({ onBack }: { onBack: () => void }) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const [period, setPeriod] = useState<SpacePeriod>('7 días');
  const model = useBatteryModel(period);

  const [chartWidth, setChartWidth] = useState(0);
  const measure = (event: LayoutChangeEvent) =>
    setChartWidth(Math.round(event.nativeEvent.layout.width));

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader
          title="Batería"
          subtitle="Lo que Android deja observar, y cómo ha ido cambiando."
          onBack={onBack}
        />
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={styles.body}>
        {!model || model.levelPercent === null ? (
          <EmptyState message="El dispositivo no ha declarado el estado de su batería." />
        ) : (
          <>
            <Card>
              <Txt token="note" tone="text2">
                Nivel observado
              </Txt>
              <View style={styles.levelRow}>
                <Txt token="hero">{model.levelPercent}%</Txt>
                {model.charging ? (
                  <View style={[styles.chargingPill, { backgroundColor: theme.green.bg }]}>
                    <UiIcon name="battery" size={14} color={theme.green.fg} strokeWidth={2.2} />
                    <Txt token="noteStrong" style={{ color: theme.green.fg }}>
                      Cargando
                    </Txt>
                  </View>
                ) : null}
              </View>
              {model.observedAt ? (
                <Txt token="sub" tone="text2">
                  Observado el {formatObservedAt(model.observedAt)}
                </Txt>
              ) : null}
            </Card>

            <Card style={styles.stats}>
              <Stat
                icon="history"
                label="Ciclos de carga"
                value={model.cycleCount === null ? 'No disponible' : String(model.cycleCount)}
                note={
                  model.cycleCount === null
                    ? 'Este teléfono no declara el contador (requiere Android 14+ y soporte del fabricante).'
                    : undefined
                }
              />
              <View style={[styles.divider, { backgroundColor: theme.line }]} />
              <Stat
                icon="battery"
                label="Capturas con carga conectada"
                value={
                  model.readings.length === 0
                    ? '—'
                    : `${model.chargingCount} de ${model.readings.length}`
                }
              />
              {model.largestDrop !== null ? (
                <>
                  <View style={[styles.divider, { backgroundColor: theme.line }]} />
                  <Stat
                    icon="clock"
                    label="Mayor bajada entre dos capturas"
                    value={`${model.largestDrop.percent}% en ${model.largestDrop.hours < 1 ? 'menos de 1 h' : `${Math.round(model.largestDrop.hours)} h`}`}
                    note={`Observada el ${formatObservedAt(model.largestDrop.at)}. Es la diferencia entre dos capturas, no un consumo medido por el sistema.`}
                  />
                </>
              ) : null}
            </Card>

            <Card style={styles.evolution}>
              <View style={styles.evolutionHead}>
                <Txt token="h2">Evolución</Txt>
                <Txt token="note" tone="text3">
                  nivel observado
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
                  <EmptyState message="Hacen falta al menos dos capturas con batería observada para dibujar la evolución." />
                ) : chartWidth > 0 ? (
                  <LineChart points={model.series} unit="%" width={chartWidth} height={158} />
                ) : null}
              </View>

              {model.readings.length > 0 ? (
                <Txt token="note" tone="text3" style={styles.coverage}>
                  {model.readings.length}{' '}
                  {model.readings.length === 1 ? 'lectura' : 'lecturas'} en este periodo
                </Txt>
              ) : null}
            </Card>

            <Card style={styles.limits}>
              <View style={styles.limitsHead}>
                <EventTile size={28} bg={theme.grey.bg}>
                  <UiIcon name="shieldCheck" size={15} color={theme.grey.fg} strokeWidth={2} />
                </EventTile>
                <Txt token="rowTitle">Lo que esta pantalla no puede decir</Txt>
              </View>
              <Txt token="note" tone="text2" style={styles.limit}>
                · Android no da a las apps el histórico de batería del sistema: la curva de
                arriba son las lecturas de las capturas de PHONELOG, no la del teléfono.
              </Txt>
              <Txt token="note" tone="text2" style={styles.limit}>
                · Entre dos capturas el nivel pudo subir y bajar varias veces sin que se
                observara.
              </Txt>
              <Txt token="note" tone="text2" style={styles.limit}>
                · No se puede atribuir consumo a una aplicación concreta: eso exigiría
                permisos del sistema que PHONELOG no pide.
              </Txt>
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
  levelRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    marginTop: space.xs,
  },
  chargingPill: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.xs,
    paddingHorizontal: space.md,
    paddingVertical: 4,
    borderRadius: 999,
  },
  stats: {
    paddingVertical: space.sm,
  },
  stat: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    gap: space.lg,
    paddingVertical: space.md,
  },
  statBody: {
    flex: 1,
    gap: 1,
  },
  divider: {
    height: StyleSheet.hairlineWidth,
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
  limits: {
    gap: space.sm,
  },
  limitsHead: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
    marginBottom: space.xs,
  },
  limit: {
    lineHeight: 19,
  },
});
