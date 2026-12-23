import { useCallback, useEffect, useMemo, useState } from 'react';
import { ActivityIndicator, AppState, FlatList, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatBytes, formatClock, formatDuration, formatLongDate } from '../../domain/format';
import type { AppEntry } from '../../platform/types';
import { useApp } from '../../state/AppStateProvider';
import { useSnapshot } from '../../state/useSnapshot';
import { Card, ChipRow, EmptyState, PrimaryButton, QuietButton, ScreenHeader, Txt } from '../components';
import { AppIcon } from '../icons/AppIcon';
import { ReplayChart, type ReplayTrack } from '../ReplayChart';
import { space, useTheme } from '../theme';
import { REPLAY_STEPS, replayFrames, stepFrom, type ReplayStep } from './replayFrames';

const FRAME_MS = 1400;
/** Al arrastrar, se espera a que el dedo se pare antes de pedir las apps. */
const SETTLE_MS = 180;
const NO_APPS: AppEntry[] = [];

/**
 * PHONELOG Replay: recorrer el historial captura a captura.
 *
 * Solo enseña lo que se observó: no interpola, no detecta cambios y no guarda nada. Los
 * gráficos salen de las cabeceras; las aplicaciones, solo de la captura que se mira.
 */
export function TimeMachineScreen({ onBack }: { onBack: () => void }) {
  const { state } = useApp();
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const frames = useMemo(() => replayFrames(state.heads), [state.heads]);
  const [index, setIndex] = useState(0);
  const [playing, setPlaying] = useState(false);
  const [step, setStep] = useState<ReplayStep>('Captura');
  const [from, setFrom] = useState(0);
  const [to, setTo] = useState<number | null>(null);

  const end = Math.min(to ?? frames.length - 1, frames.length - 1);
  const currentIndex = Math.min(Math.max(index, from), Math.max(end, 0));
  const head = frames[currentIndex];
  const { snapshot, loading, error } = useSnapshot(head?.id ?? null, SETTLE_MS);

  useEffect(() => {
    const subscription = AppState.addEventListener('change', next => {
      if (next !== 'active') { setPlaying(false); }
    });
    return () => subscription.remove();
  }, []);

  useEffect(() => {
    if (!playing) { return; }
    const timer = setInterval(() => {
      setIndex(value => Math.min(stepFrom(frames, Math.min(value, frames.length - 1), step, 1), end));
    }, FRAME_MS);
    return () => clearInterval(timer);
  }, [playing, end, frames, step]);

  useEffect(() => {
    if (index >= end) { setPlaying(false); }
  }, [index, end]);

  const move = useCallback((next: number) => {
    setPlaying(false);
    setIndex(Math.min(Math.max(next, from), end));
  }, [from, end]);

  const tracks = useMemo<ReplayTrack[]>(() => [
    {
      label: 'Espacio libre',
      color: theme.green.fg,
      valueOf: frame => frame.storage?.freeBytes ?? null,
      format: value => (value === null ? 'no observable' : formatBytes(value)),
    },
    {
      label: 'Uso desde la captura anterior',
      color: theme.blue.fg,
      valueOf: frame => frame.usageMillis,
      format: value => (value === null ? 'no observable' : formatDuration(value)),
    },
    {
      label: 'Batería',
      color: theme.grey.fg,
      valueOf: frame => frame.battery?.levelPercent ?? null,
      format: value => (value === null ? 'no observable' : `${value} %`),
    },
  ], [theme]);

  const label = (i: number) => {
    const at = frames[i]!.capturedAt;
    return `${formatLongDate(at)} de ${new Date(at).getFullYear()}, ${formatClock(at)}`;
  };
  const container = [styles.screen, {
    backgroundColor: theme.bg, paddingTop: insets.top + space.lg,
    paddingLeft: insets.left, paddingRight: insets.right,
  }];
  const title = <ScreenHeader title="Time Machine" subtitle="PHONELOG Replay" onBack={onBack} />;

  if (!head) {
    return (
      <View style={[container, styles.body]}>
        {title}
        <EmptyState message="Todavía no hay capturas para reconstruir el historial." />
      </View>
    );
  }

  const header = (
    <View style={styles.header}>
      {title}
      <Txt token="body" tone="text2">
        {state.sourceKind === 'demo' ? 'Demostración · datos simulados. ' : ''}
        Solo capturas observadas. Entre ellas no conocemos el estado exacto del teléfono.
      </Txt>
      <Card style={styles.card}>
        <Txt token="h2">{label(currentIndex)}</Txt>
        <Txt token="body" tone="text2">Captura {currentIndex + 1} de {frames.length}</Txt>
        <ReplayChart
          frames={frames}
          index={currentIndex}
          tracks={tracks}
          onScrub={move}
          onStep={direction => move(stepFrom(frames, currentIndex, step, direction))}
          valueText={`${label(currentIndex)}, captura ${currentIndex + 1} de ${frames.length}`}
        />
      </Card>
      <ChipRow options={REPLAY_STEPS} value={step} onChange={setStep} />
      <View style={styles.controls}>
        <QuietButton label="Anterior" style={styles.control} onPress={currentIndex > from
          ? () => move(stepFrom(frames, currentIndex, step, -1)) : undefined} />
        <QuietButton label="Siguiente" style={styles.control} onPress={currentIndex < end
          ? () => move(stepFrom(frames, currentIndex, step, 1)) : undefined} />
      </View>
      <PrimaryButton label={playing ? 'Pausar Replay' : 'Reproducir Replay'} onPress={end > from ? () => {
        if (!playing && currentIndex >= end) { setIndex(from); }
        setPlaying(value => !value);
      } : undefined} />
      <Txt token="note" tone="text2">Rango: {label(from)} → {label(end)}</Txt>
      <QuietButton label="Usar esta captura como inicio" onPress={() => {
        setPlaying(false); setFrom(currentIndex); setTo(null);
      }} />
      <QuietButton label="Usar esta captura como final" onPress={() => {
        setPlaying(false); setTo(currentIndex);
      }} />
      <QuietButton label="Restablecer rango completo" onPress={() => {
        setPlaying(false); setFrom(0); setTo(null); setIndex(0);
      }} />
      <Card style={styles.card}>
        <Txt token="subStrong">El teléfono en esta captura</Txt>
        {error ? <Txt token="body" tone="text2">{error}</Txt> : null}
        {loading ? <ActivityIndicator color={theme.coral} /> : null}
        {!loading && !error && !snapshot
          ? <Txt token="body" tone="text2">Esta captura ya no está guardada.</Txt> : null}
        {snapshot ? <>
          <Txt token="body">{snapshot.device.manufacturer} {snapshot.device.model}</Txt>
          <Txt token="body">Android {snapshot.device.androidRelease ?? 'no observable'} · parche {snapshot.device.securityPatch ?? 'no observable'}</Txt>
          <Txt token="body">{snapshot.apps.length} apps visibles · {snapshot.capabilities.packageVisibility === 'all' ? 'inventario completo' : 'inventario filtrado por Android'}</Txt>
        </> : null}
        <Txt token="note" tone="text2">Primera observación: {label(0)}. No se reconstruyen fechas anteriores.</Txt>
      </Card>
    </View>
  );

  return (
    <View style={container}>
      <FlatList
        data={snapshot?.apps ?? NO_APPS}
        keyExtractor={app => app.packageName}
        ListHeaderComponent={header}
        initialNumToRender={8}
        windowSize={7}
        contentContainerStyle={styles.body}
        renderItem={({ item }) => (
          <Card style={styles.app}>
            <AppIcon packageName={item.packageName} label={item.label} size={34} />
            <View style={styles.appBody}>
              <Txt token="subStrong" numberOfLines={1}>{item.label}</Txt>
              <Txt token="note" tone="text2" numberOfLines={2}>
                Versión {item.versionName ?? 'no observable'} · {item.storageBytes === null ? 'tamaño no observable' : formatBytes(item.storageBytes)}
              </Txt>
            </View>
          </Card>
        )}
      />
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1 },
  header: { gap: space.lg, paddingBottom: space.lg },
  body: { paddingHorizontal: space.screen, paddingBottom: space.xxxl },
  card: { gap: space.md },
  controls: { flexDirection: 'row', gap: space.lg },
  control: { flex: 1 },
  app: { flexDirection: 'row', alignItems: 'center', gap: space.lg, marginBottom: space.md },
  appBody: { flex: 1 },
});
