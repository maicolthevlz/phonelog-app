import { Pressable, StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import { changeCardBorder, changeDeltaColor, changeDotColor } from '../design/visuals';
import type { ChangeEvent } from '../platform/types';
import { GlyphBadge } from './GlyphBadge';
import { Mono, Sans } from './Text';

/**
 * Tarjeta de un cambio. Tres variantes del prototipo:
 *
 *  - `ficha`: bloque con borde (el borde se ilumina si el cambio es de magnitud 3);
 *  - `linea`: fila separada por un pelo, sin caja;
 *  - `compacto`: una sola línea monoespaciada, para listas densas.
 *
 * El detalle (origen, fecha conocida, confianza) lo pinta el contenedor: aquí solo se
 * decide si está abierto.
 */

export type EventCardVariant = 'ficha' | 'linea' | 'compacto';

interface EventCardProps {
  event: ChangeEvent;
  variant?: EventCardVariant;
  opened?: boolean;
  onToggle?: () => void;
  /** Oculta la flecha de apertura en listas donde el detalle no aplica. */
  interactive?: boolean;
}

export function EventCard({
  event,
  variant = 'ficha',
  opened,
  onToggle,
  interactive = true,
}: EventCardProps) {
  const dot = changeDotColor(event);
  const deltaColor = changeDeltaColor(event);

  const content =
    variant === 'ficha' ? (
      <View style={[styles.ficha, { borderColor: changeCardBorder(event) }]}>
        <View style={styles.head}>
          <GlyphBadge text={event.glyph} size={26} glyphColor={dot} />
          <Mono token="monoMicroWide" tone="faint" style={styles.tag}>
            {event.tag}
          </Mono>
          <Mono token="mono13" style={{ color: deltaColor }}>
            {event.delta}
          </Mono>
        </View>
        <Sans token="bodyStrong" tone="text" style={styles.title}>
          {event.title}
        </Sans>
        {event.sub ? (
          <Sans token="note" tone="faint" style={styles.sub}>
            {event.sub}
          </Sans>
        ) : null}
      </View>
    ) : variant === 'linea' ? (
      <View style={styles.linea}>
        <Mono token="monoMicroWide" style={{ color: dot }}>
          {event.tag}
        </Mono>
        <View style={styles.lineaRow}>
          <Sans token="bodyStrong" tone="text" style={styles.lineaTitle}>
            {event.title}
          </Sans>
          <Mono token="mono14" style={{ color: deltaColor }}>
            {event.delta}
          </Mono>
        </View>
        {event.sub ? (
          <Sans token="note" tone="faint" style={styles.lineaSub}>
            {event.sub}
          </Sans>
        ) : null}
      </View>
    ) : (
      <View style={styles.compacto}>
        <Mono token="monoSm" style={{ color: dot }}>
          {event.glyph}
        </Mono>
        <Sans token="row" tone="text2" style={styles.compactoTitle} numberOfLines={1}>
          {event.title}
        </Sans>
        <Mono token="monoSm" style={{ color: deltaColor }}>
          {event.delta}
        </Mono>
      </View>
    );

  if (!interactive || !onToggle) {
    return content;
  }

  return (
    <Pressable
      onPress={onToggle}
      accessibilityRole="button"
      accessibilityState={{ expanded: Boolean(opened) }}
      style={({ pressed }) => [pressed && styles.pressed]}
    >
      {content}
    </Pressable>
  );
}

const styles = StyleSheet.create({
  ficha: {
    backgroundColor: color.surface,
    borderWidth: hairline,
    paddingHorizontal: space.lg,
    paddingVertical: 13,
  },
  head: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
  },
  tag: {
    flex: 1,
  },
  title: {
    marginTop: space.md,
  },
  sub: {
    marginTop: space.xs,
  },
  linea: {
    paddingTop: 2,
    paddingBottom: 12,
    borderBottomWidth: hairline,
    borderBottomColor: color.lineSoft,
  },
  lineaRow: {
    marginTop: 7,
    flexDirection: 'row',
    alignItems: 'baseline',
    justifyContent: 'space-between',
    gap: space.md,
  },
  lineaTitle: {
    flex: 1,
  },
  lineaSub: {
    marginTop: 5,
  },
  compacto: {
    flexDirection: 'row',
    alignItems: 'baseline',
    gap: space.md,
    paddingTop: 3,
    paddingBottom: 9,
  },
  compactoTitle: {
    flex: 1,
  },
  pressed: {
    backgroundColor: color.surfacePressed,
  },
});
