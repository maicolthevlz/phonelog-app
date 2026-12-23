import { ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { formatDuration } from '../../domain/format';
import { describeLoop, loopWhen } from '../../domain/loops';
import type { DistractionLoop } from '../../platform/types';
import { useLoops } from '../../state/useLoops';
import { Card, EmptyState, ScreenHeader, SectionTitle, Txt } from '../components';
import { AppIcon } from '../icons/AppIcon';
import { LoopAlertsCard } from '../LoopAlertsCard';
import { radius, space, useTheme } from '../theme';

/**
 * Bucles de distracción: rachas de saltos cortos entre apps que vuelven a las mismas.
 *
 * Lo detecta el núcleo en el teléfono con los eventos de uso de Android de las últimas
 * 24 h. Android solo conserva esos eventos unos días, y PhoneLog no los guarda: esta
 * pantalla es una ventana al pasado reciente, no un historial.
 */

function Figure({ value, label }: { value: string; label: string }) {
  return (
    <View style={styles.figure}>
      <Txt token="metric" numberOfLines={1}>
        {value}
      </Txt>
      <Txt token="note" tone="text2" numberOfLines={1}>
        {label}
      </Txt>
    </View>
  );
}

function LoopCard({
  loop,
  labelOf,
  now,
}: {
  loop: DistractionLoop;
  labelOf: (packageName: string) => string;
  now: number;
}) {
  const theme = useTheme();
  const recent = loop.ongoing || now - Date.parse(loop.end) < 15 * 60_000;
  return (
    <Card style={recent ? [styles.recent, { borderColor: theme.coral }] : undefined}>
      <View style={styles.cardHead}>
        <Txt token="noteStrong" tone={recent ? 'coral' : 'text2'}>
          {loopWhen(loop, now)}
        </Txt>
        <Txt token="note" tone="text3">
          {formatDuration(loop.durationMillis)}
        </Txt>
      </View>
      <Txt token="rowTitle" style={styles.cardTitle}>
        {describeLoop(loop, labelOf)}
      </Txt>
      <View style={styles.apps}>
        {loop.apps.map(app => (
          <View key={app.packageName} style={[styles.app, { backgroundColor: theme.inset }]}>
            <AppIcon packageName={app.packageName} label={labelOf(app.packageName)} size={22} />
            <Txt token="noteStrong" numberOfLines={1}>
              {app.visits}×
            </Txt>
          </View>
        ))}
      </View>
    </Card>
  );
}

export function LoopsScreen({ onBack }: { onBack: () => void }) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const { loops, summary, error, available, labelOf } = useLoops();
  const now = Date.now();

  const body = () => {
    if (!available) {
      return (
        <EmptyState message="Para ver los bucles, PhoneLog necesita el acceso de uso. Puedes darlo desde Ajustes." />
      );
    }
    if (error) {
      return <EmptyState message={`No se pudo leer el uso reciente: ${error}`} />;
    }
    if (loops === null || summary === null) {
      return <EmptyState message="Leyendo el uso reciente…" />;
    }
    if (loops.length === 0) {
      return (
        <EmptyState message="Ningún bucle en las últimas 24 h. Usaste apps, pero sin dar vueltas entre ellas." />
      );
    }
    return (
      <>
        <Card>
          <View style={styles.figures}>
            <Figure value={String(summary.count)} label={summary.count === 1 ? 'bucle' : 'bucles'} />
            <Figure value={formatDuration(summary.totalMillis)} label="dando vueltas" />
            <Figure value={String(summary.hops)} label="saltos" />
          </View>
        </Card>
        <SectionTitle title="Últimas 24 h" caption="El más reciente primero." />
        {[...loops].reverse().map(loop => (
          <LoopCard key={loop.start} loop={loop} labelOf={labelOf} now={now} />
        ))}
      </>
    );
  };

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.head}>
        <ScreenHeader
          title="Bucles"
          subtitle="Cuando saltas entre apps sin quedarte en ninguna."
          onBack={onBack}
        />
      </View>
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={styles.body}>
        {body()}
        {available ? <LoopAlertsCard /> : null}
        <Txt token="note" tone="text3" style={styles.footnote}>
          Un bucle son al menos 6 visitas seguidas de menos de minuto y medio, entre dos o más apps,
          volviendo al menos 3 veces a una ya abierta. Pasar por el inicio no cuenta. Se calcula en
          el teléfono con los eventos de uso de Android y no se guarda.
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
  figures: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    gap: space.md,
  },
  figure: {
    flex: 1,
    gap: 2,
  },
  recent: {
    borderWidth: 1,
  },
  cardHead: {
    flexDirection: 'row',
    justifyContent: 'space-between',
    alignItems: 'center',
  },
  cardTitle: {
    marginTop: space.sm,
  },
  apps: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: space.sm,
    marginTop: space.md,
  },
  app: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.xs,
    paddingVertical: space.xs,
    paddingLeft: space.xs,
    paddingRight: space.md,
    borderRadius: radius.pill,
  },
  footnote: {
    marginTop: space.md,
  },
});
