import { useMemo, useState } from 'react';
import { StyleSheet, View } from 'react-native';
import { formatObservedAt } from '../../domain/format';
import {
  expansionSource as source,
  type SecurityApp,
  type SecurityReport,
  type SettingsScreenKind,
} from '../../platform/expansionSource';
import { Card, ChipRow, EmptyState, IconRow, PrimaryButton, QuietButton, Txt } from '../components';
import { space } from '../theme';
import type { Task } from './task';

const PAGE = 10;

const ACTION_LABEL: Partial<Record<SettingsScreenKind, string>> = {
  app: 'Ajustes de la app',
  accessibility: 'Accesibilidad',
  notifications: 'Acceso a notificaciones',
  overlay: 'Mostrar sobre otras apps',
  device_admin: 'Administradores',
};

function short(permissions: string[]): string {
  return permissions.map(name => name.split('.').pop()).join(', ') || 'ninguno';
}

function AppCard({
  app,
  onSettings,
}: {
  app: SecurityApp;
  onSettings: (kind: SettingsScreenKind, packageName: string) => void;
}) {
  const [open, setOpen] = useState(false);
  const screens = useMemo(() => {
    const kinds = app.evidence.map(item => item.action).filter(kind => kind !== 'none');
    return [...new Set<SettingsScreenKind>(['app', ...(kinds as SettingsScreenKind[])])];
  }, [app.evidence]);

  return (
    <Card style={styles.card}>
      <IconRow
        packageName={app.packageName}
        title={app.label}
        subtitle={
          <Txt token="subStrong" tone={app.level === 'Revisión prioritaria' ? 'coral' : 'text2'}>
            {app.level}
          </Txt>
        }
        meta={app.system ? 'App del sistema' : `Versión ${app.version ?? 'no observable'}`}
      />
      {app.evidence.map(item => (
        <View key={item.rule} style={styles.evidence}>
          <Txt token="body">{item.detail}</Txt>
          {item.recommendation ? (
            <Txt token="sub" tone="text2">
              {item.recommendation}
            </Txt>
          ) : null}
        </View>
      ))}
      {open ? (
        <View style={styles.evidence}>
          <Txt token="note" tone="text2">{`Paquete: ${app.packageName}`}</Txt>
          <Txt token="note" tone="text2">{`Instalada por: ${app.installer ?? 'no observable'} (${app.packageSource})`}</Txt>
          <Txt token="note" tone="text2">{`Permisos concedidos: ${short(app.granted)}`}</Txt>
          <Txt token="note" tone="text2">{`Permisos que puede pedir: ${short(app.declared)}`}</Txt>
          <Txt token="note" tone="text2">{`Firma SHA-256: ${app.signers.join(', ') || 'no observable'}`}</Txt>
          <Txt token="note" tone="text2">
            {app.uncertainty}
          </Txt>
        </View>
      ) : null}
      <View style={styles.actions}>
        <QuietButton label={open ? 'Menos datos' : 'Más datos'} onPress={() => setOpen(value => !value)} />
        {screens.map(kind => (
          <QuietButton key={kind} label={ACTION_LABEL[kind] ?? 'Ajustes'} onPress={() => onSettings(kind, app.packageName)} />
        ))}
      </View>
    </Card>
  );
}

export function SecurityPanel({ task }: { task: Task }) {
  const [report, setReport] = useState<SecurityReport | null>(null);
  const [filter, setFilter] = useState<'Con señales' | 'Todas'>('Con señales');
  const [limit, setLimit] = useState(PAGE);

  const apps = useMemo(
    () => (report?.apps ?? []).filter(app => filter === 'Todas' || app.evidence.length > 0),
    [report, filter],
  );
  const settings = (kind: SettingsScreenKind, packageName: string | null = null) =>
    void task.run(async () => (await source.openSettings(kind, packageName)).message);

  return (
    <View style={styles.panel}>
      <Txt token="h2" heading>
        Security Guardian
      </Txt>
      <Txt token="body" tone="text2">
        Revisa permisos delicados, firmas y accesos especiales de tus apps. No es un antivirus: una señal es
        algo que conviene mirar, no una acusación.
      </Txt>
      <PrimaryButton
        label={report ? 'Volver a analizar' : 'Analizar mis apps'}
        icon="shieldCheck"
        onPress={
          task.busy
            ? undefined
            : () =>
                void task.run(async () => {
                  setReport(await source.security());
                  setLimit(PAGE);
                })
        }
      />
      <QuietButton label="Abrir Google Play Protect" onPress={task.busy ? undefined : () => settings('protect')} />

      {report ? (
        <>
          <Txt token="note" tone="text2">
            {`${report.apps.length} apps analizadas${
              report.failures.length > 0 ? ` · ${report.failures.length} sin poder leer` : ''
            }. ${report.message}`}
          </Txt>
          <ChipRow
            options={['Con señales', 'Todas'] as const}
            value={filter}
            onChange={value => {
              setFilter(value);
              setLimit(PAGE);
            }}
          />
          {apps.length === 0 ? <EmptyState message="Ninguna app visible tiene señales que revisar." /> : null}
          {apps.slice(0, limit).map(app => (
            <AppCard key={app.packageName} app={app} onSettings={settings} />
          ))}
          {apps.length > limit ? (
            <QuietButton
              label={`Ver más (${apps.length - limit} restantes)`}
              onPress={() => setLimit(value => value + PAGE)}
            />
          ) : null}

          <Txt token="h2" heading style={styles.section}>
            Qué ha cambiado
          </Txt>
          {report.history.length === 0 ? (
            <EmptyState message="El primer análisis es la referencia. Aquí aparecerá lo que cambie desde hoy." />
          ) : (
            [...report.history].reverse().slice(0, 30).map((change, index) => (
              <Card key={index} style={styles.evidence}>
                <Txt token="rowTitle">{change.label ?? change.packageName}</Txt>
                <Txt token="body" tone="text2">
                  {change.detail}
                </Txt>
                <Txt token="note" tone="text2">
                  {formatObservedAt(change.at)}
                  {change.levelAfter && change.levelBefore && change.levelAfter !== change.levelBefore
                    ? ` · ${change.levelBefore} → ${change.levelAfter}`
                    : ''}
                </Txt>
              </Card>
            ))
          )}
          {report.failures.slice(0, 10).map((failure, index) => (
            <Txt key={index} token="note" tone="text2">
              {failure}
            </Txt>
          ))}
        </>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  panel: {
    gap: space.lg,
  },
  card: {
    gap: space.md,
  },
  evidence: {
    gap: space.xs,
  },
  actions: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: space.md,
    marginTop: space.sm,
  },
  section: {
    marginTop: space.lg,
  },
});
