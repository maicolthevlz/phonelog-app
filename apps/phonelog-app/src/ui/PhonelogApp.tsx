import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { ActivityIndicator, Animated, BackHandler, StatusBar, StyleSheet, View } from 'react-native';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import type { ChangeEvent, ThemePreference } from '../platform/types';
import { useApp } from '../state/AppStateProvider';
import { BottomNav, type NavTab } from './BottomNav';
import { PrimaryButton, Txt } from './components';
import { AppDetailScreen } from './screens/AppDetailScreen';
import { AppsScreen } from './screens/AppsScreen';
import { BatteryScreen } from './screens/BatteryScreen';
import { ChangedScreen } from './screens/ChangedScreen';
import { DiscoverScreen } from './screens/DiscoverScreen';
import { EventSheet } from './screens/EventSheet';
import { HistoryScreen } from './screens/HistoryScreen';
import { HomeScreen } from './screens/HomeScreen';
import { LoopsScreen } from './screens/LoopsScreen';
import { OnboardingScreen, type OnboardingStep } from './screens/OnboardingScreen';
import { PrivacyScreen } from './screens/PrivacyScreen';
import { SettingsScreen } from './screens/SettingsScreen';
import { SpaceScreen } from './screens/SpaceScreen';
import { TimeMachineScreen } from './screens/TimeMachineScreen';
import { ControlCenterScreen } from './screens/ControlCenterScreen';
import { useEnter } from './motion';
import { space, ThemeProvider, useTheme } from './theme';

/**
 * Raíz de la identidad crema/coral: navegación, tema y composición de pantallas.
 *
 * Mantiene su propio estado de navegación en lugar de extender `src/state/state.ts`:
 * aquel describe las pantallas de la identidad latón (cuatro pestañas) y está cubierto
 * por pruebas. Los **datos** sí son los mismos, vía `useApp()`.
 */

type Route =
  | { kind: 'tab'; tab: NavTab }
  | { kind: 'changed' }
  | { kind: 'discover' }
  | { kind: 'battery' }
  | { kind: 'loops' }
  | { kind: 'privacy' }
  | { kind: 'timeMachine' }
  | { kind: 'control' }
  | { kind: 'appDetail'; packageName: string };

const HOME: Route = { kind: 'tab', tab: 'home' };

/** Qué pestaña sigue encendida mientras se ve una pantalla hija. */
function tabOf(stack: Route[]): NavTab {
  for (let index = stack.length - 1; index >= 0; index -= 1) {
    const route = stack[index]!;
    if (route.kind === 'tab') {
      return route.tab;
    }
  }
  return 'home';
}

/** Entrada breve de una pantalla nueva; con «reducir movimiento» aparece ya colocada. */
function ScreenLayer({ visible, children }: { visible: boolean; children: ReactNode }) {
  const progress = useEnter();
  return (
    <Animated.View
      style={[
        styles.layer,
        visible ? null : styles.hidden,
        {
          opacity: progress,
          transform: [{ translateY: progress.interpolate({ inputRange: [0, 1], outputRange: [12, 0] }) }],
        },
      ]}
    >
      {children}
    </Animated.View>
  );
}

function Shell() {
  const theme = useTheme();
  const { state, reload, preferences, savePreferences } = useApp();
  const [onboarding, setOnboarding] = useState<OnboardingStep | null>(1);
  // Pila: volver lleva a donde se estaba, con su desplazamiento y sus filtros intactos.
  const [stack, setStack] = useState<Route[]>([HOME]);
  const [dayIndex, setDayIndex] = useState<number | null>(null);
  const [openEvent, setOpenEvent] = useState<ChangeEvent | null>(null);

  const push = useCallback((route: Route) => setStack(current => [...current, route]), []);
  const back = useCallback(() => setStack(current => (current.length > 1 ? current.slice(0, -1) : current)), []);
  const goTab = useCallback(
    (tab: NavTab) => setStack(tab === 'home' ? [HOME] : [HOME, { kind: 'tab', tab }]),
    [],
  );

  // El botón Atrás de Android deshace el último paso; desde Inicio, sale de la app.
  const depth = stack.length;
  useEffect(() => {
    const subscription = BackHandler.addEventListener('hardwareBackPress', () => {
      if (depth <= 1) {
        return false;
      }
      back();
      return true;
    });
    return () => subscription.remove();
  }, [depth, back]);

  // El cambio de día se guarda en la pila; un historial nuevo puede no tener ese día.
  useEffect(() => setDayIndex(null), [state.heads]);

  /** Aceptar el aviso es lo que permite observar: la primera captura se hace aquí, no antes. */
  const finishOnboarding = useCallback(() => {
    setOnboarding(null);
    void savePreferences({ onboardingDone: true }).then(reload);
  }, [savePreferences, reload]);

  if (state.status === 'error') {
    return (
      <View style={[styles.centered, { backgroundColor: theme.bg }]}>
        <Txt token="body" tone="text2" style={styles.errorText}>
          {state.error ?? 'No se pudo leer el dispositivo.'}
        </Txt>
        <PrimaryButton label="Reintentar" onPress={reload} />
      </View>
    );
  }

  // Hasta conocer las preferencias no se sabe si toca presentación: elegir antes la enseñaría
  // por un fotograma a quien ya la pasó.
  const loading = (
    <View style={[styles.centered, { backgroundColor: theme.bg }]}>
      <ActivityIndicator color={theme.coral} />
      <Txt token="sub" tone="text2">
        Abriendo tu historial…
      </Txt>
    </View>
  );
  if (preferences === null) {
    return loading;
  }

  if (onboarding !== null && !preferences.onboardingDone) {
    return (
      <OnboardingScreen
        step={onboarding}
        // Saltar la introducción no salta el aviso de qué se lee.
        onSkip={() => setOnboarding(3)}
        onNext={() =>
          onboarding < 3 ? setOnboarding((onboarding + 1) as OnboardingStep) : finishOnboarding()
        }
      />
    );
  }

  // Al recargar se conserva lo que hay en pantalla: solo la primera lectura la ocupa entera.
  if (state.status === 'loading' && state.recent.length === 0) {
    return loading;
  }

  const render = (route: Route) => {
    switch (route.kind) {
      case 'control':
        return <ControlCenterScreen onBack={back} onTimeMachine={() => push({ kind: 'timeMachine' })} />;
      case 'timeMachine':
        return <TimeMachineScreen onBack={back} />;
      case 'changed':
        return <ChangedScreen onBack={back} onSelectEvent={setOpenEvent} />;
      case 'discover':
        return <DiscoverScreen onBack={back} />;
      case 'privacy':
        return <PrivacyScreen onBack={back} />;
      case 'battery':
        return <BatteryScreen onBack={back} />;
      case 'loops':
        return <LoopsScreen onBack={back} />;
      case 'appDetail':
        return <AppDetailScreen packageName={route.packageName} onBack={back} onSelectEvent={setOpenEvent} />;
      case 'tab':
      default:
        break;
    }
    switch (route.tab) {
      case 'apps':
        return (
          <AppsScreen onBack={back} onOpenApp={packageName => push({ kind: 'appDetail', packageName })} />
        );
      case 'space':
        return <SpaceScreen onBack={back} />;
      case 'history':
        return (
          <HistoryScreen
            onBack={back}
            onSelectEvent={setOpenEvent}
            onTimeMachine={() => push({ kind: 'timeMachine' })}
          />
        );
      case 'settings':
        return <SettingsScreen onBack={back} onPrivacy={() => push({ kind: 'privacy' })} />;
      case 'home':
      default:
        return (
          <HomeScreen
            dayIndex={dayIndex}
            onPickDay={setDayIndex}
            onOpenCalendar={() => push({ kind: 'changed' })}
            onOpenSettings={() => goTab('settings')}
            onCompare={() => push({ kind: 'changed' })}
            onOpenDiscover={() => push({ kind: 'discover' })}
            onOpenControl={() => push({ kind: 'control' })}
            onOpenBattery={() => push({ kind: 'battery' })}
            onOpenLoops={() => push({ kind: 'loops' })}
            onSelectEvent={setOpenEvent}
            isDemo={state.sourceKind === 'demo'}
          />
        );
    }
  };

  const top = stack[depth - 1]!;
  // Inicio pinta su cabecera negra bajo la barra de estado, así que allí los iconos del
  // sistema van siempre en claro, independientemente del tema.
  const lightStatusBar = top.kind === 'tab' && top.tab === 'home';

  return (
    <View style={[styles.shell, { backgroundColor: theme.bg }]}>
      {/* En 0.88 la barra es translúcida por el tema de Android (edge-to-edge); aquí
          solo se decide el color de sus iconos. */}
      <StatusBar barStyle={lightStatusBar || theme.mode === 'dark' ? 'light-content' : 'dark-content'} />
      <View style={styles.content}>
        {stack.map((route, index) => (
          <ScreenLayer key={`${index}-${route.kind === 'tab' ? route.tab : route.kind}`} visible={index === depth - 1}>
            {render(route)}
          </ScreenLayer>
        ))}
      </View>
      <BottomNav active={tabOf(stack)} onSelect={goTab} />
      <EventSheet event={openEvent} onClose={() => setOpenEvent(null)} />
    </View>
  );
}

/** La de la introducción, la carga y los errores: `Shell` pone la suya encima al navegar. */
function DefaultStatusBar() {
  const theme = useTheme();
  return <StatusBar barStyle={theme.mode === 'dark' ? 'light-content' : 'dark-content'} />;
}

/** @param theme fuerza un tema; sin él manda la preferencia guardada */
export function PhonelogApp({ theme }: { theme?: ThemePreference }) {
  const { preferences } = useApp();
  return (
    <SafeAreaProvider>
      <ThemeProvider preference={theme ?? preferences?.themeMode ?? 'system'}>
        <DefaultStatusBar />
        <Shell />
      </ThemeProvider>
    </SafeAreaProvider>
  );
}

const styles = StyleSheet.create({
  shell: {
    flex: 1,
  },
  content: {
    flex: 1,
  },
  layer: {
    ...StyleSheet.absoluteFill,
  },
  hidden: {
    display: 'none',
  },
  centered: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    gap: space.xxl,
    paddingHorizontal: space.xxl,
  },
  errorText: {
    textAlign: 'center',
  },
});
