import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useReducer,
  useRef,
  useState,
  type Dispatch,
  type ReactNode,
} from 'react';
import { AppState as RNAppState } from 'react-native';
import { CollectionError, type SnapshotSource } from '../platform/source';
import { resolveSource } from '../platform/nativeSource';
import { setIconLoader } from '../ui/icons/iconStore';
import type { CapturePreferences } from '../platform/types';
import { INITIAL_STATE, reducer, type Action, type AppState } from './state';

/**
 * Estado global + puerto de datos.
 *
 * El proveedor hace exactamente tres cosas:
 *  1. resuelve la fuente (nativa si existe, demostración si no) y carga su contenido;
 *  2. publica el estado, el `dispatch` y la acción de captura;
 *  3. recarga capacidades, cabeceras y cambios después de una captura.
 *
 * Nunca carga el historial completo: lee las cabeceras de todas las capturas y las
 * aplicaciones solo de las dos últimas, que son las que enseña el arranque.
 *
 * Ninguna pantalla llama a la plataforma por su cuenta (ADR-0005).
 */

export type CaptureStatus = 'idle' | 'capturing' | 'error';

/**
 * Antigüedad a partir de la cual abrir la app vuelve a capturar.
 *
 * Una hora es el equilibrio entre «el historial se llena solo» y «no recorro 250 paquetes
 * cada vez que vuelves del segundo plano». La captura periódica sigue siendo la que cubre
 * los huecos largos.
 */
const CAPTURE_ON_OPEN_MIN_MINUTES = 60;

/** Tiempo fuera de la app a partir del cual se relee el historial al volver. */
const REFRESH_AFTER_MS = 10 * 60_000;

/** Cambios que se tienen a mano. El resto se pagina desde Historial. */
const RECENT_CHANGES = 1_000;

/** La última captura y la anterior: lo que hace falta para decir qué varió. */
const RECENT_SNAPSHOTS = 2;

async function loadHistory(source: SnapshotSource) {
  const [heads, recent] = await Promise.all([
    source.listHeads(),
    source.listRecentSnapshots(RECENT_SNAPSHOTS),
  ]);
  return { heads, recent };
}

interface AppContextValue {
  state: AppState;
  dispatch: Dispatch<Action>;
  /** Fuente activa; `null` mientras se resuelve. */
  source: SnapshotSource | null;
  /** Vuelve a cargar de la fuente actual (útil tras conceder un permiso). */
  reload: () => void;
  /** Último snapshot cargado, si lo hay. */
  latestCapturedAt: string | null;
  /** Captura un snapshot nuevo y refresca el estado. */
  capture: () => Promise<void>;
  captureStatus: CaptureStatus;
  captureError: string | null;
  /** Preferencias guardadas en el dispositivo; `null` mientras se leen. */
  preferences: CapturePreferences | null;
  /** Guarda preferencias y refresca las que devuelva el dispositivo. */
  savePreferences: (values: Partial<CapturePreferences>) => Promise<void>;
}

const AppContext = createContext<AppContextValue | null>(null);

function messageOf(error: unknown): string {
  if (error instanceof CollectionError) {
    return error.message;
  }
  if (error instanceof Error) {
    return error.message;
  }
  return String(error);
}

export function AppStateProvider({
  children,
  source: providedSource,
}: {
  children: ReactNode;
  /** Inyectable en pruebas; en producción se resuelve la mejor fuente disponible. */
  source?: SnapshotSource;
}) {
  const [state, dispatch] = useReducer(reducer, INITIAL_STATE);
  const [source, setSource] = useState<SnapshotSource | null>(null);
  const [reloadToken, setReloadToken] = useState(0);
  const [captureStatus, setCaptureStatus] = useState<CaptureStatus>('idle');
  const [captureError, setCaptureError] = useState<string | null>(null);
  const [preferences, setPreferences] = useState<CapturePreferences | null>(null);
  const capturingRef = useRef(false);

  useEffect(() => {
    let cancelled = false;
    dispatch({ type: 'data/loading' });

    let resolved: SnapshotSource;
    try {
      resolved = providedSource ?? resolveSource();
    } catch (error) {
      dispatch({ type: 'data/failed', message: messageOf(error) });
      return () => {
        cancelled = true;
      };
    }

    setSource(resolved);

    const load = async () => {
      const [capabilities, history, changes] = await Promise.all([
        resolved.getCapabilities(),
        loadHistory(resolved),
        resolved.listRecentChanges(RECENT_CHANGES),
      ]);
      if (!cancelled) {
        setIconLoader(resolved.getAppIcons);
        dispatch({ type: 'data/loaded', sourceKind: resolved.kind, capabilities, ...history, changes });
      }
      return history.heads.length;
    };

    void (async () => {
      try {
        // Primero lo que ya está guardado; observar el teléfono tarda segundos y nadie tiene
        // que esperarlos mirando una pantalla vacía.
        const prefs = await resolved.getPreferences();
        if (cancelled) {
          return;
        }
        setPreferences(prefs);
        const stored = await load();
        if (cancelled) {
          return;
        }
        // Nada se lee del teléfono hasta que la persona acepta el aviso de la presentación.
        if (!prefs.onboardingDone) {
          return;
        }
        // Observar al abrir. Si la última captura es reciente el módulo nativo lo omite.
        // Un fallo aquí no impide ver el historial que ya existe: se anota y se sigue.
        setCaptureStatus('capturing');
        capturingRef.current = true;
        try {
          const result = await resolved.captureIfStale(CAPTURE_ON_OPEN_MIN_MINUTES);
          if (result.captured || stored === 0) {
            await load();
          }
          if (!cancelled) {
            setCaptureStatus('idle');
          }
        } catch (error) {
          if (!cancelled) {
            setCaptureStatus('error');
            setCaptureError(messageOf(error));
          }
        } finally {
          capturingRef.current = false;
        }
      } catch (error) {
        if (!cancelled) {
          dispatch({ type: 'data/failed', message: messageOf(error) });
        }
      }
    })();

    return () => {
      cancelled = true;
    };
  }, [reloadToken, providedSource]);

  const reload = useCallback(() => setReloadToken(token => token + 1), []);

  const capture = useCallback(async () => {
    if (!source || capturingRef.current) {
      return;
    }
    capturingRef.current = true;
    setCaptureStatus('capturing');
    setCaptureError(null);
    try {
      await source.capture();
      const [capabilities, history, changes] = await Promise.all([
        source.getCapabilities(),
        loadHistory(source),
        source.listRecentChanges(RECENT_CHANGES),
      ]);
      dispatch({
        type: 'data/loaded',
        sourceKind: source.kind,
        capabilities,
        ...history,
        changes,
      });
      setIconLoader(source.getAppIcons);
      setCaptureStatus('idle');
    } catch (error) {
      setCaptureStatus('error');
      setCaptureError(messageOf(error));
    } finally {
      capturingRef.current = false;
    }
  }, [source]);

  // Al volver de Ajustes el permiso puede haber cambiado, y tras un rato fuera el historial
  // puede haber crecido en segundo plano.
  const usageAccess = state.capabilities.usageAccess;
  useEffect(() => {
    if (!source) {
      return;
    }
    let leftAt = 0;
    const subscription = RNAppState.addEventListener('change', next => {
      if (next === 'background') {
        leftAt = Date.now();
      } else if (next === 'active' && leftAt > 0) {
        const away = Date.now() - leftAt;
        leftAt = 0;
        void source
          .getCapabilities()
          .then(now => {
            if (now.usageAccess && !usageAccess) {
              void capture();
            } else if (now.usageAccess !== usageAccess || away > REFRESH_AFTER_MS) {
              reload();
            }
          })
          .catch(() => {}); // se sigue viendo lo que ya estaba cargado
      }
    });
    return () => subscription.remove();
  }, [source, usageAccess, capture, reload]);

  const savePreferences = useCallback(
    async (values: Partial<CapturePreferences>) => {
      if (!source) {
        return;
      }
      // Optimista en pantalla, confirmado contra el dispositivo: el conmutador responde
      // al instante y después se relee lo que de verdad quedó guardado (el nativo acota
      // intervalo y retención, así que puede no ser lo que se pidió).
      setPreferences(current => (current ? { ...current, ...values } : current));
      try {
        await source.setPreferences(values);
        setPreferences(await source.getPreferences());
      } catch (error) {
        setCaptureError(messageOf(error));
        try {
          setPreferences(await source.getPreferences());
        } catch {
          // Si ni releer funciona, se deja lo que haya: la pantalla ya muestra el error.
        }
      }
    },
    [source],
  );

  const latestCapturedAt = useMemo(() => {
    const latest = state.heads[state.heads.length - 1];
    return latest ? latest.capturedAt : null;
  }, [state.heads]);

  const value = useMemo<AppContextValue>(
    () => ({
      state,
      dispatch,
      source,
      reload,
      latestCapturedAt,
      capture,
      captureStatus,
      captureError,
      preferences,
      savePreferences,
    }),
    [
      state,
      source,
      reload,
      latestCapturedAt,
      capture,
      captureStatus,
      captureError,
      preferences,
      savePreferences,
    ],
  );

  return <AppContext.Provider value={value}>{children}</AppContext.Provider>;
}

export function useApp(): AppContextValue {
  const value = useContext(AppContext);
  if (!value) {
    throw new Error('useApp solo puede usarse dentro de <AppStateProvider>');
  }
  return value;
}
