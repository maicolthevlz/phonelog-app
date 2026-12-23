import { Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { BeforeAfter } from '../components/BeforeAfter';
import { EnterView } from '../components/EnterView';
import { LinkText } from '../components/Link';
import { Panel } from '../components/Panel';
import { ScreenHeader } from '../components/ScreenHeader';
import { Mono, Sans } from '../components/Text';
import { color, hairline, space } from '../design/tokens';
import { useVariants } from '../design/variants';
import { useApp } from '../state/AppStateProvider';
import { useCompareViewModel } from '../state/useAppModels';

/**
 * «¿Qué cambió desde…?»: comparación entre un momento del historial y ahora.
 *
 * Dos pasos: elegir momento (o marcar el propio punto de referencia) y ver el resultado.
 * El resultado se cierra con dos avisos honestos: PHONELOG no puede afirmar causalidad y
 * declara lo que **no** observa.
 */

export function CompareScreen() {
  const { state, dispatch, latestCapturedAt } = useApp();
  const view = useCompareViewModel(state.compareFromId);
  const variants = useVariants();

  const marker = state.marker;
  const markerLabel = marker
    ? `«${marker.label}» · marcado en el estado guardado`
    : 'Marcar este momento como punto de referencia';

  return (
    <View style={styles.screen}>
      <ScreenHeader title="¿Qué cambió desde…?">
        <Sans token="sub" tone="faint">
          {view.model
            ? 'Comparación con el último estado observado.'
            : 'Elige un momento. PHONELOG comparará ese estado con el actual.'}
        </Sans>
      </ScreenHeader>

      <ScrollView contentContainerStyle={styles.content}>
        <EnterView style={styles.enter}>
          {view.model && view.selected ? (
            <>
              <LinkText label="Otro momento" glyph="←" onPress={() => dispatch({ type: 'compare/back' })} />

              <BeforeAfter
                variant={variants.compare}
                fromLabel={view.selected.label.toUpperCase()}
                before={view.model.before}
                after={view.model.after}
                pairs={view.model.pairs}
              />

              <View style={styles.groups}>
                <Mono token="monoLabel" tone="faint2">
                  ENTRE AMBOS MOMENTOS
                </Mono>
                {view.model.eventCount === 0 ? (
                  <Sans token="sub" tone="dim">
                    No se observaron cambios entre esos dos momentos.
                  </Sans>
                ) : null}
                {view.model.groups.map(group => (
                  <View key={group.label}>
                    <View style={styles.groupHead}>
                      <Sans token="bodyStrong" tone="text">
                        {group.label}
                      </Sans>
                      <Mono token="monoXs" tone="faint2">
                        {group.summary}
                      </Mono>
                    </View>
                    {group.rows.map((row, index) => (
                      <View key={`${group.label}-${index}`} style={styles.groupRow}>
                        <Sans token="sub" tone="text2" style={styles.groupRowLabel}>
                          {row.label}
                        </Sans>
                        <Mono token="mono13" tone={row.accent ? 'brass' : 'dim'}>
                          {row.delta}
                        </Mono>
                      </View>
                    ))}
                  </View>
                ))}
              </View>

              <Panel inset>
                <Sans token="note" tone="dim">
                  Estos cambios ocurrieron durante el mismo periodo. PHONELOG no puede
                  determinar si alguno causó otro.
                </Sans>
              </Panel>

              <Panel dashed style={styles.unknown}>
                <Mono token="monoLabel" tone="faint2">
                  NO OBSERVADO EN ESTE PERIODO
                </Mono>
                {view.model.unknowns.map(text => (
                  <Sans key={text} token="note" tone="faint">
                    {text}
                  </Sans>
                ))}
              </Panel>
            </>
          ) : (
            <>
              <View style={styles.options}>
                {view.options.map(option => (
                  <Pressable
                    key={option.id}
                    accessibilityRole="button"
                    onPress={() => dispatch({ type: 'compare/pick', optionId: option.id })}
                    style={({ pressed }) => [styles.option, pressed && styles.optionPressed]}
                  >
                    <View style={styles.optionText}>
                      <Sans
                        token="bodyStrong"
                        tone={option.isMarker && !marker ? 'faint' : 'text'}
                      >
                        {option.label}
                      </Sans>
                      <Mono token="monoMicro" tone="faint2" style={styles.optionSub}>
                        {option.sub}
                      </Mono>
                    </View>
                    <Mono token="mono14" tone="faint2">
                      →
                    </Mono>
                  </Pressable>
                ))}
              </View>

              <Pressable
                accessibilityRole="button"
                onPress={() => {
                  if (marker) {
                    dispatch({ type: 'compare/unmark' });
                  } else if (latestCapturedAt) {
                    dispatch({ type: 'compare/mark', capturedAt: latestCapturedAt });
                  }
                }}
                style={({ pressed }) => [styles.marker, pressed && styles.optionPressed]}
              >
                <Mono token="monoSm" tone="dim" style={styles.markerText}>
                  {markerLabel}
                </Mono>
                <Mono token="monoXs" tone="brass">
                  {marker ? 'BORRAR' : 'MARCAR'}
                </Mono>
              </Pressable>
            </>
          )}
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
  content: {
    paddingHorizontal: space.screen,
    paddingTop: space.xl,
    paddingBottom: space.xxl + 6,
  },
  enter: {
    gap: space.xxl,
  },
  options: {
    backgroundColor: color.line,
    gap: hairline,
  },
  option: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 12,
    minHeight: 44,
    padding: space.lg + 2,
    backgroundColor: color.surface,
  },
  optionPressed: {
    backgroundColor: color.surfacePressed,
  },
  optionText: {
    flex: 1,
    minWidth: 0,
  },
  optionSub: {
    marginTop: space.sm - 1,
  },
  marker: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: space.md,
    padding: space.lg,
    borderWidth: hairline,
    borderStyle: 'dashed',
    borderColor: color.lineStrong,
  },
  markerText: {
    flex: 1,
  },
  groups: {
    gap: space.xl,
  },
  groupHead: {
    flexDirection: 'row',
    alignItems: 'baseline',
    gap: space.md,
    paddingBottom: space.md,
    borderBottomWidth: hairline,
    borderBottomColor: color.lineRail,
  },
  groupRow: {
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'space-between',
    gap: 12,
    paddingVertical: 11,
    borderBottomWidth: hairline,
    borderBottomColor: color.lineFaint,
  },
  groupRowLabel: {
    flex: 1,
  },
  unknown: {
    padding: space.lg,
    gap: space.sm,
  },
});
