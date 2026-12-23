import { ScrollView, StyleSheet, View } from 'react-native';
import { BarSeries } from '../components/BarSeries';
import { EnterView } from '../components/EnterView';
import { GlyphBadge } from '../components/GlyphBadge';
import { LinkText } from '../components/Link';
import { Panel } from '../components/Panel';
import { StatGrid } from '../components/Stats';
import { Mono, Sans } from '../components/Text';
import { color, hairline, space } from '../design/tokens';
import { useApp } from '../state/AppStateProvider';
import { useAppDetailModel } from '../state/useAppModels';

/**
 * Detalle de una app: qué se sabe ahora, cómo ha evolucionado y en qué contexto.
 *
 * Las bandas de contexto (habitual vs actual) se calculan en `derive.ts` y nunca
 * incluyen la anomalía que describe el propio cambio: si no, «habitual» no diría nada.
 */

export function AppDetailScreen() {
  const { state, dispatch } = useApp();
  const model = useAppDetailModel(state.selectedPackage);

  if (!model) {
    return (
      <View style={styles.screen}>
        <View style={styles.header}>
          <LinkText label="Apps" glyph="←" onPress={() => dispatch({ type: 'apps/back' })} />
        </View>
        <View style={styles.content}>
          <Mono token="monoSm" tone="faint2">
            Esta aplicación no está en el último estado observado.
          </Mono>
        </View>
      </View>
    );
  }

  return (
    <ScrollView style={styles.screen} contentContainerStyle={styles.content}>
      <EnterView style={styles.enter}>
        <LinkText label="Apps" glyph="←" onPress={() => dispatch({ type: 'apps/back' })} />

        <View style={styles.identity}>
          <GlyphBadge text={model.initial} size={48} />
          <View style={styles.identityText}>
            <Sans token="title" tone="text">
              {model.label}
            </Sans>
            <Mono token="monoMicro" tone="faint2" style={styles.package}>
              {model.packageName}
            </Mono>
          </View>
        </View>

        <View>
          <Mono token="monoLabel" tone="faint2">
            AHORA
          </Mono>
          <View style={styles.block}>
            <StatGrid
              items={model.now.map(cell => ({
                k: cell.k,
                v: cell.v,
                available: cell.available,
              }))}
            />
          </View>
        </View>

        <View>
          <Mono token="monoLabel" tone="faint2">
            EVOLUCIÓN · {model.series.length} DÍAS
          </Mono>
          <Panel style={styles.block}>
            <BarSeries points={model.series} variant="detail" caption={model.seriesCaption} />
          </Panel>
        </View>

        {model.context.length > 0 ? (
          <View>
            <Mono token="monoLabel" tone="faint2">
              CONTEXTO
            </Mono>
            <Panel style={[styles.block, styles.contextPanel]}>
              {model.context.map(band => (
                <View key={band.k} style={styles.band}>
                  <View style={styles.bandHead}>
                    <Mono token="monoXs" tone="faint">
                      {band.k}
                    </Mono>
                    <Mono token="monoSm" tone="dim">
                      {band.habitualLabel}
                    </Mono>
                  </View>
                  <View style={styles.track}>
                    <View
                      style={[
                        styles.trackBand,
                        { left: `${band.bandLeft}%`, width: `${band.bandWidth}%` },
                      ]}
                    />
                    <View style={[styles.trackMark, { left: `${band.markLeft}%` }]} />
                  </View>
                  <View style={styles.bandFoot}>
                    <Mono token="monoMicro" tone="muted">
                      habitual
                    </Mono>
                    <Mono token="monoSm" tone="brass">
                      actual {band.actualLabel}
                    </Mono>
                  </View>
                </View>
              ))}
            </Panel>
          </View>
        ) : null}

        <View>
          <Mono token="monoLabel" tone="faint2">
            HISTORIAL
          </Mono>
          <View style={styles.history}>
            <View style={styles.historyRail} />
            {model.history.map((row, index) => (
              <View key={`${row.when}-${index}`} style={styles.historyRow}>
                <View style={styles.historyDotColumn}>
                  <View
                    style={[
                      styles.historyDot,
                      { backgroundColor: row.accent ? color.brass : color.barMid },
                    ]}
                  />
                </View>
                <View style={styles.historyBody}>
                  <Mono token="monoMicro" tone="faint2">
                    {row.when}
                  </Mono>
                  <View style={styles.historyTitleRow}>
                    <Sans token="row" tone="text2" style={styles.historyTitle}>
                      {row.title}
                    </Sans>
                    <Mono token="monoSm" tone={row.accent ? 'brass' : 'dim'}>
                      {row.delta}
                    </Mono>
                  </View>
                </View>
              </View>
            ))}
            {model.history.length === 0 ? (
              <Mono token="monoSm" tone="faint2">
                Sin cambios observados para esta aplicación en el historial.
              </Mono>
            ) : null}
          </View>
        </View>

        <Mono token="monoXs" tone="muted">
          Última actualización declarada por el sistema: {model.lastUpdateLabel}
        </Mono>
      </EnterView>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    backgroundColor: color.bg,
  },
  header: {
    paddingHorizontal: space.screen,
    paddingTop: space.lg,
  },
  content: {
    paddingHorizontal: space.screen,
    paddingTop: space.md,
    paddingBottom: space.xxl + 6,
  },
  enter: {
    gap: 24,
  },
  identity: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
  },
  identityText: {
    flex: 1,
    minWidth: 0,
  },
  package: {
    marginTop: space.sm - 2,
  },
  block: {
    marginTop: 12,
  },
  contextPanel: {
    padding: space.xl,
    gap: space.lg,
  },
  band: {
    gap: 9,
  },
  bandHead: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'baseline',
  },
  track: {
    height: 8,
    backgroundColor: color.glyphBg,
    position: 'relative',
  },
  trackBand: {
    position: 'absolute',
    top: 0,
    bottom: 0,
    backgroundColor: color.band,
  },
  trackMark: {
    position: 'absolute',
    top: -3,
    bottom: -3,
    width: 2,
    marginLeft: -1,
    backgroundColor: color.brass,
  },
  bandFoot: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'baseline',
  },
  history: {
    marginTop: 12,
    position: 'relative',
    paddingLeft: 2,
  },
  historyRail: {
    position: 'absolute',
    left: 5,
    top: 6,
    bottom: 16,
    width: hairline,
    backgroundColor: color.lineTrack,
  },
  historyRow: {
    flexDirection: 'row',
    gap: space.lg + 2,
    paddingBottom: space.lg,
  },
  historyDotColumn: {
    width: 11,
    alignItems: 'center',
    paddingTop: 5,
  },
  historyDot: {
    width: 7,
    height: 7,
  },
  historyBody: {
    flex: 1,
    minWidth: 0,
  },
  historyTitleRow: {
    marginTop: 5,
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'baseline',
    gap: space.md,
  },
  historyTitle: {
    flex: 1,
  },
});
