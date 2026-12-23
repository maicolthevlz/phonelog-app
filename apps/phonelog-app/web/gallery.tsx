import type { ReactNode } from 'react';
import { createRoot } from 'react-dom/client';
import { View } from 'react-native';
import { SafeAreaFrameContext, SafeAreaInsetsContext } from 'react-native-safe-area-context';
import { AppStateProvider } from '../src/state/AppStateProvider';
import { BottomNav } from '../src/ui/BottomNav';
import { Txt } from '../src/ui/components';
import { AppsScreen } from '../src/ui/screens/AppsScreen';
import { ChangedScreen } from '../src/ui/screens/ChangedScreen';
import { HistoryScreen } from '../src/ui/screens/HistoryScreen';
import { HomeScreen } from '../src/ui/screens/HomeScreen';
import { OnboardingScreen, type OnboardingStep } from '../src/ui/screens/OnboardingScreen';
import { SettingsScreen } from '../src/ui/screens/SettingsScreen';
import { SpaceScreen } from '../src/ui/screens/SpaceScreen';
import { ThemeProvider, useTheme, type ThemeMode } from '../src/ui/theme';

/**
 * Galería de desarrollo: todas las pantallas a la vez, en marcos de 390×844, para poder
 * compararlas con la referencia de un vistazo y capturarlas. Nunca se empaqueta.
 */

const noop = () => {};

/** Teléfono Android de referencia: 390 × 844 con barra de estado y barra de gestos. */
const FRAME = { x: 0, y: 0, width: 390, height: 844 };
const INSETS = { top: 44, left: 0, right: 0, bottom: 18 };

/**
 * Barra de estado simulada. Vive **solo aquí**: la app real respeta la safe area y deja
 * que la dibuje el sistema. Se incluye para que las capturas sean comparables con la
 * composición promocional, que sí la muestra.
 */
function MockStatusBar({ dark }: { dark: boolean }) {
  const color = dark ? '#FFFFFF' : '#111418';
  return (
    <View
      style={{
        height: 44,
        paddingHorizontal: 22,
        flexDirection: 'row',
        alignItems: 'center',
        justifyContent: 'space-between',
        position: 'absolute',
        top: 0,
        left: 0,
        right: 0,
        zIndex: 10,
      }}
      pointerEvents="none"
    >
      <Txt token="noteStrong" style={{ color }}>
        9:41
      </Txt>
      <Txt token="noteStrong" style={{ color }}>
        ▪▪▪ ▮
      </Txt>
    </View>
  );
}

function Frame({
  label,
  mode = 'light',
  darkStatusBar,
  children,
}: {
  label: string;
  mode?: ThemeMode;
  darkStatusBar?: boolean;
  children: ReactNode;
}) {
  return (
    <div className="cell">
      <p className="frame-label">{label}</p>
      <div className="frame">
        {/*
          Insets fijos en lugar de `SafeAreaProvider`: su implementación web los deduce
          midiendo el documento, y en una galería tan alta como esta devuelve valores
          absurdos (se midió un `bottom` de ~1960 px, que aplastaba la pantalla). Un
          teléfono de referencia tiene estos insets y son los que queremos capturar.
        */}
        <SafeAreaFrameContext.Provider value={FRAME}>
          <SafeAreaInsetsContext.Provider value={INSETS}>
            <ThemeProvider preference={mode}>
              <MockStatusBar dark={darkStatusBar ?? mode === 'dark'} />
              <Surface>{children}</Surface>
            </ThemeProvider>
          </SafeAreaInsetsContext.Provider>
        </SafeAreaFrameContext.Provider>
      </div>
    </div>
  );
}

function Surface({ children }: { children: ReactNode }) {
  const theme = useTheme();
  return <View style={{ flex: 1, backgroundColor: theme.bg }}>{children}</View>;
}

/** Pantalla con su barra inferior, como se ve en la app. */
function WithNav({ tab, children }: { tab: 'home' | 'apps' | 'space' | 'history' | 'settings'; children: ReactNode }) {
  return (
    <View style={{ flex: 1 }}>
      <View style={{ flex: 1 }}>{children}</View>
      <BottomNav active={tab} onSelect={noop} />
    </View>
  );
}

function Onboarding({ step }: { step: OnboardingStep }) {
  return <OnboardingScreen step={step} onNext={noop} onSkip={noop} />;
}

function Gallery() {
  // Las pantallas leen los datos del proveedor real (modo demostración en navegador).
  return (
    <AppStateProvider>
      <Frame label="A · Onboarding 1">
        <Onboarding step={1} />
      </Frame>
      <Frame label="B · Onboarding 2">
        <Onboarding step={2} />
      </Frame>
      <Frame label="C · Onboarding 3">
        <Onboarding step={3} />
      </Frame>
      <Frame label="D · Inicio" darkStatusBar>
        <WithNav tab="home">
          <HomeScreen
            dayIndex={null}
            onPickDay={noop}
            onOpenCalendar={noop}
            onOpenSettings={noop}
            onCompare={noop}
            onSelectEvent={noop}
            isDemo
          />
        </WithNav>
      </Frame>
      <Frame label="E · ¿Qué cambió?">
        <WithNav tab="home">
          <ChangedScreen onBack={noop} onSelectEvent={noop} />
        </WithNav>
      </Frame>
      <Frame label="F · Aplicaciones">
        <WithNav tab="apps">
          <AppsScreen onBack={noop} onOpenApp={noop} />
        </WithNav>
      </Frame>
      <Frame label="G · Espacio">
        <WithNav tab="space">
          <SpaceScreen onBack={noop} />
        </WithNav>
      </Frame>
      <Frame label="H · Historial (oscuro)" mode="dark">
        <WithNav tab="history">
          <HistoryScreen onBack={noop} onSelectEvent={noop} />
        </WithNav>
      </Frame>
      <Frame label="H2 · Historial (claro)">
        <WithNav tab="history">
          <HistoryScreen onBack={noop} onSelectEvent={noop} />
        </WithNav>
      </Frame>
      <Frame label="I · Ajustes">
        <WithNav tab="settings">
          <SettingsScreen onBack={noop} />
        </WithNav>
      </Frame>
      <Frame label="D2 · Inicio (oscuro)" mode="dark" darkStatusBar>
        <WithNav tab="home">
          <HomeScreen
            dayIndex={null}
            onPickDay={noop}
            onOpenCalendar={noop}
            onOpenSettings={noop}
            onCompare={noop}
            onSelectEvent={noop}
            isDemo
          />
        </WithNav>
      </Frame>
    </AppStateProvider>
  );
}

const host = document.getElementById('gallery');
if (!host) {
  throw new Error('Falta el contenedor #gallery');
}
createRoot(host).render(<Gallery />);
