import { Modal, Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { confidenceLabel, windowLabel } from '../../domain/derive';
import { formatObservedAt } from '../../domain/format';
import type { ChangeEvent } from '../../platform/types';
import { Press, Txt } from '../components';
import { AppIcon, EventTile } from '../icons/AppIcon';
import { UiIcon } from '../icons/UiIcon';
import { categoryAccent, eventVisual } from '../model';
import { radius, space, useTheme } from '../theme';

/**
 * Detalle de un suceso.
 *
 * Abre desde cualquier línea temporal. Muestra la procedencia y la confianza del dato
 * además del cambio: un suceso sin fuente declarada no es información, es un rumor.
 */

/**
 * Claves que ya tienen fila fija arriba, en minúsculas para comparar sin depender de
 * cómo las escriba el motor (`CONFIANZA`, `Confianza`).
 */
const FIXED_FACTS = new Set(['confianza', 'fuente', 'categoría', 'categoria', 'observado']);

export function EventSheet({
  event,
  onClose,
}: {
  event: ChangeEvent | null;
  onClose: () => void;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();

  if (!event) {
    return null;
  }

  const visual = eventVisual(event);
  const accent = categoryAccent(visual.category, theme);
  const window = windowLabel(event);

  return (
    <Modal visible transparent animationType="slide" onRequestClose={onClose}>
      <Pressable style={styles.backdrop} onPress={onClose} accessibilityLabel="Cerrar" />
      <View
        style={[
          styles.sheet,
          { backgroundColor: theme.bg, paddingBottom: insets.bottom + space.xxl },
        ]}
      >
        <View style={[styles.grabber, { backgroundColor: theme.line }]} />

        <View style={styles.header}>
          {visual.packageName ? (
            <AppIcon packageName={visual.packageName} label={event.title} size={44} />
          ) : (
            <EventTile size={44} bg={accent.bg}>
              <UiIcon name={visual.glyph ?? 'package'} size={21} color={accent.fg} strokeWidth={2} />
            </EventTile>
          )}
          <View style={styles.headerBody}>
            <Txt token="h2" numberOfLines={2}>
              {event.title}
            </Txt>
            <Txt token="sub" tone={event.magnitude === 3 ? 'coral' : 'text2'}>
              {event.delta || event.sub || visual.category}
            </Txt>
          </View>
          <Press onPress={onClose} accessibilityLabel="Cerrar">
            <UiIcon name="arrowLeft" size={20} color={theme.text3} strokeWidth={2} />
          </Press>
        </View>

        <ScrollView showsVerticalScrollIndicator={false} style={styles.scroll}>
          {event.note ? (
            <Txt token="body" tone="text2" style={styles.note}>
              {event.note}
            </Txt>
          ) : null}

          <View style={[styles.facts, { borderColor: theme.line }]}>
            <Fact label="Observado" value={formatObservedAt(event.at)} />
            {window ? <Fact label="Ventana" value={window} /> : null}
            <Fact label="Categoría" value={visual.category} />
            <Fact label="Confianza" value={confidenceLabel(event)} />
            <Fact label="Fuente" value={event.source} />
            {/* El motor repite en `meta` algunas claves que ya tienen fila propia
                («CONFIANZA», «FUENTE»). Enseñarlas dos veces hace dudar de si son dos
                datos distintos, así que se omite el duplicado y se conserva el resto. */}
            {event.meta
              .filter(entry => !FIXED_FACTS.has(entry.k.trim().toLowerCase()))
              .map(entry => (
                <Fact key={entry.k} label={entry.k} value={entry.v} />
              ))}
          </View>
        </ScrollView>
      </View>
    </Modal>
  );
}

function Fact({ label, value }: { label: string; value: string }) {
  const theme = useTheme();
  return (
    <View style={[styles.fact, { borderTopColor: theme.line }]}>
      <Txt token="note" tone="text3">
        {label}
      </Txt>
      <Txt token="sub" style={styles.factValue}>
        {value}
      </Txt>
    </View>
  );
}

const styles = StyleSheet.create({
  backdrop: {
    flex: 1,
    backgroundColor: 'rgba(17,20,24,0.45)',
  },
  sheet: {
    borderTopLeftRadius: radius.sheet,
    borderTopRightRadius: radius.sheet,
    paddingHorizontal: space.xxl,
    paddingTop: space.lg,
    maxHeight: '78%',
  },
  grabber: {
    alignSelf: 'center',
    width: 36,
    height: 4,
    borderRadius: 2,
    marginBottom: space.xl,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
  },
  headerBody: {
    flex: 1,
    gap: 2,
  },
  scroll: {
    marginTop: space.xl,
  },
  note: {
    marginBottom: space.lg,
  },
  facts: {
    borderRadius: radius.md,
    borderWidth: StyleSheet.hairlineWidth,
    overflow: 'hidden',
  },
  fact: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: space.xl,
    paddingHorizontal: space.xl,
    paddingVertical: space.lg,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  factValue: {
    flexShrink: 1,
    textAlign: 'right',
  },
});
