import { useCallback, useEffect, useRef, useState } from 'react';
import { ActivityIndicator, StyleSheet, TextInput, View, type TextInputProps } from 'react-native';
import { expansionSource as source, wasCancelled, type Progress } from '../../platform/expansionSource';
import { Card, QuietButton, Txt } from '../components';
import { radius, space, type, useTheme } from '../theme';

/**
 * Una tarea a la vez, con su avance, su cancelación y su resultado a la vista.
 *
 * Las del módulo nativo comparten recursos (el selector de archivos, la base temporal), así que
 * lanzar dos a la vez no tiene sentido y aquí no se puede.
 */
export interface Task {
  busy: boolean;
  progress: Progress | null;
  error: string | null;
  message: string | null;
  run: (action: () => Promise<string | void>) => Promise<void>;
  cancel: () => void;
}

const PHASES: Record<string, string> = {
  export: 'Guardando el historial',
  verify: 'Comprobando el archivo guardado',
  read: 'Leyendo y comprobando',
  restore: 'Restaurando',
  list: 'Buscando archivos',
  compare: 'Comparando archivos',
  hash: 'Leyendo un archivo grande',
  delete: 'Eliminando',
};

export function useTask(): Task {
  const [busy, setBusy] = useState(false);
  const [progress, setProgress] = useState<Progress | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [message, setMessage] = useState<string | null>(null);
  const running = useRef(false);

  useEffect(
    () =>
      source.onProgress(value => {
        if (running.current) {
          setProgress(value);
        }
      }),
    [],
  );

  const run = useCallback(async (action: () => Promise<string | void>) => {
    if (running.current) {
      return;
    }
    running.current = true;
    setBusy(true);
    setError(null);
    setMessage(null);
    try {
      setMessage((await action()) ?? null);
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : String(caught));
    } finally {
      running.current = false;
      setProgress(null);
      setBusy(false);
    }
  }, []);

  const cancel = useCallback(() => void source.cancelTask(), []);
  return { busy, progress, error, message, run, cancel };
}

/** El resultado, o `null` si el usuario se echó atrás. */
export function orNull<T extends object>(value: T | { cancelled: true }): T | null {
  return wasCancelled(value) ? null : (value as T);
}

export function TaskStatus({ task }: { task: Task }) {
  const theme = useTheme();
  const { progress } = task;
  const ratio = progress && progress.total > 0 ? Math.min(1, progress.done / progress.total) : null;

  if (!task.busy && !task.error && !task.message) {
    return null;
  }
  return (
    <View accessibilityLiveRegion="polite">
      <Card style={styles.status}>
        {task.busy ? (
          <>
            <View style={styles.row}>
              <ActivityIndicator color={theme.coral} />
              <Txt token="body" style={styles.grow}>
                {progress ? PHASES[progress.phase] ?? 'Trabajando' : 'Trabajando'}
                {progress && progress.done > 0
                  ? progress.total > 0
                    ? ` · ${progress.done} de ${progress.total}`
                    : ` · ${progress.done}`
                  : '…'}
              </Txt>
            </View>
            {ratio !== null ? (
              <View
                style={[styles.track, { backgroundColor: theme.inset }]}
                accessibilityRole="progressbar"
                accessibilityValue={{ min: 0, max: 100, now: Math.round(ratio * 100) }}
              >
                <View style={[styles.fill, { backgroundColor: theme.coral, width: `${ratio * 100}%` }]} />
              </View>
            ) : null}
            {progress ? <QuietButton label="Cancelar" onPress={task.cancel} /> : null}
          </>
        ) : (
          <Txt token="body" tone={task.error ? 'coral' : 'text'}>
            {task.error ?? task.message}
          </Txt>
        )}
      </Card>
    </View>
  );
}

export function Field(props: TextInputProps & { label: string }) {
  const theme = useTheme();
  const { label, ...input } = props;
  return (
    <TextInput
      accessibilityLabel={label}
      placeholderTextColor={theme.text3}
      {...input}
      style={[type.body, styles.field, { color: theme.text, backgroundColor: theme.inset }]}
    />
  );
}

const styles = StyleSheet.create({
  status: {
    gap: space.lg,
  },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
  },
  grow: {
    flex: 1,
  },
  track: {
    height: 6,
    borderRadius: radius.pill,
    overflow: 'hidden',
  },
  fill: {
    height: 6,
    borderRadius: radius.pill,
  },
  field: {
    minHeight: 48,
    borderRadius: radius.md,
    paddingHorizontal: space.xl,
    paddingVertical: space.lg,
  },
});
