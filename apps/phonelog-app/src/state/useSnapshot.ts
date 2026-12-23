import { useEffect, useRef, useState } from 'react';
import type { Snapshot } from '../platform/types';
import { useApp } from './AppStateProvider';

/** Cuántas capturas completas se retienen al ir y venir por el historial. */
const KEPT = 6;

export interface LoadedSnapshot {
  /** La captura pedida, o `null` mientras llega (o si ya no existe). */
  snapshot: Snapshot | null;
  loading: boolean;
  error: string | null;
}

/**
 * Una captura completa, cargada cuando se mira.
 *
 * Guarda solo unas pocas: recorrer un año de historial no puede acabar con un año de
 * aplicaciones en memoria.
 *
 * @param settleMs espera antes de pedirla. Al arrastrar por la línea temporal se pasa por
 *     decenas de capturas que nadie llega a leer, y no hay que pedirlas todas.
 */
export function useSnapshot(id: string | null, settleMs = 0): LoadedSnapshot {
  const { source } = useApp();
  const cache = useRef(new Map<string, Snapshot>());
  const [loaded, setLoaded] = useState<{ id: string; snapshot: Snapshot | null; error: string | null } | null>(null);

  useEffect(() => {
    cache.current.clear();
  }, [source]);

  useEffect(() => {
    if (!source || !id || cache.current.has(id)) {
      return;
    }
    let cancelled = false;
    const load = async () => {
      try {
        const snapshot = await source.getSnapshot(id);
        if (cancelled) {
          return;
        }
        if (snapshot) {
          cache.current.set(id, snapshot);
          if (cache.current.size > KEPT) {
            const oldest = cache.current.keys().next().value;
            if (oldest !== undefined) {
              cache.current.delete(oldest);
            }
          }
        }
        setLoaded({ id, snapshot, error: null });
      } catch (caught) {
        if (!cancelled) {
          setLoaded({
            id,
            snapshot: null,
            error: caught instanceof Error ? caught.message : String(caught),
          });
        }
      }
    };
    const timer = settleMs > 0 ? setTimeout(() => void load(), settleMs) : null;
    if (timer === null) {
      void load();
    }
    return () => {
      cancelled = true;
      if (timer !== null) {
        clearTimeout(timer);
      }
    };
  }, [source, id, settleMs]);

  const snapshot = (id ? cache.current.get(id) : undefined) ?? (loaded?.id === id ? loaded.snapshot : null);
  const answered = snapshot !== null || loaded?.id === id;
  return {
    snapshot: snapshot ?? null,
    loading: id !== null && !answered,
    error: loaded?.id === id ? loaded.error : null,
  };
}
