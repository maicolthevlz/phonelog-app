import { useCallback, useState } from 'react';
import { Alert, Linking, ScrollView, StyleSheet, Switch, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatObservedAt } from '../../domain/format';
import { useApp } from '../../state/AppStateProvider';
import { Card, ChipRow, Press, PrimaryButton, ScreenHeader, Txt } from '../components';
import { EventTile } from '../icons/AppIcon';
import { LoopAlertsCard } from '../LoopAlertsCard';
import { UiIcon, type UiIconName } from '../icons/UiIcon';
import { expansionSource } from '../../platform/expansionSource';
import type { ThemePreference } from '../../platform/types';
import { space, useTheme } from '../theme';

/**
 * Ajustes: apariencia, estado de los permisos y procedencia de los datos.
 *
 * Los permisos se **leen** de `capabilities`, nunca se declaran concedidos: si Android
 * no ha dado acceso al uso, aquí se dice tal cual.
 */

function Line({
  icon,
  title,
  value,
  onPress,
  trailing,
}: {
  icon: UiIconName;
  title: string;
  value: string;
  onPress?: () => void;
  trailing?: React.ReactNode;
}) {
  const theme = useTheme();
  return (
    <Press onPress={onPress} accessibilityLabel={`${title}. ${value}`}>
      <View style={styles.line}>
        <EventTile size={32} bg={theme.grey.bg}>
          <UiIcon name={icon} size={16} color={theme.text2} strokeWidth={2} />
        </EventTile>
        <View style={styles.lineBody}>
          <Txt token="rowTitle">{title}</Txt>
          <Txt token="note" tone="text2">
            {value}
          </Txt>
        </View>
        {trailing}
      </View>
    </Press>
  );
}

const THEMES: Record<string, ThemePreference> = { 'Como el teléfono': 'system', Claro: 'light', Oscuro: 'dark' };

const ALERTS = [
  { key: 'alertSecurity', icon: 'shieldCheck', title: 'Seguridad', value: 'Cuando una app gana señales que conviene revisar' },
  { key: 'alertStorage', icon: 'storage', title: 'Espacio', value: 'Cuando queda poco espacio o una app crece más de 1 GB' },
  { key: 'alertChanges', icon: 'apps', title: 'Aplicaciones', value: 'Cuando aparece una app nueva o deja de estar una' },
] as const;

/** Intervalos ofrecidos. WorkManager no admite menos de 15 min, y 1 h ya es agresivo. */
const INTERVALS = ['1 h', '3 h', '6 h', '12 h', '24 h'] as const;
type IntervalLabel = (typeof INTERVALS)[number];

const RETENTIONS = ['30 días', '90 días', '1 año', 'Sin límite'] as const;
type RetentionLabel = (typeof RETENTIONS)[number];

function intervalToHours(label: IntervalLabel): number {
  return Number.parseInt(label, 10);
}

function hoursToInterval(hours: number): IntervalLabel {
  const match = INTERVALS.find(label => intervalToHours(label) === hours);
  return match ?? '6 h';
}

function retentionToDays(label: RetentionLabel): number {
  switch (label) {
    case '30 días':
      return 30;
    case '90 días':
      return 90;
    case '1 año':
      return 365;
    case 'Sin límite':
    default:
      return 0;
  }
}

function daysToRetention(days: number): RetentionLabel {
  switch (days) {
    case 30:
      return '30 días';
    case 90:
      return '90 días';
    case 0:
      return 'Sin límite';
    default:
      return '1 año';
  }
}

export function SettingsScreen({ onBack, onPrivacy }: { onBack: () => void; onPrivacy: () => void }) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const {
    state,
    latestCapturedAt,
    source,
    capture,
    captureStatus,
    captureError,
    preferences,
    savePreferences,
    reload,
  } = useApp();
  const [busy, setBusy] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const usage = state.capabilities.usageAccess;
  const storage = state.capabilities.appStorageStats;
  const visibility = state.capabilities.packageVisibility;
  const isDemo = state.sourceKind === 'demo';

  /** El usuario elige dónde: nada se escribe a sus espaldas. */
  const exportAs = useCallback(
    async (kind: 'json' | 'apps' | 'changes') => {
      if (!source) {
        return;
      }
      setBusy(kind);
      setNotice(null);
      try {
        setNotice((await source.exportHistory(kind)) ?? 'No se guardó nada.');
      } catch (error) {
        setNotice(error instanceof Error ? error.message : String(error));
      } finally {
        setBusy(null);
      }
    },
    [source],
  );

  /** El permiso se pide al encender el primer aviso, no al abrir la app. */
  const toggleAlert = useCallback(
    async (key: (typeof ALERTS)[number]['key'], on: boolean) => {
      if (on && !(await expansionSource.requestNotifications())) {
        Alert.alert(
          'Android bloquea estos avisos',
          'PHONELOG no tiene permiso para enviar notificaciones. Permítelas en los ajustes de la app y vuelve a encender el aviso.',
          [
            { text: 'Ahora no', style: 'cancel' },
            { text: 'Abrir ajustes', onPress: () => void Linking.openSettings() },
          ],
        );
        return;
      }
      await savePreferences({ [key]: on });
    },
    [savePreferences],
  );

  /** Qué se leerá y para qué, antes de salir hacia los ajustes de Android. */
  const explainUsageAccess = useCallback(() => {
    Alert.alert(
      'Acceso al uso',
      'Si lo concedes, PHONELOG leerá cuánto ocupa cada app, cuánto tiempo la usas y cuándo fue la última vez, también en segundo plano. Se guarda en este teléfono y no se envía a ningún sitio. Es opcional y puedes retirarlo cuando quieras.',
      [
        { text: 'Ahora no', style: 'cancel' },
        { text: 'Ir a Ajustes', onPress: () => void source?.openUsageAccessSettings() },
      ],
    );
  }, [source]);

  /** Acortar lo que se conserva borra en el acto: se avisa antes de hacerlo. */
  const changeRetention = useCallback(
    (days: number) => {
      const current = preferences?.retentionDays ?? 365;
      if (days === 0 || (current !== 0 && days >= current)) {
        void savePreferences({ retentionDays: days });
        return;
      }
      Alert.alert(
        'Conservar menos historial',
        `Se borrarán ahora las capturas de hace más de ${days} días. No se puede deshacer.`,
        [
          { text: 'Cancelar', style: 'cancel' },
          {
            text: 'Borrar lo antiguo',
            style: 'destructive',
            onPress: () => void savePreferences({ retentionDays: days }).then(reload),
          },
        ],
      );
    },
    [preferences?.retentionDays, savePreferences, reload],
  );

  const confirmDelete = useCallback(() => {
    Alert.alert(
      'Borrar todo el historial',
      'Se eliminan todas las capturas y los cambios registrados en este teléfono. ' +
        'No se puede deshacer y no hay copia en ningún otro sitio.',
      [
        { text: 'Cancelar', style: 'cancel' },
        {
          text: 'Borrar',
          style: 'destructive',
          onPress: () => {
            void (async () => {
              if (!source) {
                return;
              }
              setBusy('delete');
              try {
                await source.deleteHistory();
                reload();
                setNotice('Historial borrado.');
              } catch (error) {
                setNotice(error instanceof Error ? error.message : String(error));
              } finally {
                setBusy(null);
              }
            })();
          },
        },
      ],
    );
  }, [source, reload]);

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader
          title="Ajustes"
          subtitle="Observación, permisos, privacidad y datos."
          onBack={onBack}
        />
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={styles.body}>
        <Txt token="subStrong" tone="text2" heading>
          Observación
        </Txt>
        <Card style={styles.card}>
          <Line
            icon="history"
            title="Última captura"
            value={latestCapturedAt ? formatObservedAt(latestCapturedAt) : 'Aún sin capturas'}
          />
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <View style={styles.block}>
            <PrimaryButton
              label={captureStatus === 'capturing' ? 'Capturando…' : 'Capturar ahora'}
              icon="clock"
              onPress={captureStatus === 'capturing' ? undefined : () => void capture()}
            />
            {captureError ? (
              <Txt token="note" tone="coral" style={styles.blockNote}>
                {captureError}
              </Txt>
            ) : null}
          </View>
        </Card>

        <Card style={styles.card}>
          <Line
            icon="clock"
            title="Observar en segundo plano"
            value={
              preferences?.backgroundEnabled
                ? 'Activada — Android decide el momento exacto'
                : 'Desactivada — solo se observa al abrir la app'
            }
            trailing={
              <Switch
                style={styles.switch}
                value={preferences?.backgroundEnabled ?? false}
                disabled={preferences === null || isDemo}
                onValueChange={next => void savePreferences({ backgroundEnabled: next })}
                trackColor={{ true: theme.coral, false: theme.inset }}
                thumbColor="#FFFFFF"
                accessibilityLabel="Alternar observación en segundo plano"
              />
            }
          />
          {preferences?.backgroundEnabled ? (
            <>
              <View style={[styles.divider, { backgroundColor: theme.line }]} />
              <View style={styles.block}>
                <Txt token="rowTitle">Frecuencia mínima</Txt>
                <Txt token="note" tone="text2" style={styles.blockNote}>
                  Es un mínimo, no una cita: Android agrupa el trabajo en segundo plano y puede
                  retrasarlo para ahorrar batería.
                </Txt>
                <ChipRow
                  options={INTERVALS}
                  value={hoursToInterval(preferences.intervalHours)}
                  onChange={label => void savePreferences({ intervalHours: intervalToHours(label) })}
                  style={styles.chips}
                />
              </View>
            </>
          ) : null}
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <Line
            icon="swap"
            title="Capturar al abrir"
            value={
              preferences?.captureOnOpen
                ? 'Sí, si la última ya tiene más de una hora'
                : 'No — solo captura el segundo plano'
            }
            trailing={
              <Switch
                style={styles.switch}
                value={preferences?.captureOnOpen ?? false}
                disabled={preferences === null || isDemo}
                onValueChange={next => void savePreferences({ captureOnOpen: next })}
                trackColor={{ true: theme.coral, false: theme.inset }}
                thumbColor="#FFFFFF"
                accessibilityLabel="Alternar captura al abrir"
              />
            }
          />
        </Card>

        <Txt token="subStrong" tone="text2" style={styles.sectionTitle} heading>
          Avisos
        </Txt>
        <Card style={styles.card}>
          {ALERTS.map(alert => (
            <Line
              key={alert.key}
              icon={alert.icon}
              title={alert.title}
              value={alert.value}
              trailing={
                <Switch
                  style={styles.switch}
                  value={preferences?.[alert.key] ?? false}
                  disabled={preferences === null || isDemo}
                  onValueChange={next => void toggleAlert(alert.key, next)}
                  trackColor={{ true: theme.coral, false: theme.inset }}
                  thumbColor="#FFFFFF"
                  accessibilityLabel={`Avisos de ${alert.title.toLowerCase()}`}
                />
              }
            />
          ))}
          <View style={styles.block}>
            <Txt token="note" tone="text2">
              Como mucho uno al día, sin sonido y nunca de noche. Llegan después de una observación en segundo
              plano{preferences?.backgroundEnabled === false ? ', que ahora está desactivada' : ''}.
            </Txt>
          </View>
        </Card>
        {/* Aviso de bucles de distracción: apagado por defecto y con su propio permiso. */}
        <LoopAlertsCard />

        <Txt token="subStrong" tone="text2" style={styles.sectionTitle} heading>
          Qué puede observar
        </Txt>
        <Card style={styles.card}>
          <Line
            icon="clock"
            title="Acceso al uso"
            value={usage ? 'Concedido' : 'No concedido — el uso no se puede medir'}
            onPress={usage ? undefined : explainUsageAccess}
            trailing={
              usage ? null : (
                <UiIcon name="chevronRight" size={16} color={theme.text3} strokeWidth={2} />
              )
            }
          />
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <Line
            icon="storage"
            title="Tamaño de las apps"
            value={storage ? 'Disponible' : 'No disponible sin acceso al uso'}
          />
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <Line
            icon="apps"
            title="Visibilidad de paquetes"
            value={
              visibility === 'all'
                ? 'Completa'
                : 'Filtrada por Android — puede faltar alguna app'
            }
          />
        </Card>

        <Txt token="subStrong" tone="text2" style={styles.sectionTitle} heading>
          Privacidad y datos
        </Txt>
        <Card style={styles.card}>
          <Line
            icon="shieldCheck"
            title="Origen"
            value={
              isDemo
                ? 'Demostración — cifras sintéticas, no de este dispositivo'
                : 'Observado en este dispositivo'
            }
          />
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <Line
            icon="lock"
            title="Política de privacidad"
            value="Qué se lee, cuándo y cómo borrarlo"
            onPress={onPrivacy}
            trailing={<UiIcon name="chevronRight" size={16} color={theme.text3} strokeWidth={2} />}
          />
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <View style={styles.block}>
            <Txt token="rowTitle">Historial que se conserva</Txt>
            <Txt token="note" tone="text2" style={styles.blockNote}>
              Al acortarlo se borra lo más antiguo, después de confirmarlo.
            </Txt>
            <ChipRow
              options={RETENTIONS}
              value={daysToRetention(preferences?.retentionDays ?? 365)}
              onChange={label => changeRetention(retentionToDays(label))}
              style={styles.chips}
            />
          </View>
        </Card>

        <Card style={styles.card}>
          <Line
            icon="package"
            title="Exportar historial (JSON)"
            value={busy === 'json' ? 'Preparando…' : 'Todas las capturas y cambios'}
            onPress={busy ? undefined : () => void exportAs('json')}
            trailing={<UiIcon name="chevronRight" size={16} color={theme.text3} strokeWidth={2} />}
          />
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <Line
            icon="apps"
            title="Exportar apps (CSV)"
            value={busy === 'apps' ? 'Preparando…' : 'Inventario de la última captura'}
            onPress={busy ? undefined : () => void exportAs('apps')}
            trailing={<UiIcon name="chevronRight" size={16} color={theme.text3} strokeWidth={2} />}
          />
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <Line
            icon="history"
            title="Exportar cambios (CSV)"
            value={busy === 'changes' ? 'Preparando…' : 'Todo lo registrado hasta ahora'}
            onPress={busy ? undefined : () => void exportAs('changes')}
            trailing={<UiIcon name="chevronRight" size={16} color={theme.text3} strokeWidth={2} />}
          />
          <View style={[styles.divider, { backgroundColor: theme.line }]} />
          <Line
            icon="lock"
            title="Borrar todo el historial"
            value={busy === 'delete' ? 'Borrando…' : 'No se puede deshacer'}
            onPress={busy ? undefined : confirmDelete}
            trailing={<UiIcon name="chevronRight" size={16} color={theme.coral} strokeWidth={2} />}
          />
        </Card>

        {notice ? (
          <Txt token="note" tone="text2" style={styles.footnote}>
            {notice}
          </Txt>
        ) : null}

        <Txt token="subStrong" tone="text2" style={styles.sectionTitle} heading>
          Apariencia
        </Txt>
        <Card style={styles.card}>
          <View style={styles.block}>
            <Txt token="rowTitle">Tema</Txt>
            <ChipRow
              options={Object.keys(THEMES)}
              value={Object.keys(THEMES).find(label => THEMES[label] === (preferences?.themeMode ?? 'system'))!}
              onChange={label => void savePreferences({ themeMode: THEMES[label]! })}
              style={styles.chips}
            />
          </View>
        </Card>

        <Txt token="note" tone="text3" style={styles.footnote}>
          PHONELOG guarda el historial en el propio teléfono. No hay cuenta, ni servidor, ni
          telemetría. Al exportar, tú eliges dónde se guarda el archivo.
        </Txt>
      </ScrollView>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  head: {
    paddingHorizontal: space.screen,
    paddingBottom: space.lg,
  },
  body: {
    paddingHorizontal: space.screen,
    paddingBottom: space.xxxl,
  },
  card: {
    marginTop: space.md,
    paddingVertical: space.sm,
  },
  sectionTitle: {
    marginTop: space.xxl,
  },
  line: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    paddingVertical: space.lg,
  },
  lineBody: {
    flex: 1,
    gap: 1,
  },
  // Solo el interruptor responde al dedo: se le da la altura táctil que pide Android.
  switch: {
    height: 48,
  },
  divider: {
    height: StyleSheet.hairlineWidth,
  },
  block: {
    paddingHorizontal: space.lg,
    paddingVertical: space.lg,
    gap: 2,
  },
  blockNote: {
    marginTop: 2,
  },
  chips: {
    marginTop: space.md,
    marginHorizontal: -space.lg,
  },
  footnote: {
    marginTop: space.xxl,
  },
});
