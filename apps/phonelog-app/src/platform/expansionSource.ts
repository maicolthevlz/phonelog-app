import { DeviceEventEmitter, NativeModules, PermissionsAndroid, Platform } from 'react-native';

export interface AnalysisRow { title: string; detail: string; packageName: string | null }
export type AnalysisSection = 'storage' | 'habits' | 'updates' | 'radar' | 'weekly' | 'monthly' | 'chronicle';
export type HistoryReport = Record<AnalysisSection, AnalysisRow[]> & {
  snapshots: number;
  observedDays: number;
  from: string | null;
  to: string | null;
};

export type SettingsScreenKind =
  | 'app' | 'storage' | 'freespace' | 'apps' | 'accessibility' | 'notifications' | 'overlay' | 'device_admin' | 'protect';

export interface SecurityEvidence {
  rule: string;
  detail: string;
  recommendation: string;
  /** Pantalla de Android donde se revisa, o `none`. */
  action: SettingsScreenKind | 'none';
}
export interface SecurityApp {
  packageName: string;
  label: string;
  level: string;
  score: number;
  system: boolean;
  version: string | null;
  evidence: SecurityEvidence[];
  declared: string[];
  granted: string[];
  installer: string | null;
  packageSource: string;
  signers: string[];
  uncertainty: string;
}
export interface SecurityChange {
  at: string;
  packageName: string;
  detail: string;
  /** Los análisis de la primera versión no guardaban lo siguiente. */
  label?: string;
  levelBefore?: string | null;
  levelAfter?: string;
  raised?: boolean;
}
export interface SecurityReport { apps: SecurityApp[]; history: SecurityChange[]; failures: string[]; message: string }

export interface CleanFile {
  id: string;
  name: string;
  bytes: number | null;
  modified: number | null;
  kind: string;
  /** Archivos de contenido idéntico comparten grupo. */
  group: number | null;
  /** Sobra si se conserva el más antiguo de su grupo. */
  duplicate: boolean;
  old: boolean;
  large: boolean;
}
export interface CleanReport { files: CleanFile[]; warnings: string[]; duplicateBytes: number; message: string }
export interface Operation {
  message: string;
  at?: string;
  bytes?: number;
  kind?: string;
  results?: { name: string; success?: boolean; error?: string; verifiedTrashed?: boolean }[];
}

export interface ArchivePreview {
  token: string;
  count: number;
  /** Capturas que aún no están en este teléfono. */
  toAdd: number;
  changes: number;
  experiments: number;
  from: string | null;
  to: string | null;
  model: string | null;
  encrypted: boolean;
  legacy: boolean;
  message: string;
}

export type ExperimentMetric = 'USAGE' | 'STORAGE';
export type ExperimentAction = 'rename' | 'pause' | 'resume' | 'finish' | 'remove';
export interface Experiment {
  id: string;
  title: string;
  packageName: string;
  label?: string;
  metric?: ExperimentMetric;
  startedAt: string;
  finishedAt?: string | null;
  status: 'running' | 'paused' | 'finished';
  result: {
    verdict: 'INSUFFICIENT' | 'LOWER' | 'HIGHER' | 'NO_CLEAR_CHANGE';
    headline: string;
    daysBefore: number;
    daysDuring: number;
    before: number | null;
    during: number | null;
    change: number | null;
    explanation: string[];
  };
}

export interface Progress { phase: string; done: number; total: number }
/** El usuario cerró el selector o canceló: no es un error ni un resultado. */
export interface Cancelled { cancelled: true }

export function wasCancelled(value: object): value is Cancelled {
  return 'cancelled' in value && (value as Cancelled).cancelled === true;
}

/** El código con el que el módulo nativo rechazó, si lo hay. */
export function errorCode(error: unknown): string {
  return error !== null && typeof error === 'object' && 'code' in error ? String((error as { code: unknown }).code) : '';
}

interface ExpansionBridge {
  analyze(): Promise<string>;
  ask(question: string): Promise<string>;
  experiments(): Promise<string>;
  startExperiment(packageName: string, title: string, metric: string): Promise<string>;
  updateExperiment(id: string, action: string, title: string | null): Promise<string>;
  security(): Promise<string>;
  openSettings(kind: string, packageName: string | null): Promise<string>;
  pickFiles(folder: boolean): Promise<string>;
  previewFile(id: string): Promise<string>;
  deleteFiles(ids: string, confirmation: string): Promise<string>;
  trashFiles(ids: string): Promise<string>;
  clearOwnCache(confirmation: string): Promise<string>;
  operations(): Promise<string>;
  exportArchive(password: string | null): Promise<string>;
  previewArchive(): Promise<string>;
  unlockArchive(password: string): Promise<string>;
  restoreArchive(token: string, confirmation: string): Promise<string>;
  discardArchive(): Promise<string>;
  cancelTask(): Promise<string>;
  saveExport(kind: string): Promise<string>;
}

function bridge(): ExpansionBridge {
  const native = NativeModules.PhoneLogExpansion as ExpansionBridge | undefined;
  if (!native) {
    throw new Error('Esta función necesita la app instalada en un teléfono Android.');
  }
  return native;
}

async function read<T>(call: (native: ExpansionBridge) => Promise<string>): Promise<T> {
  const parsed: unknown = JSON.parse(await call(bridge()));
  if (parsed === null || typeof parsed !== 'object') {
    throw new Error('Respuesta nativa incompatible');
  }
  return parsed as T;
}

/** Puerto de las funciones de ampliación: solo este adaptador conoce `NativeModules`. */
export const expansionSource = {
  analyze: () => read<HistoryReport>(n => n.analyze()),
  ask: (question: string) => read<AnalysisRow[]>(n => n.ask(question)),

  experiments: () => read<Experiment[]>(n => n.experiments()),
  startExperiment: (packageName: string, title: string, metric: ExperimentMetric) =>
    read<Experiment[]>(n => n.startExperiment(packageName, title, metric)),
  updateExperiment: (id: string, action: ExperimentAction, title: string | null = null) =>
    read<Experiment[]>(n => n.updateExperiment(id, action, title)),

  security: () => read<SecurityReport>(n => n.security()),
  openSettings: (kind: SettingsScreenKind, packageName: string | null = null) =>
    read<Operation>(n => n.openSettings(kind, packageName)),

  pickFiles: (folder: boolean) => read<CleanReport | Cancelled>(n => n.pickFiles(folder)),
  previewFile: (id: string) => read<Operation>(n => n.previewFile(id)),
  deleteFiles: (ids: string[]) =>
    read<Operation | Cancelled>(n => n.deleteFiles(JSON.stringify(ids), 'ELIMINAR ARCHIVOS')),
  trashFiles: (ids: string[]) => read<Operation | Cancelled>(n => n.trashFiles(JSON.stringify(ids))),
  clearOwnCache: () => read<Operation>(n => n.clearOwnCache('BORRAR CACHE')),
  operations: () => read<Operation[]>(n => n.operations()),

  exportArchive: (password: string | null) => read<Operation | Cancelled>(n => n.exportArchive(password)),
  previewArchive: () => read<ArchivePreview | Cancelled>(n => n.previewArchive()),
  unlockArchive: (password: string) => read<ArchivePreview | Cancelled>(n => n.unlockArchive(password)),
  restoreArchive: (token: string) =>
    read<Operation | Cancelled>(n => n.restoreArchive(token, 'RESTAURAR HISTORIAL')),
  discardArchive: () => read<object>(n => n.discardArchive()),
  saveExport: (kind: 'json' | 'apps' | 'changes') => read<Operation | Cancelled>(n => n.saveExport(kind)),

  cancelTask: () => read<object>(n => n.cancelTask()),
  onProgress(listener: (progress: Progress) => void): () => void {
    const subscription = DeviceEventEmitter.addListener('PhoneLogProgress', listener);
    return () => subscription.remove();
  },

  /** Pide el permiso de avisos. Solo se llama cuando el usuario enciende uno. */
  async requestNotifications(): Promise<boolean> {
    if (Platform.OS !== 'android' || Number(Platform.Version) < 33) {
      return true;
    }
    const result = await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS!);
    return result === PermissionsAndroid.RESULTS.GRANTED;
  },
};
