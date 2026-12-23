import { useEffect, useMemo, useState } from 'react';
import { Alert, StyleSheet, View } from 'react-native';
import { formatBytes, formatDuration, formatObservedAt } from '../../domain/format';
import {
  expansionSource as source,
  type Experiment,
  type ExperimentAction,
  type ExperimentMetric,
} from '../../platform/expansionSource';
import { useApp } from '../../state/AppStateProvider';
import { Card, ChipRow, EmptyState, IconRow, PrimaryButton, QuietButton, Txt } from '../components';
import { radius, space, useTheme } from '../theme';
import { Field, type Task } from './task';

const METRICS: Record<string, ExperimentMetric> = { 'Tiempo de uso': 'USAGE', 'Espacio ocupado': 'STORAGE' };
const STATUS = { running: 'En marcha', paused: 'En pausa', finished: 'Terminado' } as const;

/** Antes y durante, a la misma escala: es la comparación que sostiene el titular. */
function Comparison({ experiment }: { experiment: Experiment }) {
  const theme = useTheme();
  const { before, during, daysBefore, daysDuring } = experiment.result;
  if (before === null || during === null) {
    return null;
  }
  const format = experiment.metric === 'STORAGE' ? formatBytes : formatDuration;
  const top = Math.max(before, during, 1);
  const bars = [
    { label: 'Antes', value: before, color: theme.grey.fg, days: daysBefore },
    { label: 'Durante', value: during, color: theme.coral, days: daysDuring },
  ];
  return (
    <View style={styles.bars}>
      {bars.map(bar => (
        <View key={bar.label} accessible accessibilityLabel={`${bar.label}: ${format(bar.value)}, ${bar.days} días`}>
          <View style={styles.barHead}>
            <Txt token="note" tone="text2">
              {`${bar.label} · ${bar.days} ${bar.days === 1 ? 'día' : 'días'}`}
            </Txt>
            <Txt token="subStrong">{format(bar.value)}</Txt>
          </View>
          <View style={[styles.track, { backgroundColor: theme.inset }]}>
            <View style={[styles.fill, { backgroundColor: bar.color, width: `${(bar.value / top) * 100}%` }]} />
          </View>
        </View>
      ))}
    </View>
  );
}

function ExperimentCard({
  experiment,
  busy,
  onAction,
}: {
  experiment: Experiment;
  busy: boolean;
  onAction: (action: ExperimentAction, title?: string) => void;
}) {
  const [newName, setNewName] = useState<string | null>(null);
  const [explained, setExplained] = useState(false);
  const when = (action: ExperimentAction) => (busy ? undefined : () => onAction(action));

  const confirmRemove = () =>
    Alert.alert('Eliminar experimento', `«${experiment.title}» desaparecerá. Las capturas no se tocan.`, [
      { text: 'Cancelar', style: 'cancel' },
      { text: 'Eliminar', style: 'destructive', onPress: () => onAction('remove') },
    ]);

  return (
    <Card style={styles.card}>
      <IconRow
        packageName={experiment.packageName}
        title={experiment.title}
        subtitle={
          <Txt token="sub" tone="text2">
            {`${experiment.label ?? experiment.packageName} · ${STATUS[experiment.status]}`}
          </Txt>
        }
        meta={`Desde el ${formatObservedAt(experiment.startedAt, false)}${
          experiment.finishedAt ? ` hasta el ${formatObservedAt(experiment.finishedAt, false)}` : ''
        }`}
      />
      <Txt token="bodyStrong">{experiment.result.headline}</Txt>
      <Comparison experiment={experiment} />
      {explained
        ? experiment.result.explanation.map((line, index) => (
            <Txt key={index} token="sub" tone="text2">
              {line}
            </Txt>
          ))
        : null}
      {newName !== null ? (
        <>
          <Field label="Nuevo nombre del experimento" value={newName} onChangeText={setNewName} maxLength={120} />
          <PrimaryButton
            label="Guardar nombre"
            onPress={
              busy || !newName.trim()
                ? undefined
                : () => {
                    onAction('rename', newName.trim());
                    setNewName(null);
                  }
            }
          />
        </>
      ) : null}
      <View style={styles.actions}>
        {experiment.status === 'running' ? <QuietButton label="Pausar" onPress={when('pause')} /> : null}
        {experiment.status === 'paused' ? <QuietButton label="Reanudar" onPress={when('resume')} /> : null}
        {experiment.status !== 'finished' ? <QuietButton label="Terminar" onPress={when('finish')} /> : null}
        <QuietButton
          label={explained ? 'Ocultar el cálculo' : 'Cómo se calcula'}
          onPress={() => setExplained(value => !value)}
        />
        <QuietButton label="Renombrar" onPress={() => setNewName(newName === null ? experiment.title : null)} />
        <QuietButton label="Eliminar" danger onPress={busy ? undefined : confirmRemove} />
      </View>
    </Card>
  );
}

export function ExperimentsPanel({ task }: { task: Task }) {
  const { state } = useApp();
  const [experiments, setExperiments] = useState<Experiment[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [creating, setCreating] = useState(false);
  const [query, setQuery] = useState('');
  const [packageName, setPackageName] = useState<string | null>(null);
  const [title, setTitle] = useState('');
  const [metric, setMetric] = useState('Tiempo de uso');
  const { run } = task;

  useEffect(() => {
    source.experiments().then(setExperiments, error =>
      setLoadError(error instanceof Error ? error.message : String(error)),
    );
  }, []);

  const apps = useMemo(() => state.recent[state.recent.length - 1]?.apps ?? [], [state.recent]);
  const chosen = apps.find(app => app.packageName === packageName);
  const matches = useMemo(() => {
    const text = query.trim().toLowerCase();
    return apps
      .filter(app => !text || `${app.label} ${app.packageName}`.toLowerCase().includes(text))
      .sort((a, b) => (b.foregroundMillis ?? 0) - (a.foregroundMillis ?? 0))
      .slice(0, 6);
  }, [apps, query]);

  const start = (target: string) =>
    run(async () => {
      setExperiments(await source.startExperiment(target, title.trim(), METRICS[metric]!));
      setCreating(false);
      setPackageName(null);
      setTitle('');
      setQuery('');
      return 'Experimento en marcha. Hacen falta al menos tres días observados para el primer resultado.';
    });

  return (
    <View style={styles.panel}>
      <Txt token="h2" heading>
        Experimentos personales
      </Txt>
      <Txt token="body" tone="text2">
        Cambia un hábito y compara los días de antes con los de durante. Enseña una diferencia, no demuestra
        su causa.
      </Txt>
      {creating ? (
        <Card style={styles.card}>
          {chosen ? (
            <>
              <IconRow packageName={chosen.packageName} title={chosen.label} />
              <QuietButton label="Cambiar de app" onPress={() => setPackageName(null)} />
            </>
          ) : (
            <>
              <Field label="Buscar la app del experimento" value={query} onChangeText={setQuery} placeholder="¿Qué app?" />
              {matches.map(app => (
                <IconRow
                  key={app.packageName}
                  packageName={app.packageName}
                  title={app.label}
                  onPress={() => setPackageName(app.packageName)}
                />
              ))}
            </>
          )}
          <ChipRow options={Object.keys(METRICS)} value={metric} onChange={setMetric} />
          <Field
            label="Nombre del experimento"
            value={title}
            onChangeText={setTitle}
            maxLength={120}
            placeholder="Ponle un nombre"
          />
          <PrimaryButton
            label="Empezar"
            onPress={task.busy || !chosen || !title.trim() ? undefined : () => void start(chosen.packageName)}
          />
          <QuietButton label="Cancelar" onPress={() => setCreating(false)} />
        </Card>
      ) : (
        <PrimaryButton label="Nuevo experimento" onPress={() => setCreating(true)} />
      )}
      {loadError ? <EmptyState message={loadError} /> : null}
      {experiments?.length === 0 && !creating ? <EmptyState message="Aún no hay experimentos." /> : null}
      {[...(experiments ?? [])].reverse().map(experiment => (
        <ExperimentCard
          key={experiment.id}
          experiment={experiment}
          busy={task.busy}
          onAction={(action, name) => {
            void run(async () => setExperiments(await source.updateExperiment(experiment.id, action, name ?? null)));
          }}
        />
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  panel: {
    gap: space.lg,
  },
  card: {
    gap: space.lg,
  },
  bars: {
    gap: space.md,
  },
  barHead: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    marginBottom: space.xs,
  },
  track: {
    height: 8,
    borderRadius: radius.pill,
    overflow: 'hidden',
  },
  fill: {
    height: 8,
    borderRadius: radius.pill,
  },
  actions: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: space.md,
  },
});
