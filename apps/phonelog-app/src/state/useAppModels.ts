import { useMemo } from 'react';
import {
  buildAppDetail,
  buildAppRows,
  buildCompareModel,
  buildHomeModel,
  compareOptions,
  groupChanges,
  historyStartNotice,
  sortAppRows,
  sumUsage,
  type AppDetailModel,
  type AppRow,
  type ChangeGroup,
  type CompareModel,
  type CompareOption,
  type HomeModel,
} from '../domain/derive';
import type { AppSort, ChangeFilter, Snapshot } from '../platform/types';
import { useApp } from './AppStateProvider';

/**
 * Modelos de pantalla derivados del estado. Memoizados por contenido del estado, de
 * modo que las pantallas no vuelven a calcular nada en cada render.
 *
 * Aquí no hay reglas de negocio: todo el cálculo vive en `domain/derive.ts`.
 */

export function useHomeModel(): HomeModel | null {
  const { state } = useApp();
  return useMemo(
    () => buildHomeModel(state.recent, state.changes, state.capabilities),
    [state.recent, state.changes, state.capabilities],
  );
}

export interface ChangesViewModel {
  groups: ChangeGroup[];
  /** Aviso de hueco anterior al primer snapshot (el «sin observaciones» del prototipo). */
  notice: string | null;
  total: number;
}

export function useChangesViewModel(filter: ChangeFilter): ChangesViewModel {
  const { state } = useApp();
  return useMemo(
    () => ({
      groups: groupChanges(state.changes, filter),
      notice: historyStartNotice(state.recent),
      total: state.changes.length,
    }),
    [state.changes, state.recent, filter],
  );
}

/** Cambios del primer bloque temporal, para el resumen de la pantalla de inicio. */
export function useLatestChanges(limit = 3) {
  const { state } = useApp();
  return useMemo(() => {
    const groups = groupChanges(state.changes, 'Todo');
    return (groups[0]?.changes ?? []).slice(0, limit);
  }, [state.changes, limit]);
}

export interface AppsViewModel {
  rows: AppRow[];
  /** Filas tras aplicar la búsqueda de la propia pantalla. */
  filtered: AppRow[];
  observed: number;
}

export function useAppsViewModel(sort: AppSort, query: string): AppsViewModel {
  const { state } = useApp();
  return useMemo(() => {
    const rows = sortAppRows(buildAppRows(state.recent, state.changes), sort);
    const needle = query.trim().toLocaleLowerCase('es-ES');
    const filtered =
      needle.length === 0
        ? rows
        : rows.filter(
            row =>
              row.label.toLocaleLowerCase('es-ES').includes(needle) ||
              row.packageName.toLocaleLowerCase('es-ES').includes(needle),
          );
    return { rows, filtered, observed: state.recent[state.recent.length - 1]?.apps.length ?? 0 };
  }, [state.recent, state.changes, sort, query]);
}

export function useAppDetailModel(packageName: string | null): AppDetailModel | null {
  const { state } = useApp();
  return useMemo(
    () =>
      packageName
        ? buildAppDetail(state.recent, state.changes, packageName, state.capabilities)
        : null,
    [state.recent, state.changes, state.capabilities, packageName],
  );
}

export interface CompareViewModel {
  options: CompareOption[];
  selected: CompareOption | null;
  model: CompareModel | null;
  usageTotal: number | null;
}

export function useCompareViewModel(fromId: string | null): CompareViewModel {
  const { state } = useApp();
  return useMemo(() => {
    const options = compareOptions(state.recent, state.marker);
    const selected = fromId ? options.find(option => option.id === fromId) ?? null : null;
    const latest = state.recent[state.recent.length - 1] ?? null;

    let from: Snapshot | null = null;
    if (selected) {
      if (selected.isMarker) {
        from =
          state.recent.find(snapshot => snapshot.capturedAt === selected.capturedAt) ?? latest;
      } else {
        from = state.recent.find(snapshot => snapshot.id === selected.id) ?? null;
      }
    }

    const model =
      from && latest ? buildCompareModel(from, latest, state.changes, state.capabilities) : null;

    return {
      options,
      selected,
      model,
      usageTotal: state.capabilities.usageAccess && latest ? sumUsage(latest) : null,
    };
  }, [state.recent, state.changes, state.capabilities, state.marker, fromId]);
}
