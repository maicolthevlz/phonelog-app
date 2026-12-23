import { StyleSheet, View } from 'react-native';
import { formatClock } from '../domain/format';
import type { ChangeEvent } from '../platform/types';
import { Appear, Press, Txt } from './components';
import { AppIcon, EventTile } from './icons/AppIcon';
import { UiIcon } from './icons/UiIcon';
import { categoryAccent, describeEvent, eventVisual, useAppLabels } from './model';
import { space, useTheme } from './theme';

/**
 * Línea temporal vertical: hora, raíl con nodo de color, marca de la app, texto y
 * chevrón. La comparten Inicio y Historial; cambia el tema, no la estructura.
 */

/** Ancho de la columna de la hora; fija para que todos los nodos queden alineados. */
const TIME_WIDTH = 38;
const NODE_SIZE = 9;

export function TimelineRow({
  event,
  index,
  isLast,
  label,
  onPress,
}: {
  event: ChangeEvent;
  index: number;
  isLast: boolean;
  /** Nombre visible de la app, cuando el cambio es de una app. */
  label?: string;
  onPress?: () => void;
}) {
  const theme = useTheme();
  const visual = eventVisual(event);
  const accent = categoryAccent(visual.category, theme);
  const copy = describeEvent(event, label);
  // La magnitud 3 es la que el motor marca como destacada: va en coral.
  const detailTone = event.magnitude === 3 ? 'coral' : 'text2';

  return (
    <Appear index={index}>
      <Press onPress={onPress} accessibilityLabel={`${copy.headline}. ${copy.detail}`}>
        <View style={styles.row}>
          <Txt token="time" tone="text3" style={styles.time}>
            {formatClock(event.at)}
          </Txt>

          <View style={styles.rail}>
            <View style={[styles.node, { backgroundColor: accent.fg }]} />
            {!isLast ? <View style={[styles.railLine, { backgroundColor: theme.rail }]} /> : null}
          </View>

          <View style={styles.card}>
            {visual.packageName ? (
              <AppIcon packageName={visual.packageName} label={copy.headline} size={34} />
            ) : (
              <EventTile size={34} bg={accent.bg}>
                <UiIcon name={visual.glyph ?? 'package'} size={17} color={accent.fg} strokeWidth={2} />
              </EventTile>
            )}

            <View style={styles.body}>
              <Txt token="rowTitle" numberOfLines={1}>
                {copy.headline}
              </Txt>
              {copy.detail ? (
                <Txt token="sub" tone={detailTone} numberOfLines={1}>
                  {copy.detail}
                </Txt>
              ) : null}
            </View>

            {onPress ? (
              <UiIcon name="chevronRight" size={17} color={theme.text3} strokeWidth={2} />
            ) : null}
          </View>
        </View>
      </Press>
    </Appear>
  );
}

export function Timeline({
  events,
  onSelect,
}: {
  events: ChangeEvent[];
  onSelect?: (event: ChangeEvent) => void;
}) {
  const labels = useAppLabels();
  return (
    <View>
      {events.map((event, index) => (
        <TimelineRow
          key={event.id}
          event={event}
          index={index}
          isLast={index === events.length - 1}
          label={event.packageName ? labels.get(event.packageName) : undefined}
          onPress={onSelect ? () => onSelect(event) : undefined}
        />
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: 'row',
    alignItems: 'stretch',
  },
  time: {
    width: TIME_WIDTH,
    paddingTop: 20,
  },
  rail: {
    width: 18,
    alignItems: 'center',
  },
  node: {
    width: NODE_SIZE,
    height: NODE_SIZE,
    borderRadius: NODE_SIZE / 2,
    marginTop: 22,
  },
  railLine: {
    flex: 1,
    width: 1.5,
    marginTop: 4,
    borderRadius: 1,
  },
  card: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    paddingVertical: space.lg,
    paddingLeft: space.md,
    minHeight: 58,
  },
  body: {
    flex: 1,
    gap: 1,
  },
});
