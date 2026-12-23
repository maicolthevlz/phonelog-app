import { ScrollView, StyleSheet, View } from 'react-native';
import { Chip } from '../components/Chip';
import { EnterView } from '../components/EnterView';
import { EventCard } from '../components/EventCard';
import { EventDetails } from '../components/EventDetails';
import { Panel } from '../components/Panel';
import { ScreenHeader } from '../components/ScreenHeader';
import { Timeline } from '../components/Timeline';
import { Mono } from '../components/Text';
import { color, space } from '../design/tokens';
import { useVariants } from '../design/variants';
import { changeDotColor } from '../design/visuals';
import { formatClock } from '../domain/format';
import type { ChangeFilter } from '../platform/types';
import { useApp } from '../state/AppStateProvider';
import { useChangesViewModel } from '../state/useAppModels';

/**
 * Pantalla de cambios: el historial completo, agrupado por bandejas temporales
 * (HOY · AYER · ESTA SEMANA) y filtrado por categoría.
 *
 * Tocar un cambio abre su ficha técnica: origen del dato, fecha conocida y confianza.
 */

const FILTERS: ChangeFilter[] = ['Todo', 'Apps', 'Espacio', 'Uso'];

export function ChangesScreen() {
  const { state, dispatch } = useApp();
  const view = useChangesViewModel(state.changesFilter);
  const variants = useVariants();

  return (
    <View style={styles.screen}>
      <ScreenHeader title="Cambios">
        <View style={styles.filters}>
          {FILTERS.map(filter => (
            <Chip
              key={filter}
              label={filter.toUpperCase()}
              active={state.changesFilter === filter}
              onPress={() => dispatch({ type: 'changes/filter', filter })}
            />
          ))}
        </View>
      </ScreenHeader>

      <ScrollView contentContainerStyle={styles.content}>
        <EnterView>
          {view.groups.map(group => (
            <View key={group.label} style={styles.group}>
              <Mono token="monoLabel" tone="faint2" style={styles.groupLabel}>
                {group.label}
              </Mono>
              <Timeline
                variant={variants.timeline}
                entries={group.changes.map(change => ({
                  id: change.id,
                  time: formatClock(change.at),
                  dotColor: changeDotColor(change),
                  magnitude: change.magnitude,
                  change,
                }))}
                renderItem={entry => (
                  <View>
                    <EventCard
                      event={entry.change}
                      variant={variants.eventCard}
                      opened={state.openChangeId === entry.change.id}
                      onToggle={() =>
                        dispatch({ type: 'changes/toggle', id: entry.change.id })
                      }
                    />
                    {state.openChangeId === entry.change.id ? (
                      <EventDetails event={entry.change} />
                    ) : null}
                  </View>
                )}
              />
            </View>
          ))}

          {view.groups.length === 0 ? (
            <Mono token="monoSm" tone="faint2">
              Ningún cambio con este filtro. Prueba con «Todo».
            </Mono>
          ) : null}

          {view.notice ? (
            <Panel dashed style={styles.notice}>
              <Mono token="monoSm" tone="faint2">
                {view.notice}
              </Mono>
            </Panel>
          ) : null}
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
  filters: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: space.sm + 2,
  },
  content: {
    paddingHorizontal: space.screen,
    paddingTop: space.sm,
    paddingBottom: space.xxl + 6,
  },
  group: {
    paddingTop: space.xl,
  },
  groupLabel: {
    paddingBottom: 12,
  },
  notice: {
    marginTop: space.xxl,
    padding: space.lg,
  },
});
