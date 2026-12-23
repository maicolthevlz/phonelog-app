import React from 'react';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { act, create, type ReactTestRenderer } from 'react-test-renderer';
import {
  describeLoop,
  fallbackLabel,
  joinApps,
  loopWhen,
  loopsCaption,
  RECENT_LOOP_MS,
  summarizeLoops,
} from '../src/domain/loops';
import { createDemoSource, demoLoops } from '../src/platform/demoSource';
import type { SnapshotSource } from '../src/platform/source';
import type { DistractionLoop } from '../src/platform/types';
import { parseLoops } from '../src/platform/validate';
import { AppStateProvider } from '../src/state/AppStateProvider';
import { Txt } from '../src/ui/components';
import { LoopsScreen } from '../src/ui/screens/LoopsScreen';
import { ThemeProvider } from '../src/ui/theme';

const NOW = Date.parse('2026-12-16T21:00:00Z');
const MIN = 60_000;

function loopEnding(endMs: number, extra: Partial<DistractionLoop> = {}): DistractionLoop {
  return {
    start: new Date(endMs - 5 * MIN).toISOString(),
    end: new Date(endMs).toISOString(),
    hops: 9,
    returns: 6,
    durationMillis: 5 * MIN,
    ongoing: false,
    apps: [
      { packageName: 'com.instagram.android', visits: 5, foregroundMillis: 120_000 },
      { packageName: 'com.tiktok.app', visits: 3, foregroundMillis: 90_000 },
      { packageName: 'com.whatsapp', visits: 1, foregroundMillis: 20_000 },
    ],
    ...extra,
  };
}

describe('resumen de bucles', () => {
  it('suma tiempo y saltos y elige como reciente el último que terminó hace poco', () => {
    const old = loopEnding(NOW - 3 * 60 * MIN);
    const recent = loopEnding(NOW - 4 * MIN);
    const summary = summarizeLoops([old, recent], NOW);
    expect(summary.count).toBe(2);
    expect(summary.totalMillis).toBe(10 * MIN);
    expect(summary.hops).toBe(18);
    expect(summary.recent).toBe(recent);
  });

  it('un bucle que terminó hace más de 15 min no es «del momento», pero uno abierto sí', () => {
    expect(summarizeLoops([loopEnding(NOW - RECENT_LOOP_MS - 1)], NOW).recent).toBeNull();
    const open = loopEnding(NOW - 40 * MIN, { ongoing: true });
    expect(summarizeLoops([open], NOW).recent).toBe(open);
  });

  it('cuenta el bucle en palabras', () => {
    const labels: Record<string, string> = {
      'com.instagram.android': 'Instagram',
      'com.tiktok.app': 'TikTok',
      'com.whatsapp': 'WhatsApp',
    };
    expect(describeLoop(loopEnding(NOW), p => labels[p]!)).toBe(
      '9 saltos entre Instagram, TikTok y WhatsApp en 5 min',
    );
    expect(joinApps(['A', 'B'])).toBe('A y B');
    expect(joinApps(['A', 'B', 'C', 'D', 'E'])).toBe('A, B y 3 más');
    expect(fallbackLabel('com.zhiliaoapp.musically')).toBe('Musically');
  });

  it('dice cuándo fue', () => {
    expect(loopWhen(loopEnding(NOW, { ongoing: true }), NOW)).toBe('Ahora mismo');
    expect(loopWhen(loopEnding(NOW - 20_000), NOW)).toBe('Hace un momento');
    expect(loopWhen(loopEnding(NOW - 7 * MIN), NOW)).toBe('Hace 7 min');
    expect(loopWhen(loopEnding(NOW - 3 * 60 * MIN), NOW)).toMatch(/^\d{1,2}:\d{2}–\d{1,2}:\d{2}$/);
  });

  it('el atajo de Inicio no inventa cifras sin permiso ni datos', () => {
    expect(loopsCaption(null, false)).toBe('Necesita acceso de uso');
    expect(loopsCaption(null, true)).toBe('Leyendo el uso reciente…');
    expect(loopsCaption(summarizeLoops([], NOW), true)).toBe('Sin bucles en las últimas 24 h');
    expect(loopsCaption(summarizeLoops([loopEnding(NOW)], NOW), true)).toBe(
      '1 bucle · 5 min en las últimas 24 h',
    );
  });
});

describe('frontera con el módulo nativo', () => {
  it('descarta bucles ilegibles y no inventa recuentos', () => {
    const parsed = parseLoops([
      {
        start: '2026-12-16T20:00:00Z',
        end: '2026-12-16T20:05:00Z',
        hops: 8,
        apps: [
          { packageName: 'a', visits: 5, foregroundMillis: 1000 },
          { packageName: 'b', visits: 3 },
          { visits: 2 },
        ],
      },
      { start: '2026-12-16T20:00:00Z', hops: 8, apps: [] },
      { start: 'x', end: 'y', hops: 6, apps: [{ packageName: 'solo', visits: 6 }] },
      'basura',
    ]);
    expect(parsed).toHaveLength(1);
    expect(parsed[0]!.returns).toBe(6);
    expect(parsed[0]!.durationMillis).toBe(5 * MIN);
    expect(parsed[0]!.ongoing).toBe(false);
    expect(parsed[0]!.apps[1]!.foregroundMillis).toBe(0);
    expect(() => parseLoops({})).toThrow();
  });
});

describe('pantalla de bucles', () => {
  const flush = () => new Promise<void>(resolve => setTimeout(resolve, 0));
  let tree: ReactTestRenderer;
  afterEach(() => act(() => tree?.unmount()));

  async function render(source: SnapshotSource) {
    await act(async () => {
      tree = create(
        <SafeAreaProvider
          initialMetrics={{
            frame: { x: 0, y: 0, width: 390, height: 844 },
            insets: { top: 0, left: 0, right: 0, bottom: 0 },
          }}
        >
          <ThemeProvider preference="light">
            <AppStateProvider source={source}>
              <LoopsScreen onBack={() => {}} />
            </AppStateProvider>
          </ThemeProvider>
        </SafeAreaProvider>,
      );
      await flush();
    });
    // La carga del estado tiene varios pasos (cabeceras, capturas recientes, cambios): se espera
    // a que la pantalla deje de leer en lugar de contar ticks.
    const read = () => tree.root.findAllByType(Txt).map(n => [n.props.children].flat().join('')).join(' | ');
    for (let i = 0; i < 50 && read().includes('Leyendo el uso reciente'); i += 1) {
      await act(flush);
    }
    return read();
  }

  it('enseña los bucles de la demo, el más reciente primero', async () => {
    const text = await render(createDemoSource());
    expect(demoLoops(Date.now())).toHaveLength(2);
    expect(text).toContain('Últimas 24 h');
    expect(text).toMatch(/Hace (2 min|un momento)/);
    expect(text.indexOf('Hace')).toBeLessThan(text.lastIndexOf('saltos entre'));
    expect(text).toContain('Avisarme con una notificación');
  });

  it('sin acceso de uso lo explica en lugar de pintar ceros', async () => {
    const demo = createDemoSource();
    // El acceso de uso llega por getCapabilities(), no por cada captura.
    const capabilities = await demo.getCapabilities();
    const text = await render({ ...demo, getCapabilities: async () => ({ ...capabilities, usageAccess: false }) });
    expect(text).toContain('necesita el acceso de uso');
    expect(text).not.toContain('saltos entre');
    expect(text).not.toContain('dando vueltas');
    expect(text).not.toContain('Avisarme con una notificación');
  });
});
