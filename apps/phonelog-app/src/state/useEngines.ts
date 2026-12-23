import { useCallback, useEffect, useRef, useState } from 'react';
import type {
  ComparisonResult,
  Insight,
  TimelinePage,
  TimelineQuery,
} from '../platform/types';
import { useApp } from './AppStateProvider';

/**
 * Acceso a los motores canónicos de `phonelog-core` (Java), que corren **en el
 * dispositivo**.
 *
 * Por qué existe este fichero: hasta ahora las pantallas derivaban la línea temporal, las
 * observaciones y las comparaciones en TypeScript (`domain/derive.ts`, `ui/model.ts`),
 * duplicando reglas que el núcleo ya implementa y tiene probadas. Eso rompía la regla de
 * arquitectura n.º 3 — el cliente presenta, no decide — y además daba resultados más
 * pobres: el motor Java sabe deduplicar por identidad semántica, buscar sin acentos,
 * paginar de forma estable y recalcular las bandejas contra una referencia, y nada de eso
 * estaba en el cliente.
 *
 * Cada hook sigue el mismo contrato: `data` es `null` mientras no hay respuesta, `error`
 * trae el motivo cuando Android lo impide, y `loading` distingue «aún no sé» de «sé que
 * no hay nada». Una lista vacía es una respuesta, no un fallo.
 */

export interface EngineResult<T> {
  data: T | null;
  loading: boolean;
  error: string | null;
  /** Vuelve a pedirlo al motor (p. ej. tras capturar). */
  refresh: () => void;
}

function messageOf(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}

export interface TimelinePages extends EngineResult<TimelinePage> {
  /** Trae la página siguiente y la añade; no hace nada si ya hay una en camino. */
  loadMore: () => void;
}

/** Las mismas bandejas, con los sucesos de las dos páginas. */
function joinSections(before: TimelinePage['sections'], after: TimelinePage['sections']) {
  const joined = [...before];
  for (const section of after) {
    const last = joined[joined.length - 1];
    if (last && last.bucket === section.bucket) {
      joined[joined.length - 1] = { ...last, events: [...last.events, ...section.events] };
    } else {
      joined.push(section);
    }
  }
  return joined;
}

/**
 * La línea temporal, calculada por `TimelineEngine` y traída por páginas.
 *
 * Cada página se pide por su desplazamiento: ampliar el límite de una sola petición volvía a
 * traer todo lo anterior y topaba con el máximo del motor, así que lo más antiguo de un
 * historial largo era inalcanzable.
 */
export function useTimeline(
  category: TimelineQuery['category'],
  search: string,
  pageSize: number,
): TimelinePages {
  const { source, state } = useApp();
  const [data, setData] = useState<TimelinePage | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [token, setToken] = useState(0);
  const sequence = useRef(0);
  const busy = useRef(false);

  const fetchPage = useCallback(
    async (previous: TimelinePage | null) => {
      if (!source) {
        return;
      }
      const mine = ++sequence.current;
      busy.current = true;
      setLoading(true);
      try {
        const offset = previous?.returned ?? 0;
        const page = await source.getTimeline({ category, search, offset, limit: pageSize });
        if (mine === sequence.current) {
          setData(
            previous
              ? { ...page, returned: offset + page.returned, sections: joinSections(previous.sections, page.sections) }
              : page,
          );
          setError(null);
        }
      } catch (caught) {
        if (mine === sequence.current) {
          setError(messageOf(caught));
          setData(null);
        }
      } finally {
        if (mine === sequence.current) {
          busy.current = false;
          setLoading(false);
        }
      }
    },
    [source, category, search, pageSize],
  );

  // `state.changes` cambia de identidad con cada recarga: es la señal de que hay algo nuevo.
  useEffect(() => {
    void fetchPage(null);
    return () => {
      sequence.current += 1;
    };
  }, [fetchPage, token, state.changes]);

  const loadMore = useCallback(() => {
    if (!busy.current && data?.hasMore) {
      void fetchPage(data);
    }
  }, [data, fetchPage]);

  const refresh = useCallback(() => setToken(value => value + 1), []);
  return { data, loading, error, refresh, loadMore };
}

/** Observaciones estadísticas de `InsightsEngine`. Vacío = no hay base suficiente. */
export function useInsights(): EngineResult<Insight[]> {
  const { source, state } = useApp();
  const [data, setData] = useState<Insight[] | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [token, setToken] = useState(0);
  const snapshotCount = state.heads.length;

  useEffect(() => {
    if (!source) {
      return;
    }
    let cancelled = false;
    setLoading(true);
    void (async () => {
      try {
        const insights = await source.getInsights();
        if (!cancelled) {
          setData(insights);
          setError(null);
        }
      } catch (caught) {
        if (!cancelled) {
          setError(messageOf(caught));
          setData(null);
        }
      } finally {
        if (!cancelled) {
          setLoading(false);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [source, token, snapshotCount]);

  const refresh = useCallback(() => setToken(value => value + 1), []);
  return { data, loading, error, refresh };
}

/**
 * «¿Qué cambió desde…?», resuelto por `ComparisonEngine`.
 *
 * Las fechas llegan como ISO-8601 y pueden no tener captura: el motor resuelve a la
 * vigente y declara en `coverage` si la respuesta es exacta o aproximada. Pasar `null`
 * deja el hook en reposo, para que la pantalla pueda montarse sin haber elegido todavía.
 */
export function useComparison(
  fromIso: string | null,
  toIso: string | null,
): EngineResult<ComparisonResult> {
  const { source } = useApp();
  const [data, setData] = useState<ComparisonResult | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [token, setToken] = useState(0);
  // Evita dejar visible el resultado de una comparación anterior mientras llega la nueva.
  const requested = useRef(0);

  useEffect(() => {
    if (!source || !fromIso || !toIso) {
      setData(null);
      setLoading(false);
      return;
    }
    let cancelled = false;
    const sequence = ++requested.current;
    setLoading(true);
    void (async () => {
      try {
        const result = await source.compareRange(fromIso, toIso);
        if (!cancelled && sequence === requested.current) {
          setData(result);
          setError(null);
        }
      } catch (caught) {
        if (!cancelled && sequence === requested.current) {
          setError(messageOf(caught));
          setData(null);
        }
      } finally {
        if (!cancelled && sequence === requested.current) {
          setLoading(false);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [source, fromIso, toIso, token]);

  const refresh = useCallback(() => setToken(value => value + 1), []);
  return { data, loading, error, refresh };
}
