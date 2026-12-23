import { Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { Chip } from '../components/Chip';
import { EnterView } from '../components/EnterView';
import { GlyphBadge } from '../components/GlyphBadge';
import { SearchField } from '../components/SearchField';
import { ScreenHeader } from '../components/ScreenHeader';
import { Mono, Sans } from '../components/Text';
import { color, hairline, space } from '../design/tokens';
import { changeIsAccent } from '../design/visuals';
import { formatBytes } from '../domain/format';
import { lastEventLabel, rowDeltaLabel } from '../domain/derive';
import type { AppSort } from '../platform/types';
import { useApp } from '../state/AppStateProvider';
import { useAppsViewModel } from '../state/useAppModels';

/**
 * Pantalla de apps: lo observado, con búsqueda y ordenación.
 *
 * La lista **no** son «todas las apps instaladas»: es lo que Android deja ver. El pie de
 * la lista lo dice explícitamente, porque es una diferencia que el usuario debe conocer.
 */

const SORTS: AppSort[] = ['recientes', 'almacenamiento', 'crecimiento', 'uso', 'actualizadas'];

export function AppsScreen() {
  const { state, dispatch } = useApp();
  const view = useAppsViewModel(state.appSort, state.appQuery);

  return (
    <View style={styles.screen}>
      <ScreenHeader title="Apps">
        <SearchField
          value={state.appQuery}
          onChangeText={query => dispatch({ type: 'apps/query', query })}
          placeholder={`Buscar entre ${view.observed} apps observadas`}
        />
        <ScrollView
          horizontal
          showsHorizontalScrollIndicator={false}
          contentContainerStyle={styles.sorts}
          style={styles.sortsScroll}
        >
          {SORTS.map(sort => (
            <Chip
              key={sort}
              label={sort}
              active={state.appSort === sort}
              onPress={() => dispatch({ type: 'apps/sort', sort })}
            />
          ))}
        </ScrollView>
      </ScreenHeader>

      <ScrollView contentContainerStyle={styles.content}>
        <EnterView>
          {view.filtered.map(row => (
            <Pressable
              key={row.packageName}
              accessibilityRole="button"
              onPress={() => dispatch({ type: 'apps/open', packageName: row.packageName })}
              style={({ pressed }) => [styles.row, pressed && styles.rowPressed]}
            >
              <GlyphBadge text={row.initial} size={38} />
              <View style={styles.rowBody}>
                <View style={styles.rowTop}>
                  <Sans token="bodyStrong" tone="text" style={styles.name} numberOfLines={1}>
                    {row.label}
                  </Sans>
                  <Mono token="mono13" tone="text3">
                    {formatBytes(row.sizeBytes)}
                  </Mono>
                </View>
                <View style={styles.rowBottom}>
                  <Mono token="monoXs" tone="faint2" style={styles.lastEvent} numberOfLines={1}>
                    {lastEventLabel(row)}
                  </Mono>
                  <Mono
                    token="monoXs"
                    tone={row.lastEvent && changeIsAccent(row.lastEvent) ? 'brass' : 'faint2'}
                  >
                    {rowDeltaLabel(row)}
                  </Mono>
                </View>
              </View>
            </Pressable>
          ))}

          {view.filtered.length === 0 ? (
            <Mono token="monoSm" tone="faint2">
              Ninguna app observada coincide con «{state.appQuery}».
            </Mono>
          ) : null}

          <Mono token="monoXs" tone="muted" style={styles.footer}>
            Android limita qué aplicaciones puede observar PHONELOG. Esta lista contiene las
            apps visibles para el dispositivo, no necesariamente todas las instaladas.
          </Mono>
        </EnterView>
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    backgroundColor: color.bg,
  },
  sortsScroll: {
    marginTop: space.md,
    marginHorizontal: -space.screen,
  },
  sorts: {
    flexDirection: 'row',
    gap: space.sm + 2,
    paddingHorizontal: space.screen,
    paddingBottom: 2,
  },
  content: {
    paddingHorizontal: space.screen,
    paddingTop: space.sm,
    paddingBottom: space.xxl + 6,
  },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    paddingVertical: space.lg,
    minHeight: 44,
    borderBottomWidth: hairline,
    borderBottomColor: color.lineSoft,
  },
  rowPressed: {
    backgroundColor: color.surfacePressed,
  },
  rowBody: {
    flex: 1,
    minWidth: 0,
  },
  rowTop: {
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'space-between',
    gap: space.md,
  },
  name: {
    flex: 1,
  },
  rowBottom: {
    marginTop: 5,
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'space-between',
    gap: space.md,
  },
  lastEvent: {
    flex: 1,
  },
  footer: {
    marginTop: space.xl,
  },
});
