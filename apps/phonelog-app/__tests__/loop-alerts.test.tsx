import React from 'react';
import { PermissionsAndroid, Platform, Switch } from 'react-native';
import { act, create, type ReactTestRenderer } from 'react-test-renderer';
import { createDemoSource } from '../src/platform/demoSource';
import { requestNotificationPermission } from '../src/platform/notifications';
import type { SnapshotSource } from '../src/platform/source';
import type { CapturePreferences } from '../src/platform/types';
import { AppStateProvider } from '../src/state/AppStateProvider';
import { QuietButton, Txt } from '../src/ui/components';
import { LoopAlertsCard } from '../src/ui/LoopAlertsCard';
import { ThemeProvider } from '../src/ui/theme';

jest.mock('../src/platform/notifications', () => {
  const actual = jest.requireActual('../src/platform/notifications');
  return { ...actual, requestNotificationPermission: jest.fn() };
});

const requestMock = requestNotificationPermission as jest.MockedFunction<
  typeof requestNotificationPermission
>;

const flush = () => new Promise<void>(resolve => setTimeout(resolve, 0));

/** Fuente «nativa» sobre la demo, con acceso de uso y preferencias que sí se guardan. */
async function nativeSource(options: { notifications?: boolean; loopAlerts?: boolean } = {}) {
  const demo = createDemoSource();
  const snapshots = (await demo.listSnapshots()).map(s => ({
    ...s,
    capabilities: { ...s.capabilities, usageAccess: true },
  }));
  let stored: CapturePreferences = {
    ...(await demo.getPreferences()),
    loopAlerts: options.loopAlerts ?? false,
  };
  let notifications = options.notifications ?? true;
  const setPreferences = jest.fn(async (values: Partial<CapturePreferences>) => {
    stored = { ...stored, ...values };
    return true;
  });
  const openNotificationSettings = jest.fn(async () => true);
  const source: SnapshotSource = {
    ...demo,
    kind: 'native',
    listSnapshots: async () => snapshots,
    captureIfStale: async () => demo.captureNow(),
    getPreferences: async () => ({ ...stored }),
    setPreferences,
    areNotificationsEnabled: async () => notifications,
    openNotificationSettings,
  };
  return {
    source,
    setPreferences,
    openNotificationSettings,
    setNotifications: (value: boolean) => {
      notifications = value;
    },
  };
}

let tree: ReactTestRenderer;
afterEach(() => act(() => tree?.unmount()));
beforeEach(() => requestMock.mockReset());

async function render(source: SnapshotSource) {
  await act(async () => {
    tree = create(
      <ThemeProvider preference="light">
        <AppStateProvider source={source}>
          <LoopAlertsCard />
        </AppStateProvider>
      </ThemeProvider>,
    );
    await flush();
  });
  await act(flush);
}

const text = () => tree.root.findAllByType(Txt).map(n => [n.props.children].flat().join('')).join(' | ');
const toggle = () => tree.root.findByType(Switch);

async function flip(next: boolean) {
  await act(async () => {
    toggle().props.onValueChange(next);
    await flush();
  });
  await act(flush);
}

describe('aviso de bucles por notificación', () => {
  it('apagado explica el permiso antes de pedirlo', async () => {
    const { source } = await nativeSource();
    await render(source);
    expect(toggle().props.value).toBe(false);
    expect(toggle().props.disabled).toBe(false);
    expect(text()).toContain('Android te pedirá permiso');
    expect(requestMock).not.toHaveBeenCalled();
  });

  it('al encenderlo pide el permiso y, concedido, lo guarda', async () => {
    requestMock.mockResolvedValue('granted');
    const { source, setPreferences } = await nativeSource();
    await render(source);
    await flip(true);
    expect(requestMock).toHaveBeenCalledTimes(1);
    expect(setPreferences).toHaveBeenCalledWith({ loopAlerts: true });
    expect(toggle().props.value).toBe(true);
    expect(text()).toContain('Activado');
  });

  it('si se niega el permiso no lo enciende y lo dice', async () => {
    requestMock.mockResolvedValue('denied');
    const { source, setPreferences } = await nativeSource();
    await render(source);
    await flip(true);
    expect(setPreferences).not.toHaveBeenCalledWith({ loopAlerts: true });
    expect(toggle().props.value).toBe(false);
    expect(text()).toContain('Sin el permiso de notificaciones');
  });

  it('si Android ya no pregunta, ofrece abrir sus ajustes', async () => {
    requestMock.mockResolvedValue('blocked');
    const { source, openNotificationSettings } = await nativeSource();
    await render(source);
    await flip(true);
    expect(text()).toContain('están apagadas en Android');
    await act(async () => {
      tree.root.findByType(QuietButton).props.onPress();
    });
    expect(openNotificationSettings).toHaveBeenCalledTimes(1);
  });

  it('con el permiso concedido pero las notificaciones apagadas, no lo enciende', async () => {
    requestMock.mockResolvedValue('granted');
    const { source, setPreferences } = await nativeSource({ notifications: false });
    await render(source);
    await flip(true);
    expect(setPreferences).not.toHaveBeenCalledWith({ loopAlerts: true });
    expect(text()).toContain('están apagadas en Android');
  });

  it('encendido avisa si después se apagaron las notificaciones', async () => {
    const { source } = await nativeSource({ loopAlerts: true, notifications: false });
    await render(source);
    expect(toggle().props.value).toBe(true);
    expect(text()).toContain('están apagadas en Android');
  });

  it('apagarlo no pide nada', async () => {
    const { source, setPreferences } = await nativeSource({ loopAlerts: true });
    await render(source);
    await flip(false);
    expect(requestMock).not.toHaveBeenCalled();
    expect(setPreferences).toHaveBeenCalledWith({ loopAlerts: false });
    expect(toggle().props.value).toBe(false);
  });

  it('en la demo no se puede tocar', async () => {
    await render(createDemoSource());
    expect(toggle().props.disabled).toBe(true);
  });
});

describe('permiso de notificaciones', () => {
  const { requestNotificationPermission: realRequest } = jest.requireActual<
    typeof import('../src/platform/notifications')
  >('../src/platform/notifications');
  const original = { OS: Platform.OS, Version: Platform.Version };

  function setPlatform(os: string, version: number) {
    Object.defineProperty(Platform, 'OS', { value: os, configurable: true });
    Object.defineProperty(Platform, 'Version', { value: version, configurable: true });
  }

  afterEach(() => {
    setPlatform(original.OS, original.Version as number);
    jest.restoreAllMocks();
  });

  it('antes de Android 13 no hay permiso que pedir', async () => {
    setPlatform('android', 32);
    const spy = jest.spyOn(PermissionsAndroid, 'request');
    await expect(realRequest()).resolves.toBe('granted');
    expect(spy).not.toHaveBeenCalled();
  });

  it('en Android 13+ distingue concedido, negado y bloqueado', async () => {
    setPlatform('android', 34);
    const spy = jest.spyOn(PermissionsAndroid, 'request');
    spy.mockResolvedValueOnce(PermissionsAndroid.RESULTS.GRANTED);
    await expect(realRequest()).resolves.toBe('granted');
    spy.mockResolvedValueOnce(PermissionsAndroid.RESULTS.DENIED);
    await expect(realRequest()).resolves.toBe('denied');
    spy.mockResolvedValueOnce(PermissionsAndroid.RESULTS.NEVER_ASK_AGAIN);
    await expect(realRequest()).resolves.toBe('blocked');
    expect(spy).toHaveBeenCalledWith(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
  });
});
