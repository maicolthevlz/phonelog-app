import { ActivityIndicator, ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatObservedAt } from '../../domain/format';
import type { Insight, InsightKind } from '../../platform/types';
import { useApp } from '../../state/AppStateProvider';
import { useInsights } from '../../state/useEngines';
import { Card, EmptyState, PrimaryButton, ScreenHeader, Txt } from '../components';
import { EventTile } from '../icons/AppIcon';
import { UiIcon, type UiIconName } from '../icons/UiIcon';
import { space, useTheme, type Accent } from '../theme';

/**
 * Discover: lo que el historial permite afirmar que **se sale de lo habitual**.
 *
 * Todo lo que se ve aquí lo calcula `InsightsEngine` en el dispositivo: medianas, línea
 * base, umbral relativo y absoluto, mínimo de muestras y huecos de observación. Esta
 * pantalla no decide qué es raro; lo presenta.
 *
 * La regla que gobierna la pantalla vacía: **una lista vacía es una respuesta**. Sin
 * suficientes capturas no hay «habitual» contra el que comparar, y decirlo es más útil
 * que rellenar con hallazgos inventados.
 */

interface Presentation {
  icon: UiIconName;
  accent: (theme: ReturnType<typeof useTheme>) => Accent;
}

const BY_KIND: Record<InsightKind, Presentation> = {
  app_storage_above_usual: { icon: 'storage', accent: theme => theme.coralAccent },
  app_storage_below_usual: { icon: 'storage', accent: theme => theme.green },
  app_usage_above_usual: { icon: 'clock', accent: theme => theme.coralAccent },
  app_usage_below_usual: { icon: 'clock', accent: theme => theme.blue },
  device_free_space_below_usual: { icon: 'storage', accent: theme => theme.coralAccent },
  observation_gap: { icon: 'history', accent: theme => theme.grey },
};

/** Tres niveles, del más leve al más marcado. Es el `magnitude` del motor, sin reinterpretar. */
function magnitudeLabel(magnitude: Insight['magnitude']): string {
  return magnitude === 3 ? 'Muy marcado' : magnitude === 2 ? 'Marcado' : 'Leve';
}

function InsightCard({ insight }: { insight: Insight }) {
  const theme = useTheme();
  const presentation = BY_KIND[insight.kind];
  const accent = presentation.accent(theme);

  return (
    <Card style={styles.card}>
      <View style={styles.cardHead}>
        <EventTile size={34} bg={accent.bg}>
          <UiIcon name={presentation.icon} size={17} color={accent.fg} strokeWidth={2} />
        </EventTile>
        <View style={styles.cardTitle}>
          <Txt token="rowTitle">{insight.title}</Txt>
          <Txt token="note" tone="text3">
            {formatObservedAt(insight.at)} · {magnitudeLabel(insight.magnitude)}
          </Txt>
        </View>
      </View>

      {/* El soporte numérico de la frase: «habitual 1,2–1,4 GB · ahora 1,9 GB». Sin esto,
          el titular sería una opinión. */}
      <Txt token="body" tone="text2" style={styles.detail}>
        {insight.detail}
      </Txt>

      <View style={[styles.basis, { borderTopColor: theme.line }]}>
        <Txt token="note" tone="text3">
          {insight.sampleCount === 1
            ? 'Línea base de 1 captura'
            : `Línea base de ${insight.sampleCount} capturas`}
          {' · confianza '}
          {insight.confidence}
        </Txt>
      </View>
    </Card>
  );
}

export function DiscoverScreen({ onBack }: { onBack: () => void }) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const { state } = useApp();
  const { data, loading, error, refresh } = useInsights();

  const snapshots = state.heads.length;

  const body = () => {
    if (error !== null) {
      return (
        <View style={styles.centered}>
          <Txt token="body" tone="text2" style={styles.centeredText}>
            {error}
          </Txt>
          <PrimaryButton label="Reintentar" onPress={refresh} />
        </View>
      );
    }

    if (data === null) {
      return loading ? (
        <View style={styles.centered}>
          <ActivityIndicator color={theme.coral} />
        </View>
      ) : null;
    }

    if (data.length === 0) {
      // Se distingue «todavía no hay base» de «hay base y nada se sale de lo normal»:
      // son dos situaciones distintas y la segunda es una buena noticia, no un vacío.
      return (
        <EmptyState
          message={
            snapshots < 3
              ? `Con ${snapshots} ${snapshots === 1 ? 'captura' : 'capturas'} todavía no hay un «habitual» con el que comparar. Según se acumule historial, aquí aparecerá lo que se salga de lo normal.`
              : 'Nada se sale de lo habitual en lo observado hasta ahora.'
          }
        />
      );
    }

    return data.map(insight => <InsightCard key={insight.id} insight={insight} />);
  };

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader
          title="Descubrimientos"
          subtitle={
            data !== null && data.length > 0
              ? `${data.length} ${data.length === 1 ? 'hallazgo' : 'hallazgos'} sobre lo habitual`
              : 'Lo que se sale de lo habitual en tu historial.'
          }
          onBack={onBack}
        />
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={styles.body}>
        {body()}

        <Txt token="note" tone="text3" style={styles.footnote}>
          Cada hallazgo compara lo observado ahora con la mediana de tu propio historial. No
          hay modelos ni comparaciones con otros teléfonos: solo tus capturas.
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
    gap: space.lg,
  },
  card: {
    gap: space.md,
  },
  cardHead: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
  },
  cardTitle: {
    flex: 1,
    gap: 1,
  },
  detail: {
    lineHeight: 21,
  },
  basis: {
    borderTopWidth: StyleSheet.hairlineWidth,
    paddingTop: space.md,
  },
  centered: {
    paddingTop: space.xxxl,
    alignItems: 'center',
    gap: space.xxl,
  },
  centeredText: {
    textAlign: 'center',
  },
  footnote: {
    marginTop: space.xl,
  },
});
