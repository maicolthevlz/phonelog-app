import { useEffect, useMemo, useState } from 'react';
import { Alert, StyleSheet, View } from 'react-native';
import { formatBytes, formatObservedAt } from '../../domain/format';
import {
  expansionSource as source,
  type Cancelled,
  type CleanFile,
  type CleanReport,
  type Operation,
  type SettingsScreenKind,
} from '../../platform/expansionSource';
import { Card, ChipRow, EmptyState, Press, PrimaryButton, QuietButton, Txt } from '../components';
import { UiIcon } from '../icons/UiIcon';
import { radius, space, useTheme } from '../theme';
import { orNull, type Task } from './task';

const PAGE = 20;
const BASE_FILTERS = ['Todos', 'Copias', 'Grandes', 'Antiguos'];

function matches(file: CleanFile, filter: string): boolean {
  switch (filter) {
    case 'Todos':
      return true;
    case 'Copias':
      return file.group !== null;
    case 'Grandes':
      return file.large;
    case 'Antiguos':
      return file.old;
    default:
      return file.kind === filter;
  }
}

/** Cuántos contenidos se perderían del todo: se eligieron todas sus copias. */
export function lostGroups(files: CleanFile[], selected: ReadonlySet<string>): number {
  const kept = new Map<number, boolean>();
  for (const file of files) {
    if (file.group !== null) {
      kept.set(file.group, (kept.get(file.group) ?? false) || !selected.has(file.id));
    }
  }
  return [...kept.values()].filter(value => !value).length;
}

function FileRow({
  file,
  selected,
  onToggle,
  onPreview,
}: {
  file: CleanFile;
  selected: boolean;
  onToggle: () => void;
  onPreview: () => void;
}) {
  const theme = useTheme();
  const details = [
    file.bytes === null ? 'tamaño desconocido' : formatBytes(file.bytes),
    file.kind,
    file.group === null ? null : file.duplicate ? 'copia idéntica' : 'el más antiguo de sus copias',
    file.modified ? formatObservedAt(new Date(file.modified).toISOString(), false) : null,
  ].filter(Boolean);
  return (
    <Card style={styles.file} padded={false}>
      <Press
        onPress={onToggle}
        accessibilityRole="checkbox"
        selected={selected}
        accessibilityLabel={`${file.name}, ${details.join(', ')}`}
        style={styles.fileMain}
      >
        <View
          style={[
            styles.check,
            { borderColor: selected ? theme.coral : theme.text3, backgroundColor: selected ? theme.coral : undefined },
          ]}
        >
          {selected ? <UiIcon name="check" size={14} color={theme.onCoral} strokeWidth={3} /> : null}
        </View>
        <View style={styles.fileText}>
          <Txt token="rowTitle" numberOfLines={2}>
            {file.name}
          </Txt>
          <Txt token="note" tone="text2">
            {details.join(' · ')}
          </Txt>
        </View>
      </Press>
      <Press onPress={onPreview} accessibilityLabel={`Ver ${file.name}`} style={styles.see}>
        <Txt token="subStrong" tone="coral">
          Ver
        </Txt>
      </Press>
    </Card>
  );
}

export function CleanerPanel({ task, onCacheCleared }: { task: Task; onCacheCleared: () => void }) {
  const [report, setReport] = useState<CleanReport | null>(null);
  const [selected, setSelected] = useState<ReadonlySet<string>>(new Set());
  const [filter, setFilter] = useState('Todos');
  const [limit, setLimit] = useState(PAGE);
  const [operations, setOperations] = useState<Operation[]>([]);

  useEffect(() => {
    source.operations().then(setOperations, () => {});
  }, []);

  const filters = useMemo(
    () => [...BASE_FILTERS, ...new Set((report?.files ?? []).map(file => file.kind))],
    [report],
  );
  const visible = useMemo(() => {
    const files = (report?.files ?? []).filter(file => matches(file, filter));
    // Las copias se leen juntas, con el original primero.
    return filter === 'Copias'
      ? files.sort((a, b) => a.group! - b.group! || Number(a.duplicate) - Number(b.duplicate))
      : files;
  }, [report, filter]);

  const chosen = useMemo(() => (report?.files ?? []).filter(file => selected.has(file.id)), [report, selected]);
  const bytes = chosen.reduce((sum, file) => sum + (file.bytes ?? 0), 0);
  const lost = useMemo(() => lostGroups(report?.files ?? [], selected), [report, selected]);

  const settings = (kind: SettingsScreenKind) =>
    void task.run(async () => (await source.openSettings(kind)).message);

  const pick = (folder: boolean) =>
    void task.run(async () => {
      const found = orNull(await source.pickFiles(folder));
      if (!found) {
        return;
      }
      setReport(found);
      setSelected(new Set());
      setFilter('Todos');
      setLimit(PAGE);
    });

  const toggle = (id: string) =>
    setSelected(current => {
      const next = new Set(current);
      if (!next.delete(id)) {
        next.add(id);
      }
      return next;
    });

  /** Ejecuta, anota y exige volver a analizar: lo que había en pantalla ya no es verdad. */
  const operate = (action: () => Promise<Operation | Cancelled>, then?: () => void) =>
    void task.run(async () => {
      const done = orNull(await action());
      if (!done) {
        return 'No se tocó ningún archivo.';
      }
      then?.();
      setOperations(await source.operations());
      return done.message;
    });
  const reset = () => {
    setReport(null);
    setSelected(new Set());
  };

  const ids = chosen.map(file => file.id);
  const warning =
    lost > 0
      ? `\n\nAtención: has elegido todas las copias de ${lost} ${lost === 1 ? 'archivo' : 'archivos'}; no quedará ninguna.`
      : '';

  const confirmDelete = () =>
    Alert.alert(
      'Eliminar para siempre',
      `${ids.length} ${ids.length === 1 ? 'archivo' : 'archivos'}, ${formatBytes(bytes)}. No se puede deshacer.${warning}`,
      [
        { text: 'Cancelar', style: 'cancel' },
        { text: 'Eliminar', style: 'destructive', onPress: () => operate(() => source.deleteFiles(ids), reset) },
      ],
    );

  const confirmCache = () =>
    Alert.alert('Vaciar la caché de PHONELOG', 'Solo archivos temporales de esta app. El historial no se toca.', [
      { text: 'Cancelar', style: 'cancel' },
      { text: 'Vaciar', onPress: () => operate(source.clearOwnCache, onCacheCleared) },
    ]);

  return (
    <View style={styles.panel}>
      <Txt token="h2" heading>
        Smart Cleaner
      </Txt>
      <Txt token="body" tone="text2">
        Analiza solo lo que elijas y no marca nada por ti. Borrar siempre pide confirmación.
      </Txt>
      <PrimaryButton label="Analizar una carpeta" onPress={task.busy ? undefined : () => pick(true)} />
      <QuietButton label="Elegir archivos sueltos" onPress={task.busy ? undefined : () => pick(false)} />

      {report ? (
        <>
          <Txt token="note" tone="text2">
            {report.message}
          </Txt>
          {report.warnings.map((text, index) => (
            <Txt key={index} token="sub" tone="coral">
              {text}
            </Txt>
          ))}
          {report.duplicateBytes > 0 ? (
            <Txt token="bodyStrong">{`Las copias idénticas ocupan ${formatBytes(report.duplicateBytes)} de más.`}</Txt>
          ) : null}
          <ChipRow
            options={filters}
            value={filter}
            onChange={value => {
              setFilter(value);
              setLimit(PAGE);
            }}
          />
          {visible.length === 0 ? <EmptyState message="No hay archivos de este tipo en lo analizado." /> : null}
          {visible.slice(0, limit).map(file => (
            <FileRow
              key={file.id}
              file={file}
              selected={selected.has(file.id)}
              onToggle={() => toggle(file.id)}
              onPreview={() => void task.run(async () => void (await source.previewFile(file.id)))}
            />
          ))}
          {visible.length > limit ? (
            <QuietButton
              label={`Ver más (${visible.length - limit} restantes)`}
              onPress={() => setLimit(value => value + PAGE)}
            />
          ) : null}
          <Card style={styles.card}>
            <Txt token="bodyStrong">
              {ids.length === 0 ? 'Nada seleccionado' : `${ids.length} seleccionados · ${formatBytes(bytes)}`}
            </Txt>
            {lost > 0 ? (
              <Txt token="sub" tone="coral">
                {warning.trim()}
              </Txt>
            ) : null}
            <PrimaryButton
              label="Enviar a la papelera"
              onPress={task.busy || ids.length === 0 ? undefined : () => operate(() => source.trashFiles(ids), reset)}
            />
            <QuietButton
              label="Eliminar para siempre"
              danger
              onPress={task.busy || ids.length === 0 ? undefined : confirmDelete}
            />
          </Card>
        </>
      ) : null}

      <Txt token="h2" heading style={styles.section}>
        Herramientas de Android
      </Txt>
      <Txt token="body" tone="text2">
        Android no deja que una app vacíe la caché de otra. Desde aquí llegas a donde sí puedes hacerlo tú:
        app → Almacenamiento → Borrar caché. «Borrar datos» cierra sesiones y elimina su información.
      </Txt>
      <View style={styles.actions}>
        <QuietButton label="Liberar espacio" onPress={task.busy ? undefined : () => settings('freespace')} />
        <QuietButton label="Almacenamiento" onPress={task.busy ? undefined : () => settings('storage')} />
        <QuietButton label="Lista de apps" onPress={task.busy ? undefined : () => settings('apps')} />
        <QuietButton label="Vaciar caché de PHONELOG" onPress={task.busy ? undefined : confirmCache} />
      </View>

      <Txt token="h2" heading style={styles.section}>
        Lo que se ha hecho
      </Txt>
      {operations.length === 0 ? <EmptyState message="Todavía no has limpiado nada." /> : null}
      {[...operations].reverse().slice(0, 10).map((operation, index) => {
        const failed = (operation.results ?? []).filter(item => item.success === false || item.verifiedTrashed === false);
        return (
          <Card key={index} style={styles.operation}>
            <Txt token="body">{operation.message}</Txt>
            <Txt token="note" tone="text2">
              {operation.at ? formatObservedAt(operation.at) : ''}
              {operation.bytes ? ` · ${formatBytes(operation.bytes)} comprobados` : ''}
            </Txt>
            {failed.map((item, row) => (
              <Txt key={row} token="note" tone="coral">
                {`${item.name}: ${item.error ?? 'no se pudo comprobar'}`}
              </Txt>
            ))}
          </Card>
        );
      })}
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
  section: {
    marginTop: space.lg,
  },
  actions: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: space.md,
  },
  operation: {
    gap: space.xs,
  },
  file: {
    flexDirection: 'row',
    alignItems: 'center',
  },
  fileMain: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    padding: space.xl,
  },
  fileText: {
    flex: 1,
    gap: 1,
  },
  check: {
    width: 24,
    height: 24,
    borderRadius: radius.sm / 1.5,
    borderWidth: 2,
    alignItems: 'center',
    justifyContent: 'center',
  },
  see: {
    minHeight: 48,
    justifyContent: 'center',
    paddingHorizontal: space.xl,
  },
});
