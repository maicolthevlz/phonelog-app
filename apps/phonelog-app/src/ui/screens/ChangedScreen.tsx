import { useMemo, useState } from 'react';
import { ActivityIndicator, FlatList, ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { daysBetween, formatBytes, formatDuration, formatLongDate, formatObservedAt } from '../../domain/format';
import type { ChangeEvent, SnapshotHead } from '../../platform/types';
import { useApp } from '../../state/AppStateProvider';
import { useComparison } from '../../state/useEngines';
import { Card, EmptyState, Press, ScreenHeader, Txt } from '../components';
import { AppIcon, EventTile } from '../icons/AppIcon';
import { UiIcon, type UiIconName } from '../icons/UiIcon';
import { categoryAccent, describeEvent, eventVisual, useAppLabels } from '../model';
import { radius, space, useTheme, type Accent } from '../theme';

/**
 * «¿Qué cambió?»: comparación entre dos momentos cualesquiera del historial.
 *
 * Los dos extremos son snapshots reales, no fechas libres: solo se puede comparar
 * contra algo que de verdad se observó.
 */

const MINUS = '−';

/** Alto fijo: permite abrir la lista en la fecha elegida sin medir las anteriores. */
const PICKER_ROW = 48;

interface Row {
  label: string;
  icon: UiIconName;
  accent: (theme: ReturnType<typeof useTheme>) => Accent;
  from: string;
  to: string;
  delta: string | null;
  /**
   * Si los dos extremos son observables.
   *
   * Separa «no cambió» de «no se puede comparar», que antes se dibujaban igual: un tramo
   * que empezaba sin acceso de uso y terminaba con él mostraba «no disponible → 1 min» y
   * al lado la palabra **igual**, que es justo lo contrario de lo que había pasado.
   */
  comparable: boolean;
  /** El coral marca la variación que merece atención. */
  highlight: boolean;
}

function buildRows(from: SnapshotHead, to: SnapshotHead): Row[] {
  const freeFrom = from.storage?.freeBytes ?? null;
  const freeTo = to.storage?.freeBytes ?? null;
  const freeDelta = freeFrom !== null && freeTo !== null ? freeTo - freeFrom : null;

  const usageFrom = from.usageMillis;
  const usageTo = to.usageMillis;

  const appsDelta = to.appCount - from.appCount;

  return [
    {
      label: 'Aplicaciones',
      icon: 'apps',
      accent: theme => theme.grey,
      from: String(from.appCount),
      to: String(to.appCount),
      delta: appsDelta === 0 ? null : `${appsDelta > 0 ? '+' : MINUS}${Math.abs(appsDelta)}`,
      // El inventario siempre tiene las dos puntas: una lista vacía sigue siendo una lista.
      comparable: true,
      highlight: appsDelta !== 0,
    },
    {
      label: 'Espacio libre',
      icon: 'storage',
      accent: theme => theme.green,
      from: formatBytes(freeFrom),
      to: formatBytes(freeTo),
      delta:
        freeDelta === null || freeDelta === 0
          ? null
          : `${freeDelta > 0 ? '+' : MINUS}${formatBytes(Math.abs(freeDelta))}`,
      comparable: freeFrom !== null && freeTo !== null,
      highlight: freeDelta !== null && freeDelta < 0,
    },
    {
      // Cada captura mide el tramo desde la anterior, y duran distinto: se enseñan sin restarlos.
      label: 'Uso desde la captura previa',
      icon: 'clock',
      accent: theme => theme.blue,
      from: formatDuration(usageFrom),
      to: formatDuration(usageTo),
      delta: null,
      comparable: false,
      highlight: false,
    },
  ];
}

function Endpoint({
  caption,
  snapshot,
  open,
  onToggle,
}: {
  caption: string;
  snapshot: SnapshotHead;
  open: boolean;
  onToggle: () => void;
}) {
  const theme = useTheme();
  return (
    <Press onPress={onToggle} accessibilityLabel={`${caption}: ${formatLongDate(snapshot.capturedAt)}`}>
      <View
        style={[
          styles.endpoint,
          { backgroundColor: theme.surface, borderColor: open ? theme.coral : 'transparent' },
        ]}
      >
        <Txt token="note" tone="text3">
          {caption}
        </Txt>
        <Txt token="bodyStrong" numberOfLines={1}>
          {formatLongDate(snapshot.capturedAt)}
        </Txt>
      </View>
    </Press>
  );
}

export function ChangedScreen({
  onBack,
  onSelectEvent,
}: {
  onBack: () => void;
  onSelectEvent: (event: ChangeEvent) => void;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const { state } = useApp();
  const { heads: snapshots } = state;
  const labels = useAppLabels();

  const lastIndex = snapshots.length - 1;
  // `null` = «aún no elegido»: los extremos por defecto se resuelven en cada render, no
  // se congelan en el montaje. Al montar, las capturas todavía están cargando y
  // cualquier índice fijado entonces apuntaría fuera del array para siempre.
  const [pickedFrom, setPickedFrom] = useState<number | null>(null);
  const [pickedTo, setPickedTo] = useState<number | null>(null);
  const [picking, setPicking] = useState<'from' | 'to' | null>(null);

  const fromIndex = Math.min(pickedFrom ?? Math.max(0, lastIndex - 13), Math.max(0, lastIndex));
  const toIndex = Math.min(pickedTo ?? lastIndex, Math.max(0, lastIndex));

  const from = snapshots[fromIndex];
  const to = snapshots[toIndex];

  const rows = useMemo(() => (from && to ? buildRows(from, to) : []), [from, to]);

  // La comparación la resuelve `ComparisonEngine` en el dispositivo: él decide qué captura
  // vale para cada extremo, cuánto del tramo se observó de verdad y qué no puede afirmar.
  const comparison = useComparison(from?.capturedAt ?? null, to?.capturedAt ?? null);

  const highlights = useMemo(() => {
    const events = comparison.data?.events ?? [];
    return [...events]
      .sort(
        (a, b) => b.magnitude - a.magnitude || new Date(b.at).getTime() - new Date(a.at).getTime(),
      )
      .slice(0, 5);
  }, [comparison.data]);

  if (!from || !to) {
    return (
      <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
        <View style={styles.head}>
          <ScreenHeader title="¿Qué cambió?" onBack={onBack} />
        </View>
        <EmptyState message="Hacen falta al menos dos capturas para comparar." />
      </View>
    );
  }

  const swap = () => {
    setPickedFrom(toIndex);
    setPickedTo(fromIndex);
  };

  const span = daysBetween(from.capturedAt, to.capturedAt);

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader
          title="¿Qué cambió?"
          subtitle="Compara dos momentos de tu teléfono."
          onBack={onBack}
        />
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={styles.body}>
        <View style={styles.endpoints}>
          <Endpoint
            caption="Desde"
            snapshot={from}
            open={picking === 'from'}
            onToggle={() => setPicking(picking === 'from' ? null : 'from')}
          />
          <Press onPress={swap} accessibilityLabel="Intercambiar las fechas">
            <View style={[styles.swap, { backgroundColor: theme.coralAccent.bg }]}>
              <UiIcon name="swap" size={18} color={theme.coral} strokeWidth={2.2} />
            </View>
          </Press>
          <Endpoint
            caption="Hasta"
            snapshot={to}
            open={picking === 'to'}
            onToggle={() => setPicking(picking === 'to' ? null : 'to')}
          />
        </View>

        {picking ? (
          <Card style={styles.picker} padded={false}>
            {/* Con un año de historial son más de mil fechas: solo se montan las visibles. */}
            <FlatList
              data={snapshots}
              keyExtractor={snapshot => snapshot.id}
              extraData={picking === 'from' ? fromIndex : toIndex}
              style={styles.pickerScroll}
              nestedScrollEnabled
              initialScrollIndex={picking === 'from' ? fromIndex : toIndex}
              getItemLayout={(_, index) => ({ length: PICKER_ROW, offset: PICKER_ROW * index, index })}
              renderItem={({ item: snapshot, index }) => {
                const selected = index === (picking === 'from' ? fromIndex : toIndex);
                return (
                  <Press
                    accessibilityLabel={formatObservedAt(snapshot.capturedAt)}
                    selected={selected}
                    onPress={() => {
                      if (picking === 'from') {
                        setPickedFrom(index);
                      } else {
                        setPickedTo(index);
                      }
                      setPicking(null);
                    }}
                  >
                    <View
                      style={[
                        styles.pickerRow,
                        selected ? { backgroundColor: theme.coralSoft } : null,
                      ]}
                    >
                      <Txt token="body" tone={selected ? 'coral' : 'text'} numberOfLines={1}>
                        {formatObservedAt(snapshot.capturedAt)}
                      </Txt>
                      {selected ? (
                        <UiIcon name="check" size={16} color={theme.coral} strokeWidth={2.4} />
                      ) : null}
                    </View>
                  </Press>
                );
              }}
            />
          </Card>
        ) : null}

        <Card style={styles.comparison}>
          {rows.map((row, index) => {
            const accent = row.accent(theme);
            return (
              <View
                key={row.label}
                style={[
                  styles.comparisonRow,
                  index > 0 ? { borderTopWidth: StyleSheet.hairlineWidth, borderTopColor: theme.line } : null,
                ]}
              >
                <EventTile size={32} bg={accent.bg}>
                  <UiIcon name={row.icon} size={17} color={accent.fg} strokeWidth={2} />
                </EventTile>
                <View style={styles.comparisonBody}>
                  <Txt token="note" tone="text2">
                    {row.label}
                  </Txt>
                  <View style={styles.comparisonValues}>
                    <Txt token="subStrong" tone="text2">
                      {row.from}
                    </Txt>
                    <UiIcon name="chevronRight" size={13} color={theme.text3} strokeWidth={2.4} />
                    <Txt token="subStrong">{row.to}</Txt>
                  </View>
                </View>
                {row.delta ? (
                  <Txt token="subStrong" tone={row.highlight ? 'coral' : 'text2'}>
                    {row.delta}
                  </Txt>
                ) : (
                  <Txt token="note" tone="text3">
                    {row.comparable ? 'igual' : 'sin comparar'}
                  </Txt>
                )}
              </View>
            );
          })}
        </Card>

        {/* Lo que el motor no puede afirmar se dice antes de las cifras, no después:
            leer «no cambió nada» sin saber que faltan capturas induce a error. */}
        {comparison.data !== null && comparison.data.limitations.length > 0 ? (
          <Card style={styles.limitations}>
            <View style={styles.limitationsHead}>
              <EventTile size={28} bg={theme.grey.bg}>
                <UiIcon name="shieldCheck" size={15} color={theme.grey.fg} strokeWidth={2} />
              </EventTile>
              <Txt token="rowTitle" style={styles.limitationsTitle}>
                Lo que esta comparación no puede afirmar
              </Txt>
            </View>
            {comparison.data.limitations.map(limitation => (
              <Txt key={limitation} token="note" tone="text2" style={styles.limitation}>
                · {limitation}
              </Txt>
            ))}
          </Card>
        ) : null}

        <Txt token="h2" style={styles.highlightsTitle}>
          Principales cambios
        </Txt>
        <Txt token="note" tone="text3">
          {span === 0 ? 'En el mismo día' : `En ${span} ${span === 1 ? 'día' : 'días'}`}
          {comparison.data !== null && !comparison.data.coverage.exact
            ? ' · fechas ajustadas a las capturas más cercanas'
            : ''}
        </Txt>

        {comparison.loading && comparison.data === null ? (
          <View style={styles.loading}>
            <ActivityIndicator color={theme.coral} />
          </View>
        ) : comparison.error !== null ? (
          <EmptyState message={comparison.error} />
        ) : highlights.length === 0 ? (
          <EmptyState message="No se observó ningún cambio entre esas dos fechas." />
        ) : (
          <Card style={styles.highlights} padded={false}>
            {highlights.map((event, index) => {
              const visual = eventVisual(event);
              const accent = categoryAccent(visual.category, theme);
              const copy = describeEvent(
                event,
                event.packageName ? labels.get(event.packageName) : undefined,
              );
              return (
                <Press
                  key={event.id}
                  onPress={() => onSelectEvent(event)}
                  accessibilityLabel={`${copy.headline}. ${copy.detail}`}
                >
                  <View
                    style={[
                      styles.highlightRow,
                      index > 0
                        ? { borderTopWidth: StyleSheet.hairlineWidth, borderTopColor: theme.line }
                        : null,
                    ]}
                  >
                    {visual.packageName ? (
                      <AppIcon packageName={visual.packageName} label={copy.headline} size={32} />
                    ) : (
                      <EventTile size={32} bg={accent.bg}>
                        <UiIcon
                          name={visual.glyph ?? 'package'}
                          size={16}
                          color={accent.fg}
                          strokeWidth={2}
                        />
                      </EventTile>
                    )}
                    <View style={styles.highlightBody}>
                      <Txt token="rowTitle" numberOfLines={1}>
                        {copy.headline}
                      </Txt>
                      <Txt
                        token="sub"
                        tone={event.magnitude === 3 ? 'coral' : 'text2'}
                        numberOfLines={1}
                      >
                        {copy.detail}
                      </Txt>
                    </View>
                    <UiIcon name="chevronRight" size={17} color={theme.text3} strokeWidth={2} />
                  </View>
                </Press>
              );
            })}
          </Card>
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
  },
  endpoints: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
  },
  endpoint: {
    flex: 1,
    borderRadius: radius.md,
    borderWidth: 1.5,
    paddingHorizontal: space.lg,
    paddingVertical: space.lg,
    gap: 1,
  },
  swap: {
    width: 38,
    height: 38,
    borderRadius: radius.pill,
    alignItems: 'center',
    justifyContent: 'center',
  },
  picker: {
    marginTop: space.md,
  },
  pickerScroll: {
    maxHeight: 220,
  },
  pickerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: space.xl,
    height: PICKER_ROW,
  },
  comparison: {
    marginTop: space.lg,
    paddingVertical: space.xs,
  },
  comparisonRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    paddingVertical: space.lg,
  },
  comparisonBody: {
    flex: 1,
    gap: 1,
  },
  comparisonValues: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.sm,
  },
  highlightsTitle: {
    marginTop: space.xxl,
  },
  highlights: {
    marginTop: space.md,
  },
  highlightRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    paddingHorizontal: space.xl,
    paddingVertical: space.lg,
  },
  highlightBody: {
    flex: 1,
    gap: 1,
  },
  limitations: {
    marginTop: space.xl,
    gap: space.sm,
  },
  limitationsTitle: {
    flex: 1,
  },
  limitationsHead: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
    marginBottom: space.xs,
  },
  limitation: {
    lineHeight: 19,
  },
  loading: {
    paddingVertical: space.xxxl,
    alignItems: 'center',
  },
});
