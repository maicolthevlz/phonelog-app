import { useState } from 'react';
import { Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { BarSeries } from '../components/BarSeries';
import { Button } from '../components/Button';
import { EnterView } from '../components/EnterView';
import { LinkText } from '../components/Link';
import { MiniTimeline } from '../components/MiniTimeline';
import { Panel } from '../components/Panel';
import { StatGrid } from '../components/Stats';
import { Mono, Sans } from '../components/Text';
import { color, hairline, space } from '../design/tokens';
import { changeIsAccent, changeDotColor } from '../design/visuals';
import {
  describeAge,
  formatBytes,
  formatBytesDelta,
  formatClock,
  formatDuration,
} from '../domain/format';
import { useApp } from '../state/AppStateProvider';
import { useHomeModel, useLatestChanges } from '../state/useAppModels';

/**
 * Pantalla de inicio: un estado del teléfono, no un panel de métricas.
 *
 * Regla de oro: ninguna cifra se escribe aquí. Todas vienen de `buildHomeModel`, que a
 * su vez sale de los snapshots y de los cambios ya detectados.
 *
 * Sin snapshots no hay modelo: se muestra el primer arranque y se ofrece la captura
 * inicial. La app nunca crea historial a espaldas del usuario (P4).
 */

export function HomeScreen() {
  const { state, dispatch, source, capture, captureStatus, captureError } = useApp();
  const model = useHomeModel();
  const latestChanges = useLatestChanges(3);
  const [demoCaptureNote, setDemoCaptureNote] = useState<string | null>(null);

  if (!model) {
    const capturing = captureStatus === 'capturing';
    return (
      <ScrollView style={styles.screen} contentContainerStyle={styles.content}>
        <EnterView style={styles.enter}>
          <View>
            <Mono token="stamp" tone="brass">
              PRIMER ARRANQUE
            </Mono>
            <Sans token="h1" tone="text" style={styles.title}>
              Todavía no hay observaciones
            </Sans>
            <Sans token="body" tone="dim" style={styles.subtitle}>
              Una captura crea el punto de partida de tu historial. Nada sale de este
              dispositivo.
            </Sans>
          </View>

          <Panel accent style={styles.emptyPanel}>
            <Mono token="monoLabel" tone="faint2">
              QUÉ HACE LA CAPTURA
            </Mono>
            <Sans token="sub" tone="dim">
              Lee lo que Android permite observar: espacio libre, apps visibles y, si lo
              concedes, uso por aplicación.
            </Sans>
            <Button
              label={capturing ? 'Capturando…' : 'Capturar el primer estado'}
              onPress={() => {
                void capture();
              }}
              disabled={capturing || !source}
              testID="capture-first"
            />
          </Panel>

          {captureError ? (
            <Panel dashed style={styles.captureError}>
              <Mono token="monoSm" tone="text3">
                {captureError}
              </Mono>
              {state.sourceKind === 'native' && source ? (
                <LinkText
                  label="abrir ajustes de acceso de uso"
                  tone="brass"
                  onPress={() => {
                    void source.openUsageAccessSettings();
                  }}
                />
              ) : null}
            </Panel>
          ) : null}
        </EnterView>
      </ScrollView>
    );
  }

  const marker = state.marker;
  const changesSinceMarker = marker
    ? state.changes.filter(
        change => new Date(change.at).getTime() > new Date(marker.capturedAt).getTime(),
      ).length
    : 0;

  return (
    <ScrollView style={styles.screen} contentContainerStyle={styles.content}>
      <EnterView style={styles.enter}>
        <View>
          <Mono token="stamp" tone="brass">
            {model.dayStamp}
          </Mono>
          <Sans token="h1" tone="text" style={styles.title}>
            {model.title}
          </Sans>
          <Sans token="body" tone="dim" style={styles.subtitle}>
            {model.subtitle}
          </Sans>
        </View>

        <StatGrid
          items={[
            {
              k: 'LIBRES',
              v: model.freeBytes === null ? 'no disponible' : formatBytes(model.freeBytes),
              hint:
                model.freeDelta === null
                  ? 'sin medición previa'
                  : `${formatBytesDelta(model.freeDelta)} / ${model.freeDeltaDays} d`,
              hintTone: model.freeDelta !== null && model.freeDelta < 0 ? 'brass' : 'faint',
              available: model.freeBytes !== null,
            },
            {
              k: 'APPS OBSERVADAS',
              v: String(model.appsObserved),
              hint: `${model.appsDelta >= 0 ? '+' : ''}${model.appsDelta} · ${
                model.updatedRecently
              } actualizadas`,
              hintTone: model.appsDelta !== 0 ? 'brass' : 'faint',
            },
            {
              k: 'USO HOY',
              full: true,
              children: model.hasUsageAccess ? (
                <View style={styles.usage}>
                  <Mono token="metric" tone="text">
                    {formatDuration(model.usageMillis)}
                  </Mono>
                  <BarSeries points={model.usageBars} variant="home" />
                </View>
              ) : (
                <View style={styles.noUsage}>
                  <Sans token="bodySm" tone="dim">
                    Uso por aplicación no disponible
                  </Sans>
                  <Sans token="note" tone="faint">
                    Activa Acceso de uso para incluir esta información en tu historial.
                  </Sans>
                  {source && state.sourceKind === 'native' ? (
                    <Pressable
                      accessibilityRole="button"
                      onPress={() => {
                        void source.openUsageAccessSettings();
                      }}
                      style={({ pressed }) => [styles.action, pressed && styles.actionPressed]}
                    >
                      <Mono token="monoSm" tone="brass">
                        ACTIVAR ACCESO DE USO
                      </Mono>
                    </Pressable>
                  ) : (
                    <Mono token="monoMicro" tone="faint2">
                      En modo demostración este permiso no se puede conceder.
                    </Mono>
                  )}
                </View>
              ),
            },
          ]}
        />

        <Pressable
          accessibilityRole="button"
          onPress={() => dispatch({ type: 'nav', screen: 'compare', tab: 'compare' })}
          style={({ pressed }) => [styles.what, pressed && styles.actionPressed]}
        >
          <View>
            <Sans token="cardTitle" tone="text">
              ¿Qué cambió desde…?
            </Sans>
            <Mono token="monoSm" tone="brass" style={styles.whatHint}>
              {marker
                ? `${describeAge(marker.capturedAt, new Date().toISOString())} · ${changesSinceMarker} cambios desde tu marca`
                : 'ayer · hace 2 días · hace 7 días'}
            </Mono>
          </View>
          <Mono token="value" tone="brass">
            →
          </Mono>
        </Pressable>

        <View style={styles.latest}>
          <View style={styles.latestHead}>
            <Mono token="monoLabel" tone="faint2">
              ÚLTIMOS CAMBIOS
            </Mono>
            <LinkText
              label="ver todo"
              tone="brass"
              onPress={() => dispatch({ type: 'nav', screen: 'changes', tab: 'changes' })}
            />
          </View>
          {latestChanges.length > 0 ? (
            <MiniTimeline
              items={latestChanges.map(change => ({
                id: change.id,
                time: formatClock(change.at),
                tag: change.tag,
                title: change.title,
                delta: change.delta,
                dotColor: changeDotColor(change),
                accent: changeIsAccent(change),
              }))}
            />
          ) : (
            <Mono token="monoSm" tone="faint2">
              Todavía no hay cambios observados.
            </Mono>
          )}
        </View>

        <View style={styles.footerRow}>
          <Mono token="monoXs" tone="muted" style={styles.footerStamp}>
            Último estado observado: {model.lastObservedClock}
          </Mono>
          {source ? (
            <LinkText
              label={captureStatus === 'capturing' ? 'capturando…' : 'capturar ahora'}
              tone="brass"
              onPress={() => {
                if (state.sourceKind === 'demo') {
                  setDemoCaptureNote('Modo demostración: no se generan capturas nuevas.');
                  return;
                }
                setDemoCaptureNote(null);
                void capture();
              }}
            />
          ) : null}
        </View>

        {demoCaptureNote ? (
          <Mono token="monoMicro" tone="faint2">
            {demoCaptureNote}
          </Mono>
        ) : null}

        {captureError ? (
          <Panel dashed style={styles.captureError}>
            <Mono token="monoSm" tone="text3">
              {captureError}
            </Mono>
            {state.sourceKind === 'native' && source ? (
              <LinkText
                label="abrir ajustes de acceso de uso"
                tone="brass"
                onPress={() => {
                  void source.openUsageAccessSettings();
                }}
              />
            ) : null}
          </Panel>
        ) : null}
      </EnterView>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    backgroundColor: color.bg,
  },
  content: {
    paddingHorizontal: space.screen,
    paddingTop: space.xxl,
    paddingBottom: space.xxl + 6,
  },
  enter: {
    gap: space.xxl,
  },
  title: {
    marginTop: space.sm,
  },
  subtitle: {
    marginTop: space.sm - 2,
  },
  usage: {
    flexDirection: 'row',
    alignItems: 'flex-end',
    justifyContent: 'space-between',
  },
  noUsage: {
    gap: space.sm,
  },
  action: {
    alignSelf: 'flex-start',
    marginTop: space.xs + 2,
    paddingHorizontal: space.lg,
    paddingVertical: 11,
    borderWidth: hairline,
    borderColor: color.brass,
  },
  actionPressed: {
    backgroundColor: color.surfacePressed,
  },
  what: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    padding: space.screen,
    backgroundColor: color.surface,
    borderWidth: hairline,
    borderColor: color.brass,
  },
  whatHint: {
    marginTop: space.sm - 1,
  },
  latest: {
    gap: 12,
  },
  latestHead: {
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'space-between',
  },
  footerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: space.md,
  },
  footerStamp: {
    flexShrink: 1,
  },
  emptyPanel: {
    gap: space.lg,
  },
  captureError: {
    gap: space.sm,
    padding: space.lg,
  },
});
