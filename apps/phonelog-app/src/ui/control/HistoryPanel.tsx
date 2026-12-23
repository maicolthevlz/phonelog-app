import { useEffect, useState } from 'react';
import { Alert, StyleSheet, View, type TextInputProps } from 'react-native';
import { formatObservedAt } from '../../domain/format';
import {
  errorCode,
  expansionSource as source,
  type ArchivePreview,
  type HistoryReport,
} from '../../platform/expansionSource';
import { Card, ChipRow, PrimaryButton, QuietButton, Txt } from '../components';
import { space } from '../theme';
import { AnalysisRows } from './AnalysisRows';
import { Field, orNull, type Task } from './task';

const REPORTS = { Semana: 'weekly', Mes: 'monthly', Crónica: 'chronicle' } as const;
type ReportName = keyof typeof REPORTS;

/** El mismo mínimo que exige el módulo nativo. */
const MIN_PASSWORD = 8;

const SECRET: TextInputProps = { secureTextEntry: true, autoCapitalize: 'none', autoComplete: 'off' };

function range(from: string | null, to: string | null): string {
  return from && to
    ? `Del ${formatObservedAt(from, false)} al ${formatObservedAt(to, false)}`
    : 'Sin capturas';
}

export function HistoryPanel({
  task,
  report,
  onTimeMachine,
  onRestored,
}: {
  task: Task;
  report: HistoryReport | null;
  onTimeMachine: () => void;
  onRestored: () => void;
}) {
  const [name, setName] = useState<ReportName>('Semana');
  const [encrypt, setEncrypt] = useState(false);
  const [password, setPassword] = useState('');
  const [repeated, setRepeated] = useState('');
  const [locked, setLocked] = useState(false);
  const [unlocking, setUnlocking] = useState('');
  const [preview, setPreview] = useState<ArchivePreview | null>(null);

  // La vista previa vive en una base temporal: al salir de la pantalla se descarta.
  useEffect(
    () => () => {
      source.discardArchive().catch(() => {});
    },
    [],
  );

  const passwordProblem =
    password.length < MIN_PASSWORD
      ? `Al menos ${MIN_PASSWORD} caracteres.`
      : password !== repeated
        ? 'Las dos contraseñas no coinciden.'
        : null;

  const save = () =>
    task.run(async () => {
      const done = orNull(await source.exportArchive(encrypt ? password : null));
      if (!done) {
        return 'No se guardó nada.';
      }
      setPassword('');
      setRepeated('');
      setEncrypt(false);
      return done.message;
    });

  /** Abre un archivo; si está cifrado pide la contraseña en lugar de tratarlo como un fallo. */
  const open = (read: () => ReturnType<typeof source.previewArchive>) =>
    task.run(async () => {
      setPreview(null);
      try {
        setPreview(orNull(await read()));
        setLocked(false);
        setUnlocking('');
      } catch (error) {
        const code = errorCode(error);
        setLocked(code === 'E_ARCHIVE_PASSWORD_REQUIRED' || code === 'E_ARCHIVE_WRONG_PASSWORD');
        if (code === 'E_ARCHIVE_PASSWORD_REQUIRED') {
          return 'Esa copia está cifrada. Escribe su contraseña para abrirla.';
        }
        throw error;
      }
      return undefined;
    });

  const restore = (ready: ArchivePreview) =>
    Alert.alert(
      'Restaurar historial',
      `Se añadirán ${ready.toAdd} capturas a las que ya tienes; no se sustituye ni se borra nada. ` +
        'Si algo falla o lo cancelas, el historial queda como estaba. Antes se guarda una copia privada.',
      [
        { text: 'Ahora no', style: 'cancel' },
        {
          text: 'Restaurar',
          onPress: () => {
            void task.run(async () => {
              const done = orNull(await source.restoreArchive(ready.token));
              if (!done) {
                return 'Restauración cancelada. Tu historial no ha cambiado.';
              }
              setPreview(null);
              onRestored();
              return done.message;
            });
          },
        },
      ],
    );

  return (
    <View style={styles.panel}>
      <QuietButton label="Time Machine · Replay" icon="clock" onPress={onTimeMachine} />

      <Txt token="h2" heading>
        Diario del teléfono
      </Txt>
      {report ? (
        <>
          <Txt token="note" tone="text2">
            {`${report.snapshots} ${report.snapshots === 1 ? 'captura' : 'capturas'} en ${report.observedDays} ${report.observedDays === 1 ? 'día' : 'días'}. ${range(report.from, report.to)}.`}
          </Txt>
          <ChipRow options={Object.keys(REPORTS) as ReportName[]} value={name} onChange={setName} />
          <AnalysisRows rows={report[REPORTS[name]]} />
        </>
      ) : null}

      <Txt token="h2" heading style={styles.section}>
        Life Archive
      </Txt>
      <Card style={styles.card}>
        <Txt token="rowTitle">Guardar una copia</Txt>
        <Txt token="body" tone="text2">
          Todo el historial, los cambios y los experimentos en un archivo tuyo. Después de guardarlo se
          vuelve a leer entero para comprobar que está bien.
        </Txt>
        <ChipRow
          options={['Sin cifrar', 'Con contraseña'] as const}
          value={encrypt ? 'Con contraseña' : 'Sin cifrar'}
          onChange={value => setEncrypt(value === 'Con contraseña')}
        />
        {encrypt ? (
          <>
            <Field
              {...SECRET}
              label="Contraseña de la copia"
              placeholder="Contraseña"
              value={password}
              onChangeText={setPassword}
            />
            <Field
              {...SECRET}
              label="Repite la contraseña"
              placeholder="Repítela"
              value={repeated}
              onChangeText={setRepeated}
            />
            <Txt token="note" tone="text2">
              {passwordProblem ??
                'Guárdala bien: sin ella la copia no se puede abrir y PHONELOG no la conserva.'}
            </Txt>
          </>
        ) : (
          <Txt token="note" tone="text2">
            Quien tenga el archivo podrá leerlo.
          </Txt>
        )}
        <PrimaryButton
          label="Guardar copia"
          onPress={task.busy || (encrypt && passwordProblem) ? undefined : () => void save()}
        />
      </Card>

      <Card style={styles.card}>
        <Txt token="rowTitle">Restaurar una copia</Txt>
        <Txt token="body" tone="text2">
          Primero se lee y se comprueba entera. Nada cambia hasta que lo confirmes.
        </Txt>
        <QuietButton
          label="Elegir archivo"
          onPress={task.busy ? undefined : () => void open(source.previewArchive)}
        />
        {locked ? (
          <>
            <Field
              {...SECRET}
              label="Contraseña para abrir la copia"
              placeholder="Contraseña"
              value={unlocking}
              onChangeText={setUnlocking}
            />
            <PrimaryButton
              label="Abrir copia"
              onPress={
                task.busy || !unlocking ? undefined : () => void open(() => source.unlockArchive(unlocking))
              }
            />
          </>
        ) : null}
        {preview ? (
          <View style={styles.preview}>
            <Txt token="bodyStrong">
              {`${preview.count} capturas, ${preview.changes} cambios y ${preview.experiments} experimentos`}
            </Txt>
            <Txt token="body" tone="text2">
              {`${range(preview.from, preview.to)} · ${preview.model ?? 'modelo no indicado'}`}
            </Txt>
            <Txt token="body" tone="text2">
              {preview.toAdd === 0
                ? 'Ya tienes todas sus capturas.'
                : `${preview.toAdd} no están en este teléfono.`}
            </Txt>
            <Txt token="note" tone="text2">
              {preview.message}
            </Txt>
            <PrimaryButton label="Restaurar" onPress={task.busy ? undefined : () => restore(preview)} />
          </View>
        ) : null}
      </Card>
    </View>
  );
}

const styles = StyleSheet.create({
  panel: {
    gap: space.lg,
  },
  section: {
    marginTop: space.lg,
  },
  card: {
    gap: space.lg,
  },
  preview: {
    gap: space.md,
  },
});
