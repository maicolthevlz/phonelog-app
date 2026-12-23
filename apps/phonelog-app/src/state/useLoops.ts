import { useCallback, useEffect, useMemo, useState } from 'react';
import { AppState as RNAppState } from 'react-native';
import { fallbackLabel, summarizeLoops, type LoopSummary } from '../domain/loops';
import type { DistractionLoop } from '../platform/types';
import { useApp } from './AppStateProvider';

export interface LoopsResult {
  loops: DistractionLoop[] | null;
  summary: LoopSummary | null;
  error: string | null;
  /** `false` sin acceso de uso: sin eventos no hay nada que analizar. */
  available: boolean;
  labelOf: (packageName: string) => string;
  refresh: () => void;
}

/**
 * Bucles de distracción de las últimas 24 h.
 *
 * Se vuelven a pedir cada vez que PhoneLog pasa a primer plano: lo normal es abrirla justo
 * después de un rato saltando entre apps, y ese es el momento de decirlo.
 */
export function useLoops(): LoopsResult {
  const { source, state } = useApp();
  const [loops, setLoops] = useState<DistractionLoop[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [token, setToken] = useState(0);
  // El estado guarda todo el historial como cabeceras y solo las últimas capturas completas:
  // la actual (con sus aplicaciones, para los nombres) es la última de `recent`.
  const latest = state.recent[state.recent.length - 1];
  const available = state.capabilities.usageAccess;

  useEffect(() => {
    const subscription = RNAppState.addEventListener('change', next => {
      if (next === 'active') {
        setToken(value => value + 1);
      }
    });
    return () => subscription.remove();
  }, []);

  useEffect(() => {
    if (!source || !available) {
      return;
    }
    let cancelled = false;
    void (async () => {
      try {
        const found = await source.listDistractionLoops();
        if (!cancelled) {
          setLoops(found);
          setError(null);
        }
      } catch (caught) {
        if (!cancelled) {
          setError(caught instanceof Error ? caught.message : String(caught));
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [source, available, token]);

  const labels = useMemo(() => {
    const map = new Map<string, string>();
    for (const app of latest?.apps ?? []) {
      map.set(app.packageName, app.label);
    }
    return map;
  }, [latest]);
  const labelOf = useCallback(
    (packageName: string) => labels.get(packageName) ?? fallbackLabel(packageName),
    [labels],
  );

  // Recalcular «hace X min» con cada respuesta basta: el atajo se vuelve a pedir al volver.
  const summary = useMemo(() => (loops === null ? null : summarizeLoops(loops, Date.now())), [loops]);
  const refresh = useCallback(() => setToken(value => value + 1), []);
  return { loops, summary, error, available, labelOf, refresh };
}
