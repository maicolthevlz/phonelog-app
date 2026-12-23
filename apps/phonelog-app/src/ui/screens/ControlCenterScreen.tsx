import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { ActivityIndicator, KeyboardAvoidingView, ScrollView, StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { expansionSource as source, type HistoryReport } from '../../platform/expansionSource';
import { useApp } from '../../state/AppStateProvider';
import { ChipRow, DemoBadge, ScreenHeader, Txt } from '../components';
import { AnalysisPanel } from '../control/AnalysisPanel';
import { CleanerPanel } from '../control/CleanerPanel';
import { HistoryPanel } from '../control/HistoryPanel';
import { SecurityPanel } from '../control/SecurityPanel';
import { TaskStatus, useTask } from '../control/task';
import { space, useTheme } from '../theme';

const AREAS = ['Historial', 'Análisis', 'Seguridad', 'Limpieza'] as const;
type Area = (typeof AREAS)[number];

/**
 * Centro de control: las cuatro herramientas que van más allá de mirar el historial.
 *
 * Cada panel conserva lo suyo al cambiar de pestaña: un análisis que tardó diez segundos no se
 * pierde por ir a mirar otra cosa.
 */
export function ControlCenterScreen({ onBack, onTimeMachine }: { onBack: () => void; onTimeMachine: () => void }) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const { state, reload } = useApp();
  const task = useTask();
  const [area, setArea] = useState<Area>('Historial');
  const [visited, setVisited] = useState<ReadonlySet<Area>>(new Set<Area>(['Historial']));
  const [report, setReport] = useState<HistoryReport | null>(null);
  const [reportError, setReportError] = useState<string | null>(null);

  // Se rehace cuando cambia el historial: tras una captura o una restauración. Va por su cuenta
  // y no como tarea, para no borrar el resultado de lo que el usuario acaba de hacer.
  useEffect(() => {
    let current = true;
    source.analyze().then(
      value => {
        if (current) {
          setReport(value);
          setReportError(null);
        }
      },
      error => (current ? setReportError(error instanceof Error ? error.message : String(error)) : undefined),
    );
    return () => {
      current = false;
    };
  }, [state.heads]);

  const open = useCallback((next: Area) => {
    setArea(next);
    setVisited(current => new Set(current).add(next));
  }, []);

  const panels: Record<Area, ReactNode> = {
    Historial: <HistoryPanel task={task} report={report} onTimeMachine={onTimeMachine} onRestored={reload} />,
    Análisis: <AnalysisPanel task={task} report={report} />,
    Seguridad: <SecurityPanel task={task} />,
    Limpieza: <CleanerPanel task={task} onCacheCleared={reload} />,
  };

  return (
    // La app dibuja de borde a borde y Android ya no encoge la ventana: sin esto el teclado
    // tapa el botón que va debajo de una contraseña.
    <KeyboardAvoidingView
      behavior="padding"
      style={[
        styles.screen,
        {
          backgroundColor: theme.bg,
          paddingTop: insets.top + space.lg,
          paddingLeft: insets.left,
          paddingRight: insets.right,
        },
      ]}
    >
      <View style={styles.head}>
        <ScreenHeader title="Centro de control" onBack={onBack} />
        <ChipRow options={AREAS} value={area} onChange={open} />
        {state.sourceKind === 'demo' ? <DemoBadge /> : null}
        <TaskStatus task={task} />
      </View>
      {AREAS.filter(name => visited.has(name)).map(name => (
        <ScrollView
          key={name}
          style={name === area ? styles.scroll : styles.hidden}
          contentContainerStyle={styles.body}
          keyboardShouldPersistTaps="handled"
          showsVerticalScrollIndicator={false}
        >
          {report === null && (name === 'Historial' || name === 'Análisis') ? (
            <View style={styles.reading} accessibilityLiveRegion="polite">
              {reportError === null ? <ActivityIndicator color={theme.coral} /> : null}
              <Txt token="sub" tone="text2" style={styles.readingText}>
                {reportError ?? 'Repasando todo tu historial…'}
              </Txt>
            </View>
          ) : null}
          {panels[name]}
        </ScrollView>
      ))}
    </KeyboardAvoidingView>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
  },
  head: {
    paddingHorizontal: space.screen,
    paddingBottom: space.lg,
    gap: space.lg,
  },
  scroll: {
    flex: 1,
  },
  reading: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    paddingBottom: space.lg,
  },
  readingText: {
    flex: 1,
  },
  hidden: {
    display: 'none',
  },
  body: {
    paddingHorizontal: space.screen,
    paddingBottom: space.xxxl,
  },
});
