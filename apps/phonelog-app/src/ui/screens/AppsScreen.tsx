import { memo, useMemo, useState } from 'react';
import { FlatList, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { buildAppRows, rowDeltaLabel, type AppRow } from '../../domain/derive';
import { describeAge, formatBytes, isFactoryDate } from '../../domain/format';
import { useApp } from '../../state/AppStateProvider';
import { ChipRow, EmptyState, IconRow, ScreenHeader, SearchField, Txt } from '../components';
import { space, useTheme } from '../theme';

/**
 * Aplicaciones: lista (nunca cuadrícula) con buscador y filtros.
 *
 * Cada fila declara almacenamiento, variación y cuándo se observó el último cambio,
 * que es lo que distingue esta pantalla de un simple cajón de aplicaciones.
 */

const FILTERS = ['Todas', 'Actualizadas', 'Mayor uso'] as const;
type AppFilter = (typeof FILTERS)[number];

/** Las de relleno del escenario no aportan nada a la lista y la harían ilegible. */
function isNamed(row: AppRow): boolean {
  return !row.packageName.startsWith('com.demo.');
}

/**
 * Variación de la fila. `rowDeltaLabel` devuelve el número de versión en las
 * actualizaciones (`374.0`), que fuera de su contexto no se entiende; aquí se nombra
 * el tipo de cambio, como en la referencia («Actualizada», «Nueva»).
 */
function deltaLabel(row: AppRow): { text: string; accent: boolean } {
  switch (row.lastEvent?.kind) {
    case 'APP_UPDATED':
      return { text: 'Actualizada', accent: false };
    case 'APP_INSTALLED':
      return { text: 'Nueva', accent: true };
    default: {
      const text = rowDeltaLabel(row);
      return { text, accent: text.startsWith('+') };
    }
  }
}

const AppListRow = memo(function Row({
  row,
  now,
  onOpen,
}: {
  row: AppRow;
  now: string;
  onOpen: (packageName: string) => void;
}) {
  const delta = deltaLabel(row);
  return (
    <IconRow
      packageName={row.packageName}
      title={row.label}
      subtitle={
        <>
          <Txt token="sub" tone="text2">
            {row.sizeBytes === null ? 'Tamaño sin medir' : formatBytes(row.sizeBytes)}
          </Txt>
          {delta.text !== 'sin cambios' ? (
            <Txt token="subStrong" tone={delta.accent ? 'coral' : 'text2'}>
              {' · '}
              {delta.text}
            </Txt>
          ) : null}
        </>
      }
      meta={
        row.lastEvent
          ? `Último cambio: ${describeAge(row.lastEvent.at, now)}`
          : row.lastUpdateTime
            ? isFactoryDate(row.lastUpdateTime)
              ? 'Incluida con el sistema'
              : `Actualizada ${describeAge(row.lastUpdateTime, now)}`
            : 'Sin cambios observados'
      }
      onPress={() => onOpen(row.packageName)}
    />
  );
});

export function AppsScreen({
  onBack,
  onOpenApp,
}: {
  onBack: () => void;
  onOpenApp: (packageName: string) => void;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const { state } = useApp();
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<AppFilter>('Todas');

  const all = useMemo(
    () => buildAppRows(state.recent, state.changes).filter(isNamed),
    [state.recent, state.changes],
  );
  const rows = useMemo(() => {
    const searched = query.trim()
      ? all.filter(row => row.label.toLowerCase().includes(query.trim().toLowerCase()))
      : all;

    switch (filter) {
      case 'Actualizadas':
        return searched
          .filter(row => row.lastEvent?.kind === 'APP_UPDATED' || row.storageDeltaBytes !== null)
          .sort(
            (a, b) =>
              new Date(b.lastEvent?.at ?? b.lastUpdateTime ?? 0).getTime() -
              new Date(a.lastEvent?.at ?? a.lastUpdateTime ?? 0).getTime(),
          );
      case 'Mayor uso':
        return searched
          .filter(row => row.usageMillis !== null)
          .sort((a, b) => (b.usageMillis ?? 0) - (a.usageMillis ?? 0));
      case 'Todas':
      default:
        return [...searched].sort((a, b) => (b.sizeBytes ?? 0) - (a.sizeBytes ?? 0));
    }
  }, [all, query, filter]);

  // Las edades se cuentan por días: basta con la hora a la que se leyó el historial.
  const now = useMemo(() => new Date().toISOString(), [all]); // eslint-disable-line react-hooks/exhaustive-deps

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader
          title="Aplicaciones"
          subtitle="Explora cómo han cambiado."
          onBack={onBack}
        />
        <SearchField value={query} onChange={setQuery} placeholder="Buscar aplicación…" />
        <ChipRow options={FILTERS} value={filter} onChange={setFilter} />
      </View>

      <FlatList
        data={rows}
        keyExtractor={row => row.packageName}
        renderItem={({ item }) => <AppListRow row={item} now={now} onOpen={onOpenApp} />}
        initialNumToRender={12}
        windowSize={7}
        showsVerticalScrollIndicator={false}
        keyboardShouldPersistTaps="handled"
        contentContainerStyle={styles.list}
        ListEmptyComponent={
          <EmptyState
            message={
              query.trim()
                ? `Ninguna aplicación coincide con «${query.trim()}».`
                : 'No hay aplicaciones que mostrar con este filtro.'
            }
          />
        }
      />
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  head: {
    paddingHorizontal: space.screen,
    gap: space.lg,
    paddingBottom: space.lg,
  },
  list: {
    paddingBottom: space.xxxl,
    paddingHorizontal: space.screen,
  },
});
