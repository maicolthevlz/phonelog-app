import { ScrollView, StyleSheet, View, useWindowDimensions } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatBytes, formatClock, formatDuration } from '../../domain/format';
import type { ChangeEvent } from '../../platform/types';
import { Appear, DemoBadge, EmptyState, Press, PrimaryButton, Txt, cardShadow } from '../components';
import { EventTile } from '../icons/AppIcon';
import { UiIcon, type UiIconName } from '../icons/UiIcon';
import { useInsights } from '../../state/useEngines';
import { useLoops } from '../../state/useLoops';
import { describeLoop, loopWhen, loopsCaption } from '../../domain/loops';
import {
  formatCapacity,
  useBatteryModel,
  useDayEvents,
  useDayOptions,
  useOverview,
} from '../model';
import { Timeline } from '../Timeline';
import { radius, space, type Accent, useTheme } from '../theme';

/**
 * Inicio: cabecera negra con selector de días sobre una hoja crema con el estado
 * actual y la línea temporal del día elegido.
 *
 * La composición (oscuro arriba, crema abajo con esquinas muy redondeadas) es la seña
 * de identidad de la pantalla y se mantiene igual en modo claro y oscuro.
 */

const MINUS = '−';

function DeltaLine({ delta, unit }: { delta: string | null; unit: string }) {
  const theme = useTheme();
  if (!delta) {
    return (
      <Txt token="note" tone="text3" numberOfLines={1}>
        sin referencia
      </Txt>
    );
  }
  const negative = delta.startsWith(MINUS);
  return (
    <View style={styles.deltaLine}>
      <UiIcon
        name={negative ? 'arrowDown' : 'arrowUp'}
        size={12}
        color={theme.coral}
        strokeWidth={2.6}
      />
      <Txt token="noteStrong" tone="coral" numberOfLines={1}>
        {negative ? delta.slice(1) : delta}
      </Txt>
      <Txt token="note" tone="text3" numberOfLines={1}>
        {unit}
      </Txt>
    </View>
  );
}

function StatCard({
  icon,
  accent,
  value,
  label,
  delta,
  compact,
  stacked,
  comparedTo,
}: {
  icon: UiIconName;
  accent: Accent;
  value: string;
  label: string;
  delta: string | null;
  /** Pantallas estrechas: la métrica baja de cuerpo para no recortarse. */
  compact: boolean;
  /** Letra grande: cada métrica ocupa su propia fila. */
  stacked: boolean;
  /** Contra qué se compara, en palabras. `null` si no hay día anterior observado. */
  comparedTo: string | null;
}) {
  const theme = useTheme();
  return (
    <View
      style={[
        styles.stat,
        stacked ? null : styles.statShare,
        compact ? styles.statCompact : null,
        { backgroundColor: theme.surface },
        cardShadow(theme),
      ]}
    >
      <EventTile size={compact ? 26 : 30} bg={accent.bg}>
        <UiIcon name={icon} size={compact ? 14 : 16} color={accent.fg} strokeWidth={2} />
      </EventTile>
      <View style={styles.statText}>
        <Txt token={compact ? 'metricSm' : 'metric'} numberOfLines={1}>
          {value}
        </Txt>
        <Txt token="note" tone="text2" numberOfLines={2}>
          {label}
        </Txt>
      </View>
      <DeltaLine
        delta={delta}
        unit={
          comparedTo === null
            ? ''
            : compact
              ? comparedTo.replace('respecto a ', 'vs. ').replace('respecto al ', 'vs. ')
              : comparedTo
        }
      />
    </View>
  );
}

function signed(value: number, render: (abs: number) => string): string {
  return `${value < 0 ? MINUS : '+'}${render(Math.abs(value))}`;
}

/** Acceso a una sección que vive fuera de la barra inferior (Descubre, Batería). */
function Shortcut({
  icon,
  title,
  caption,
  accent,
  onPress,
}: {
  icon: UiIconName;
  title: string;
  caption: string;
  accent: Accent;
  onPress: () => void;
}) {
  const theme = useTheme();
  return (
    <Press onPress={onPress} accessibilityLabel={`${title}. ${caption}`} style={styles.shortcutPress}>
      <View style={[styles.shortcut, { backgroundColor: theme.surface }, cardShadow(theme)]}>
        <EventTile size={32} bg={accent.bg}>
          <UiIcon name={icon} size={17} color={accent.fg} strokeWidth={2} />
        </EventTile>
        <View style={styles.shortcutBody}>
          <Txt token="rowTitle" numberOfLines={1}>
            {title}
          </Txt>
          <Txt token="note" tone="text2" numberOfLines={1}>
            {caption}
          </Txt>
        </View>
        <UiIcon name="chevronRight" size={16} color={theme.text3} strokeWidth={2} />
      </View>
    </Press>
  );
}

/**
 * Aviso «en el momento»: si al abrir PhoneLog acaba de terminar un bucle, se dice arriba
 * del todo, antes que cualquier cifra. Es cuando el dato sirve de algo.
 */
function LoopMoment({ text, when, onPress }: { text: string; when: string; onPress: () => void }) {
  const theme = useTheme();
  return (
    <Press onPress={onPress} accessibilityLabel="Ver bucles de distracción" style={styles.momentPress}>
      <View style={[styles.moment, { backgroundColor: theme.coralSoft }]}>
        <UiIcon name="swap" size={18} color={theme.coral} strokeWidth={2.2} />
        <View style={styles.momentBody}>
          <Txt token="noteStrong" tone="coral">
            {when} · bucle de distracción
          </Txt>
          <Txt token="sub">{text}</Txt>
        </View>
        <UiIcon name="chevronRight" size={16} color={theme.coral} strokeWidth={2} />
      </View>
    </Press>
  );
}

export function HomeScreen({
  dayIndex,
  onPickDay,
  onOpenCalendar,
  onOpenSettings,
  onCompare,
  onOpenDiscover,
  onOpenControl,
  onOpenBattery,
  onOpenLoops,
  onSelectEvent,
  isDemo,
}: {
  dayIndex: number | null;
  onPickDay: (index: number) => void;
  onOpenCalendar: () => void;
  onOpenSettings: () => void;
  onCompare: () => void;
  onOpenDiscover: () => void;
  onOpenControl?: () => void;
  onOpenBattery: () => void;
  /** Bucles de distracción. Opcional: sin él no se pinta ni el atajo ni el aviso. */
  onOpenLoops?: () => void;
  onSelectEvent: (event: ChangeEvent) => void;
  isDemo: boolean;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const { width, fontScale } = useWindowDimensions();
  // Por debajo de 360 px las tres tarjetas de estado no caben con el cuerpo grande.
  const compact = width < 360;
  const largeText = fontScale > 1.3;
  const days = useDayOptions(4);
  const resolvedIndex = dayIndex ?? days[0]?.index ?? 0;
  const overview = useOverview(resolvedIndex);
  const events = useDayEvents(resolvedIndex);
  // Los accesos muestran su dato, no solo su nombre: un botón que no dice nada hasta
  // pulsarlo es decoración.
  const { data: insights } = useInsights();
  const loops = useLoops();
  const battery = useBatteryModel('7 días');
  const selectedDay = days.find(day => day.index === resolvedIndex) ?? days[0];

  return (
    <View style={[styles.screen, { backgroundColor: theme.headerBg }]}>
      <View style={[styles.header, { paddingTop: insets.top + space.lg }]}>
        <View style={styles.brandRow}>
          <Txt token="brand" style={styles.brand}>
            PHONELOG
          </Txt>
          <Press onPress={onOpenSettings} accessibilityLabel="Ajustes">
            <UiIcon name="settings" size={22} color="#FFFFFF" strokeWidth={1.9} />
          </Press>
        </View>

        <ScrollView
          horizontal
          showsHorizontalScrollIndicator={false}
          contentContainerStyle={styles.dayStrip}
        >
          {days.map(day => {
            const active = day.index === resolvedIndex;
            return (
              <Press
                key={day.capturedAt}
                onPress={() => onPickDay(day.index)}
                accessibilityLabel={`${day.label} ${day.date}`}
              >
                <View
                  style={[
                    styles.day,
                    { backgroundColor: active ? theme.coral : 'rgba(255,255,255,0.08)' },
                  ]}
                >
                  <Txt token="bodyStrong" style={styles.dayLabel}>
                    {day.label}
                  </Txt>
                  <Txt token="note" style={active ? styles.dayDateActive : styles.dayDate}>
                    {day.date}
                  </Txt>
                </View>
              </Press>
            );
          })}

          <Press onPress={onOpenCalendar} accessibilityLabel="Elegir otra fecha">
            <View style={[styles.calendar, { backgroundColor: 'rgba(255,255,255,0.08)' }]}>
              <UiIcon name="calendar" size={21} color="#FFFFFF" strokeWidth={1.9} />
            </View>
          </Press>
        </ScrollView>
      </View>

      <View style={[styles.sheet, { backgroundColor: theme.bg }]}>
        <ScrollView
          showsVerticalScrollIndicator={false}
          contentContainerStyle={styles.sheetContent}
        >
          {onOpenControl ? (
            <View style={styles.control}>
              <PrimaryButton label="Centro de control" onPress={onOpenControl} />
            </View>
          ) : null}
          {onOpenLoops && loops.summary?.recent ? (
            <LoopMoment
              text={describeLoop(loops.summary.recent, loops.labelOf)}
              when={loopWhen(loops.summary.recent, Date.now())}
              onPress={onOpenLoops}
            />
          ) : null}
          <View style={styles.sectionHead}>
            <Txt token="h2">Estado actual</Txt>
            {overview?.observedAt ? (
              <Txt token="note" tone="text3">
                Actualizado · {formatClock(overview.observedAt)}
              </Txt>
            ) : null}
          </View>

          {overview ? (
            <View style={[styles.statRow, largeText ? styles.statColumn : null]}>
              <StatCard
                stacked={largeText}
                compact={compact}
                icon="storage"
                accent={theme.green}
                value={formatBytes(overview.freeBytes)}
                label={
                  overview.totalBytes !== null
                    ? `libres de ${formatCapacity(overview.totalBytes)}`
                    : 'espacio libre'
                }
                delta={
                  overview.freeDelta !== null && overview.freeDelta !== 0
                    ? signed(overview.freeDelta, formatBytes)
                    : null
                }
                comparedTo={overview.comparedToLabel}
              />
              <StatCard
                stacked={largeText}
                compact={compact}
                icon="apps"
                accent={theme.grey}
                value={String(overview.appsObserved)}
                label="aplicaciones"
                delta={overview.appsDelta !== 0 ? signed(overview.appsDelta, String) : null}
                comparedTo={overview.comparedToLabel}
              />
              {/* Sin acceso de uso no hay cifra que enseñar. Un guion y el motivo caben
                  en la tarjeta; «no disponible» en tipografía de métrica se cortaba a
                  media palabra. */}
              <StatCard
                stacked={largeText}
                compact={compact}
                icon="clock"
                accent={theme.blue}
                value={overview.usageMillis === null ? '—' : formatDuration(overview.usageMillis)}
                label={overview.usageMillis === null ? 'uso: falta permiso' : overview.usageLabel}
                delta={null}
                comparedTo={null}
              />
            </View>
          ) : null}

          {/* Descubre y Batería no caben en la barra inferior sin apretarla a seis
              destinos, así que entran por aquí, con su dato a la vista en lugar de un
              rótulo suelto. */}
          <View style={styles.shortcuts}>
            <Shortcut
              icon="sparkle"
              title="Descubrimientos"
              caption={
                insights === null
                  ? 'Leyendo el historial…'
                  : insights.length === 0
                    ? 'Nada fuera de lo habitual'
                    : `${insights.length} ${insights.length === 1 ? 'hallazgo' : 'hallazgos'} sobre lo habitual`
              }
              accent={theme.coralAccent}
              onPress={onOpenDiscover}
            />
            <Shortcut
              icon="battery"
              title="Batería"
              caption={
                battery?.levelPercent == null
                  ? 'Sin lectura declarada'
                  : `${battery.levelPercent}%${battery.charging ? ' · cargando' : ''}`
              }
              accent={theme.green}
              onPress={onOpenBattery}
            />
            {onOpenLoops ? (
              <Shortcut
                icon="swap"
                title="Bucles de distracción"
                caption={loopsCaption(loops.summary, loops.available)}
                accent={theme.blue}
                onPress={onOpenLoops}
              />
            ) : null}
          </View>

          {isDemo ? (
            <View style={styles.demoRow}>
              <DemoBadge />
            </View>
          ) : null}

          <View style={styles.timelineHead}>
            <Txt token="hero">{selectedDay?.label ?? 'Hoy'}</Txt>
            <Txt token="sub" tone="text2">
              {events.length === 1 ? '1 cambio observado' : `${events.length} cambios observados`}
            </Txt>
          </View>

          {events.length > 0 ? (
            <Timeline events={events} onSelect={onSelectEvent} />
          ) : (
            <EmptyState message="Sin cambios observados este día." />
          )}

          <Appear index={6}>
            <PrimaryButton
              label="¿Qué cambió desde…?"
              icon="swap"
              onPress={onCompare}
              style={styles.cta}
            />
          </Appear>
        </ScrollView>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  header: {
    paddingHorizontal: space.screen,
    paddingBottom: space.xxl,
    gap: space.xl,
  },
  brandRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  brand: {
    color: '#FFFFFF',
  },
  dayStrip: {
    gap: space.md,
    paddingRight: space.screen,
  },
  day: {
    minWidth: 68,
    minHeight: 58,
    paddingHorizontal: space.sm,
    borderRadius: radius.md,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 1,
  },
  dayLabel: {
    color: '#FFFFFF',
  },
  dayDate: {
    color: 'rgba(255,255,255,0.55)',
  },
  dayDateActive: {
    color: 'rgba(255,255,255,0.85)',
  },
  calendar: {
    width: 54,
    minHeight: 58,
    borderRadius: radius.md,
    alignItems: 'center',
    justifyContent: 'center',
  },
  sheet: {
    flex: 1,
    borderTopLeftRadius: radius.sheet,
    borderTopRightRadius: radius.sheet,
    overflow: 'hidden',
  },
  sheetContent: {
    paddingHorizontal: space.screen,
    paddingTop: space.xxl,
    paddingBottom: space.xxxl,
  },
  control: {
    marginBottom: space.xxl,
  },
  sectionHead: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'baseline',
    justifyContent: 'space-between',
    columnGap: space.md,
    marginBottom: space.lg,
  },
  statRow: {
    flexDirection: 'row',
    gap: space.md,
  },
  statColumn: {
    flexDirection: 'column',
  },
  statShare: {
    flex: 1,
  },
  stat: {
    borderRadius: radius.md,
    padding: space.lg,
    gap: space.md,
  },
  statCompact: {
    padding: space.md,
    gap: space.sm,
  },
  statText: {
    gap: 1,
  },
  momentPress: {
    borderRadius: radius.xl,
    marginBottom: space.xl,
  },
  moment: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
    paddingHorizontal: space.xl,
    paddingVertical: space.lg,
    borderRadius: radius.xl,
  },
  momentBody: {
    flex: 1,
    gap: 2,
  },
  delta: {
    gap: 1,
  },
  deltaLine: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 2,
    flexWrap: 'wrap',
  },
  shortcuts: {
    marginTop: space.xl,
    gap: space.md,
  },
  shortcutPress: {
    borderRadius: radius.xl,
  },
  shortcut: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    paddingHorizontal: space.xl,
    paddingVertical: space.lg,
    borderRadius: radius.xl,
  },
  shortcutBody: {
    flex: 1,
    gap: 1,
  },
  demoRow: {
    marginTop: space.lg,
  },
  timelineHead: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'baseline',
    justifyContent: 'space-between',
    columnGap: space.md,
    marginTop: space.xxl,
    marginBottom: space.md,
  },
  cta: {
    marginTop: space.xxl,
  },
});
