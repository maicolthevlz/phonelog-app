import React from 'react';
import { Alert, BackHandler, Linking, SectionList, Switch } from 'react-native';
import { act, create, type ReactTestRenderer } from 'react-test-renderer';
import { expansionSource } from '../src/platform/expansionSource';
import { createDemoSource } from '../src/platform/demoSource';
import type { SnapshotSource } from '../src/platform/source';
import type { ChangeEvent, TimelinePage } from '../src/platform/types';
import { AppStateProvider } from '../src/state/AppStateProvider';
import { BottomNav } from '../src/ui/BottomNav';
import { setIconLoader, useIconUri } from '../src/ui/icons/iconStore';
import { PhonelogApp } from '../src/ui/PhonelogApp';
import { AppDetailScreen } from '../src/ui/screens/AppDetailScreen';
import { AppsScreen } from '../src/ui/screens/AppsScreen';
import { HomeScreen } from '../src/ui/screens/HomeScreen';
import { PrivacyScreen } from '../src/ui/screens/PrivacyScreen';
import { SettingsScreen } from '../src/ui/screens/SettingsScreen';
import { darkTheme, lightTheme, type Theme } from '../src/ui/theme';

jest.mock('react-native-safe-area-context', () => ({
  SafeAreaProvider: ({ children }: { children: React.ReactNode }) => children,
  useSafeAreaInsets: () => ({ top: 0, left: 0, right: 0, bottom: 0 }),
}));

// Montar la app entera tarda en máquinas cargadas (CI).
jest.setTimeout(30000);

const wait = (ms = 0) => new Promise<void>(resolve => setTimeout(resolve, ms));

let tree: ReactTestRenderer;
let pressBack: () => boolean;

async function mount(overrides: Partial<SnapshotSource> = {}, onboardingDone = true) {
  const handlers: (() => unknown)[] = [];
  jest.spyOn(BackHandler, 'addEventListener').mockImplementation((_, handler) => {
    const call = handler as () => unknown;
    handlers.push(call);
    return { remove: () => void handlers.splice(handlers.indexOf(call), 1) };
  });
  pressBack = () => handlers[handlers.length - 1]!() === true;

  const source = { ...createDemoSource(), ...overrides };
  await source.setPreferences({ onboardingDone });
  await act(async () => {
    tree = create(
      <AppStateProvider source={source}>
        <PhonelogApp />
      </AppStateProvider>,
    );
    await wait(5);
  });
}
afterEach(async () => {
  await act(async () => {
    tree?.unmount();
    await wait(30);
  });
  jest.restoreAllMocks();
});

const goTab = (tab: string) => act(async () => tree.root.findByType(BottomNav).props.onSelect(tab));

test('Atrás deshace el último paso y desde Inicio sale de la app', async () => {
  await mount();
  await goTab('apps');
  await act(async () => tree.root.findByType(AppsScreen).props.onOpenApp('com.spotify.music'));
  expect(tree.root.findAllByType(AppDetailScreen)).toHaveLength(1);
  expect(tree.root.findByType(BottomNav).props.active).toBe('apps');

  let handled = false;
  await act(async () => {
    handled = pressBack();
  });
  expect(handled).toBe(true);
  expect(tree.root.findAllByType(AppDetailScreen)).toHaveLength(0);
  // La lista no se volvió a montar: conserva su búsqueda y su posición.
  expect(tree.root.findAllByType(AppsScreen)).toHaveLength(1);

  await act(async () => {
    pressBack();
  });
  expect(tree.root.findByType(BottomNav).props.active).toBe('home');
  expect(pressBack()).toBe(false);
});

test('saltar la introducción lleva al aviso, y solo aceptarlo empieza a observar', async () => {
  const demo = createDemoSource();
  const captureIfStale = jest.fn(demo.captureIfStale);
  await mount({ captureIfStale }, false);
  const press = (label: string) =>
    act(async () => {
      tree.root.findAll(node => node.props.accessibilityLabel === label || node.props.label === label)
        .find(node => typeof node.props.onPress === 'function')!
        .props.onPress();
      await wait(5);
    });

  await press('Saltar la introducción');
  expect(tree.root.findAllByType(BottomNav)).toHaveLength(0);
  expect(captureIfStale).not.toHaveBeenCalled();

  await press('Aceptar y empezar');
  expect(tree.root.findAllByType(BottomNav)).toHaveLength(1);
  expect(captureIfStale).toHaveBeenCalledTimes(1);
});

test('antes de abrir el acceso al uso se explica qué se leerá', async () => {
  const demo = createDemoSource();
  const openUsageAccessSettings = jest.fn(async () => true);
  await mount({
    openUsageAccessSettings,
    getCapabilities: async () => ({ ...(await demo.getCapabilities()), usageAccess: false }),
  });
  await goTab('settings');
  const alert = jest.spyOn(Alert, 'alert').mockImplementation(() => undefined);
  const row = tree.root.findAll(node => node.props.title === 'Acceso al uso')[0]!;

  await act(async () => row.props.onPress());
  expect(openUsageAccessSettings).not.toHaveBeenCalled();
  alert.mock.calls[0]![2]!.find(button => button.text === 'Ir a Ajustes')!.onPress!();
  expect(openUsageAccessSettings).toHaveBeenCalledTimes(1);
});

test('la política de privacidad se lee desde Ajustes y Atrás vuelve', async () => {
  await mount();
  await goTab('settings');
  await act(async () => tree.root.findByType(SettingsScreen).props.onPrivacy());
  expect(tree.root.findAllByType(PrivacyScreen)).toHaveLength(1);
  await act(async () => {
    pressBack();
  });
  expect(tree.root.findAllByType(PrivacyScreen)).toHaveLength(0);
});

test('el historial guardado se ve antes de que termine la captura de apertura', async () => {
  let finish!: () => void;
  const pending = new Promise<void>(resolve => {
    finish = resolve;
  });
  const demo = createDemoSource();
  await mount({
    captureIfStale: async minutes => {
      await pending;
      return demo.captureIfStale(minutes);
    },
  });
  expect(tree.root.findAllByType(HomeScreen)).toHaveLength(1);
  await act(async () => {
    finish();
    await wait(5);
  });
});

test('el historial se pagina por desplazamiento y junta las bandejas', async () => {
  const event = (index: number) =>
    ({
      id: `e${index}`, at: '2026-01-01T10:00:00Z', kind: 'APP_UPDATED', bucket: 'ANTES', title: 'x', delta: 'y',
      magnitude: 1, sub: '', confidence: 'alta', source: 't', meta: [], packageName: 'com.a', window: null,
    } as unknown as ChangeEvent);
  const getTimeline = jest.fn(async (query: { offset?: number; limit?: number } = {}) => {
    const offset = query.offset ?? 0;
    const size = Math.min(query.limit ?? 50, 120 - offset);
    return {
      sections: [{ bucket: 'ANTES', label: 'ANTES', events: Array.from({ length: size }, (_, i) => event(offset + i)) }],
      total: 120, offset, limit: query.limit, returned: size, hasMore: offset + size < 120,
      countsByCategory: {}, deduplicated: 0,
    } as unknown as TimelinePage;
  });
  await mount({ getTimeline });
  await goTab('history');
  await act(() => wait(5));
  const list = () => tree.root.findByType(SectionList);
  const loaded = () => (list().props.sections as { data: ChangeEvent[] }[]).flatMap(section => section.data);
  expect(loaded()).toHaveLength(50);
  for (const expected of [100, 120, 120]) {
    await act(async () => {
      list().props.onEndReached();
      await wait(5);
    });
    expect(loaded()).toHaveLength(expected);
  }
  expect(list().props.sections).toHaveLength(1);
  expect(new Set(loaded().map(item => item.id)).size).toBe(120);
  expect(getTimeline.mock.calls.map(([query]) => query?.offset)).toEqual([0, 50, 100]);
});

test('los iconos se piden una vez y por lotes, y refrescar no los hace desaparecer', async () => {
  const seen: (string | null)[] = [];
  function Probe({ name }: { name: string }) {
    const uri = useIconUri(name);
    if (name === 'com.a') {
      seen.push(uri);
    }
    return null;
  }
  // Las filas pueden montarse antes de que haya fuente.
  await act(async () => {
    tree = create(
      <>
        <Probe name="com.a" />
        <Probe name="com.sin" />
      </>,
    );
  });
  let version = 1;
  const load = jest.fn(async (names: string[]) =>
    Object.fromEntries(names.filter(name => name !== 'com.sin').map(name => [name, `file:///${name}-${version}`])),
  );
  setIconLoader(load);
  await act(() => wait(40));
  expect(load).toHaveBeenCalledTimes(1);
  expect(load.mock.calls[0]![0]).toEqual(expect.arrayContaining(['com.a', 'com.sin']));

  version = 2;
  setIconLoader(load);
  await act(() => wait(40));
  expect(load).toHaveBeenCalledTimes(2);
  expect(seen).toEqual([null, 'file:///com.a-1', 'file:///com.a-2']);
  setIconLoader(null);
});

function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map(start => {
    const value = Number.parseInt(hex.slice(start, start + 2), 16) / 255;
    return value <= 0.03928 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r! + 0.7152 * g! + 0.0722 * b!;
}

/** WCAG AA para texto normal. Los tamaños de la app van de 10 a 14: ninguno cuenta como grande. */
test.each([['claro', lightTheme], ['oscuro', darkTheme]] as [string, Theme][])(
  'el texto del tema %s se lee sobre todas sus superficies',
  (_, theme) => {
    for (const ink of ['text', 'text2', 'text3', 'coralText'] as const) {
      for (const paper of ['bg', 'surface', 'inset'] as const) {
        const [light, dark] = [luminance(theme[ink]), luminance(theme[paper])].sort((a, b) => b - a);
        const ratio = (light! + 0.05) / (dark! + 0.05);
        if (ratio < 4.5) {
          throw new Error(`${ink} sobre ${paper}: ${ratio.toFixed(2)}`);
        }
      }
    }
  },
);

test('encender un aviso con las notificaciones bloqueadas lo explica y no lo enciende', async () => {
  await mount();
  await goTab('settings');
  const request = jest.spyOn(expansionSource, 'requestNotifications').mockResolvedValue(false);
  const alert = jest.spyOn(Alert, 'alert').mockImplementation(() => undefined);
  const open = jest.spyOn(Linking, 'openSettings').mockResolvedValue(undefined);
  const toggle = () =>
    tree.root.findAllByType(Switch).find(node => node.props.accessibilityLabel === 'Avisos de seguridad')!;

  await act(async () => toggle().props.onValueChange(true));
  expect(alert).toHaveBeenCalledTimes(1);
  expect(toggle().props.value).toBe(false);
  alert.mock.calls[0]![2]!.find(button => button.text === 'Abrir ajustes')!.onPress!();
  expect(open).toHaveBeenCalledTimes(1);

  request.mockResolvedValue(true);
  await act(async () => {
    toggle().props.onValueChange(true);
    await wait(5);
  });
  expect(toggle().props.value).toBe(true);
});

test('el uso de Inicio dice desde cuándo cuenta, y no se presenta como el del día', async () => {
  await mount();
  const text = JSON.stringify(tree.toJSON());
  expect(text).toMatch(/uso desde (las|el) /);
  expect(text).not.toContain('uso del día');
});
