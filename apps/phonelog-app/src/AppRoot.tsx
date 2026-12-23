import { StyleSheet, View } from 'react-native';
import { Button } from './components/Button';
import { DemoNotice } from './components/DemoNotice';
import { TabBar, type TabDefinition } from './components/TabBar';
import { Mono } from './components/Text';
import { color, space } from './design/tokens';
import { DEFAULT_VARIANTS, VariantsProvider, type DesignVariants } from './design/variants';
import { formatClock } from './domain/format';
import { AppDetailScreen } from './screens/AppDetailScreen';
import { AppsScreen } from './screens/AppsScreen';
import { ChangesScreen } from './screens/ChangesScreen';
import { CompareScreen } from './screens/CompareScreen';
import { HomeScreen } from './screens/HomeScreen';
import { OnboardingScreen } from './screens/OnboardingScreen';
import { useApp } from './state/AppStateProvider';
import type { AppTab } from './state/state';

/**
 * Raíz de la aplicación: resuelve carga/error y compone pantalla + navegación.
 *
 * `variants` son las variantes visuales del prototipo (ADR-0005): existen como props
 * para poder compararlas en desarrollo, nunca como control de usuario.
 */

const TABS: TabDefinition[] = [
  { key: 'home', label: 'INICIO', glyph: '◆' },
  { key: 'changes', label: 'CAMBIOS', glyph: '≡' },
  { key: 'apps', label: 'APPS', glyph: '▦' },
  { key: 'compare', label: 'COMPARAR', glyph: '⇄' },
];

export function AppRoot({ variants = DEFAULT_VARIANTS }: { variants?: DesignVariants }) {
  const { state, dispatch, reload, latestCapturedAt } = useApp();

  if (state.status === 'loading') {
    return (
      <View style={styles.centered}>
        <Mono token="monoSm" tone="faint2">
          Leyendo lo que Android permite observar…
        </Mono>
      </View>
    );
  }

  if (state.status === 'error') {
    return (
      <View style={styles.centered}>
        <Mono token="monoSm" tone="text3" style={styles.errorText}>
          {state.error ?? 'No se pudo leer el dispositivo.'}
        </Mono>
        <Button label="Reintentar" onPress={reload} variant="outline" />
      </View>
    );
  }

  if (state.screen === 'onboarding') {
    return (
      <VariantsProvider variants={variants}>
        <OnboardingScreen />
      </VariantsProvider>
    );
  }

  const screen = (() => {
    switch (state.screen) {
      case 'changes':
        return <ChangesScreen />;
      case 'apps':
        return <AppsScreen />;
      case 'appDetail':
        return <AppDetailScreen />;
      case 'compare':
        return <CompareScreen />;
      case 'home':
      default:
        return <HomeScreen />;
    }
  })();

  return (
    <VariantsProvider variants={variants}>
      <View style={styles.shell}>
        <View style={styles.content}>{screen}</View>
        {state.sourceKind === 'demo' ? <DemoNotice /> : null}
        <TabBar
          variant={variants.nav}
          tabs={TABS}
          activeKey={state.tab}
          onSelect={key =>
            dispatch({ type: 'nav', screen: key as AppTab, tab: key as AppTab })
          }
          stamp={latestCapturedAt ? `OBSERVADO ${formatClock(latestCapturedAt)}` : undefined}
        />
      </View>
    </VariantsProvider>
  );
}

const styles = StyleSheet.create({
  shell: {
    flex: 1,
    backgroundColor: color.bg,
  },
  content: {
    flex: 1,
  },
  centered: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    gap: space.xl,
    paddingHorizontal: space.xxl,
    backgroundColor: color.bg,
  },
  errorText: {
    textAlign: 'center',
  },
});
