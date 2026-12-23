import { useMemo } from 'react';
import { ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { buildAppRows } from '../../domain/derive';
import { formatBytes, formatDuration, formatObservedAt, isFactoryDate } from '../../domain/format';
import type { ChangeEvent } from '../../platform/types';
import { useApp } from '../../state/AppStateProvider';
import { Card, EmptyState, ScreenHeader, Txt } from '../components';
import { AppIcon } from '../icons/AppIcon';
import { Timeline } from '../Timeline';
import { space, useTheme } from '../theme';

/**
 * Detalle de una aplicación: ficha, métricas observadas y su propia línea temporal.
 *
 * Una métrica que Android no entrega se declara «no disponible»; nunca se rellena con
 * un cero, que se leería como un dato real.
 */

export function AppDetailScreen({
  packageName,
  onBack,
  onSelectEvent,
}: {
  packageName: string;
  onBack: () => void;
  onSelectEvent: (event: ChangeEvent) => void;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const { state } = useApp();

  const row = useMemo(
    () => buildAppRows(state.recent, state.changes).find(r => r.packageName === packageName),
    [state.recent, state.changes, packageName],
  );

  const events = useMemo(
    () =>
      state.changes
        .filter(event => event.packageName === packageName)
        .sort((a, b) => new Date(b.at).getTime() - new Date(a.at).getTime()),
    [state.changes, packageName],
  );

  if (!row) {
    return (
      <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
        <View style={styles.head}>
          <ScreenHeader title="Aplicación" onBack={onBack} />
        </View>
        <EmptyState message="Esa aplicación ya no se observa en la última captura." />
      </View>
    );
  }

  const facts: Array<{ label: string; value: string }> = [
    { label: 'Almacenamiento', value: formatBytes(row.sizeBytes) },
    {
      label: 'Variación',
      value: row.storageDeltaBytes === null ? 'sin cambios' : formatBytes(row.storageDeltaBytes),
    },
    {
      label: 'Uso del día',
      value: row.usageMillis === null ? 'no disponible' : formatDuration(row.usageMillis),
    },
    { label: 'Versión', value: row.versionName ?? 'no disponible' },
    {
      label: 'Última actualización',
      value: !row.lastUpdateTime
        ? 'no disponible'
        : isFactoryDate(row.lastUpdateTime)
          ? 'incluida con el sistema'
          : formatObservedAt(row.lastUpdateTime, false),
    },
  ];

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader title={row.label} onBack={onBack} />
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={styles.body}>
        <Card style={styles.identity}>
          <AppIcon packageName={row.packageName} label={row.label} size={52} />
          <View style={styles.identityBody}>
            <Txt token="h2">{row.label}</Txt>
            <Txt token="note" tone="text3" numberOfLines={1}>
              {row.packageName}
            </Txt>
          </View>
        </Card>

        <Card style={styles.facts}>
          {facts.map((fact, index) => (
            <View
              key={fact.label}
              style={[
                styles.fact,
                index > 0
                  ? { borderTopWidth: StyleSheet.hairlineWidth, borderTopColor: theme.line }
                  : null,
              ]}
            >
              <Txt token="sub" tone="text2">
                {fact.label}
              </Txt>
              <Txt token="subStrong">{fact.value}</Txt>
            </View>
          ))}
        </Card>

        <Txt token="h2" style={styles.timelineTitle}>
          Cambios observados
        </Txt>
        {events.length === 0 ? (
          <EmptyState message="Sin cambios observados para esta aplicación." />
        ) : (
          <Timeline events={events} onSelect={onSelectEvent} />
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
  identity: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.xl,
  },
  identityBody: {
    flex: 1,
    gap: 2,
  },
  facts: {
    marginTop: space.lg,
    paddingVertical: space.xs,
  },
  fact: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: space.xl,
    paddingVertical: space.lg,
  },
  timelineTitle: {
    marginTop: space.xxl,
  },
});
