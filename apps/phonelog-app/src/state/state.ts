import type {
  AppSort,
  Capabilities,
  ChangeEvent,
  ChangeFilter,
  Snapshot,
  SnapshotHead,
} from '../platform/types';

/**
 * Estado de la aplicación. Es intencionadamente plano y serializable: ni objetos de
 * plataforma ni funciones dentro.
 *
 * Qué **no** vive aquí:
 *  - las reglas de diff (vienen resueltas por `phonelog-core`);
 *  - los modelos de pantalla (se derivan con `useMemo` a partir de esto).
 */

export type Screen = 'onboarding' | 'home' | 'changes' | 'apps' | 'appDetail' | 'compare';

export type AppTab = 'home' | 'changes' | 'apps' | 'compare';

export type DataStatus = 'loading' | 'ready' | 'error';

export interface MarkerPoint {
  /** Instante del snapshot que el usuario marca como referencia. */
  capturedAt: string;
  label: string;
}

export interface AppState {
  status: DataStatus;
  /** `demo` declara datos sintéticos; la UI lo muestra siempre. */
  sourceKind: 'demo' | 'native';
  /** Todo el historial, sin aplicaciones. */
  heads: SnapshotHead[];
  /** Las últimas capturas, completas: la actual es la última. */
  recent: Snapshot[];
  /** Los cambios más recientes, no todos (ver `AppStateProvider`). */
  changes: ChangeEvent[];
  capabilities: Capabilities;
  error: string | null;

  screen: Screen;
  tab: AppTab;
  onboardingStep: 1 | 2 | 3;

  changesFilter: ChangeFilter;
  openChangeId: string | null;

  appSort: AppSort;
  appQuery: string;
  selectedPackage: string | null;

  /** Opción elegida en «¿Qué cambió desde…?» (`null` = aún eligiendo). */
  compareFromId: string | null;
  marker: MarkerPoint | null;
}

export type Action =
  | { type: 'data/loading' }
  | {
      type: 'data/loaded';
      sourceKind: 'demo' | 'native';
      heads: SnapshotHead[];
      recent: Snapshot[];
      changes: ChangeEvent[];
      capabilities: Capabilities;
    }
  | { type: 'data/failed'; message: string }
  | { type: 'nav'; screen: Screen; tab?: AppTab }
  | { type: 'onboarding/step'; step: 1 | 2 | 3 }
  | { type: 'onboarding/finish' }
  | { type: 'changes/filter'; filter: ChangeFilter }
  | { type: 'changes/toggle'; id: string }
  | { type: 'apps/sort'; sort: AppSort }
  | { type: 'apps/query'; query: string }
  | { type: 'apps/open'; packageName: string }
  | { type: 'apps/back' }
  | { type: 'compare/pick'; optionId: string }
  | { type: 'compare/back' }
  | { type: 'compare/mark'; capturedAt: string }
  | { type: 'compare/unmark' };

export const INITIAL_STATE: AppState = {
  status: 'loading',
  sourceKind: 'demo',
  heads: [],
  recent: [],
  changes: [],
  capabilities: { usageAccess: false, appStorageStats: false, packageVisibility: 'filtered' },
  error: null,

  screen: 'onboarding',
  tab: 'home',
  onboardingStep: 1,

  changesFilter: 'Todo',
  openChangeId: null,

  appSort: 'recientes',
  appQuery: '',
  selectedPackage: null,

  compareFromId: null,
  marker: null,
};

export function reducer(state: AppState, action: Action): AppState {
  switch (action.type) {
    case 'data/loading':
      return { ...state, status: 'loading', error: null };

    case 'data/loaded':
      return {
        ...state,
        status: 'ready',
        error: null,
        sourceKind: action.sourceKind,
        heads: action.heads,
        recent: action.recent,
        changes: action.changes,
        capabilities: action.capabilities,
      };

    case 'data/failed':
      return { ...state, status: 'error', error: action.message };

    case 'nav':
      return {
        ...state,
        screen: action.screen,
        tab: action.tab ?? state.tab,
        openChangeId: null,
        // Salir de Comparar descarta la comparación en curso, no el punto de referencia.
        compareFromId: action.screen === 'compare' ? state.compareFromId : null,
      };

    case 'onboarding/step':
      return { ...state, screen: 'onboarding', onboardingStep: action.step };

    case 'onboarding/finish':
      return { ...state, screen: 'home', tab: 'home' };

    case 'changes/filter':
      return { ...state, changesFilter: action.filter, openChangeId: null };

    case 'changes/toggle':
      return { ...state, openChangeId: state.openChangeId === action.id ? null : action.id };

    case 'apps/sort':
      return { ...state, appSort: action.sort };

    case 'apps/query':
      return { ...state, appQuery: action.query };

    case 'apps/open':
      return { ...state, screen: 'appDetail', tab: 'apps', selectedPackage: action.packageName };

    case 'apps/back':
      return { ...state, screen: 'apps', tab: 'apps', selectedPackage: null };

    case 'compare/pick':
      return { ...state, screen: 'compare', tab: 'compare', compareFromId: action.optionId };

    case 'compare/back':
      return { ...state, compareFromId: null };

    case 'compare/mark':
      return { ...state, marker: { capturedAt: action.capturedAt, label: 'Marcado por ti' } };

    case 'compare/unmark':
      return { ...state, marker: null };

    default:
      return state;
  }
}
