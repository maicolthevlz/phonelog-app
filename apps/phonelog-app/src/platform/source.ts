import type {
  AppPoint,
  Capabilities,
  CapabilityRegistry,
  CaptureAttempt,
  CapturePreferences,
  CaptureResult,
  ChangeEvent,
  ComparisonResult,
  DistractionLoop,
  Insight,
  Snapshot,
  SnapshotHead,
  TimelinePage,
  TimelineQuery,
} from './types';

/**
 * Puerto de acceso a datos del dispositivo.
 *
 * Es la **única** frontera entre la UI y la plataforma. Ningún componente ni pantalla
 * puede importar `NativeModules` ni leer del sistema por su cuenta (ADR-0005).
 *
 * Dos implementaciones:
 *   - `demoSource`   → datos del prototipo. Funciona en cualquier host.
 *   - `nativeSource` → módulo nativo Kotlin (UsageStats/StorageStats/Package/StatFs).
 */

/**
 * Rango de cambios, por instante.
 *
 * Son instantes ISO-8601 y no identificadores de snapshot: el almacén indexa los cambios
 * por `at_millis`, así que un rango temporal se resuelve con el índice, mientras que un par
 * de ids obligaría a resolverlos antes a sus fechas.
 */
export interface ChangeQuery {
  /** `null` = desde el principio del historial. */
  fromIso?: string | null;
  /** `null` = hasta ahora. */
  toIso?: string | null;
}

export interface SnapshotSource {
  /** De dónde salen los datos. La UI lo declara al usuario. */
  readonly kind: 'demo' | 'native';

  /** Capacidades observables ahora mismo (permisos, visibilidad de paquetes). */
  getCapabilities(): Promise<Capabilities>;

  /**
   * Cabeceras de todo el historial, de la más antigua a la más reciente. Es lo que se lee
   * al abrir: su coste no depende de cuántas aplicaciones tenga el teléfono.
   */
  listHeads(): Promise<SnapshotHead[]>;

  /** Las `limit` capturas más recientes, completas y en orden cronológico. */
  listRecentSnapshots(limit: number): Promise<Snapshot[]>;

  /** Una captura completa, cuando se mira. `null` si ya no existe. */
  getSnapshot(id: string): Promise<Snapshot | null>;

  /** La evolución de una aplicación, de la más antigua a la más reciente. */
  getAppHistory(packageName: string, limit?: number): Promise<AppPoint[]>;

  /**
   * Historial completo con todas sus aplicaciones.
   *
   * Se conserva por compatibilidad. Ninguna pantalla debe usarlo: con meses de historial
   * son cientos de miles de aplicaciones cruzando el puente.
   */
  listSnapshots(): Promise<Snapshot[]>;

  /** Los `limit` cambios más recientes. El historial entero se pagina con `getTimeline`. */
  listRecentChanges(limit: number): Promise<ChangeEvent[]>;

  /**
   * Cambios **ya detectados** por el motor canónico (`phonelog-core`, Java).
   * El cliente no implementa reglas de diff.
   */
  listChanges(query?: ChangeQuery): Promise<ChangeEvent[]>;

  /** Captura un snapshot nuevo. En modo demostración devuelve el último. */
  capture(): Promise<Snapshot>;

  /**
   * Abre los Ajustes de Android en la pantalla de Acceso de uso
   * (`Settings.ACTION_USAGE_ACCESS_SETTINGS`). Devuelve `false` si la plataforma no
   * permite abrirla (p. ej. en modo demostración).
   *
   * Android **no** permite conceder este permiso desde una app: como mucho, se puede
   * llevar al usuario a la pantalla correcta.
   */
  openUsageAccessSettings(): Promise<boolean>;

  /** Si Android deja a PhoneLog mostrar notificaciones ahora mismo. */
  areNotificationsEnabled(): Promise<boolean>;

  /**
   * Abre los ajustes de notificaciones de PhoneLog, para cuando el permiso se negó y Android
   * ya no vuelve a preguntar. Devuelve `false` si no se pudo abrir.
   */
  openNotificationSettings(): Promise<boolean>;

  // ── Motores del núcleo ─────────────────────────────────────────────────────
  //
  // Los cinco métodos siguientes no calculan nada en TypeScript: invocan los motores
  // canónicos de `phonelog-core` a través del puente y devuelven su resultado ya
  // estructurado. Es la regla de arquitectura n.º 3 — el cliente presenta, no decide.

  /**
   * El registro completo de capacidades, con los seis estados reales.
   *
   * Se distingue de `getCapabilities()` en que aquella devuelve la proyección de tres
   * booleanos del contrato de snapshot, y esta el estado comprobado de cada capacidad
   * con su motivo. La pantalla de permisos usa esta.
   */
  getCapabilityRegistry(): Promise<CapabilityRegistry>;

  /** Una página de la línea temporal: bandejas, filtros, búsqueda y paginación. */
  getTimeline(query?: TimelineQuery): Promise<TimelinePage>;

  /**
   * Observaciones estadísticas sobre el historial.
   *
   * Devuelve una lista **vacía** cuando no hay datos suficientes para hablar de
   * «habitual». Una lista vacía es una respuesta, no un fallo.
   */
  getInsights(): Promise<Insight[]>;

  /**
   * Bucles de distracción entre dos instantes ISO-8601 (por defecto, las últimas 24 h).
   *
   * Lista vacía sin acceso de uso, sin eventos recientes o con un APK anterior que no
   * trae el detector: no haber bucles es una respuesta, no un fallo.
   */
  listDistractionLoops(fromIso?: string, toIso?: string): Promise<DistractionLoop[]>;

  /**
   * «¿Qué cambió desde…?» entre dos instantes ISO-8601.
   *
   * Maneja fechas sin captura, permisos revocados a mitad de tramo y observaciones
   * incompletas: el resultado trae su cobertura y sus limitaciones explicadas.
   */
  compareRange(fromIso: string, toIso: string): Promise<ComparisonResult>;

  /** Captura ahora, con el estado y los errores parciales declarados. */
  captureNow(): Promise<CaptureResult>;

  /**
   * Captura al abrir, pero solo si la última ya tiene al menos `minMinutes`.
   *
   * Es lo que hace que abrir la app observe algo. Sin umbral, volver del segundo plano
   * recorrería el inventario entero cada vez; con él, el coste se paga una vez por
   * ventana. El resultado trae `captured: false` cuando se omitió.
   */
  captureIfStale(minMinutes: number): Promise<CaptureResult>;

  /** Preferencias de observación guardadas en el dispositivo. */
  getPreferences(): Promise<CapturePreferences>;

  /** Guarda las preferencias indicadas; las ausentes no se tocan. */
  setPreferences(values: Partial<CapturePreferences>): Promise<boolean>;

  // ── Privacidad y preferencias ──────────────────────────────────────────────

  /**
   * Guarda el historial (`json`), la última captura (`apps`) o los cambios (`changes`) en el
   * archivo que elija el usuario. Lo escribe el módulo nativo: el contenido no pasa por aquí.
   * Devuelve lo que se guardó, o `null` si se canceló.
   */
  exportHistory(kind: 'json' | 'apps' | 'changes'): Promise<string | null>;

  /** Rutas locales de los iconos reales; los que falten no tienen icono. */
  getAppIcons(packageNames: string[]): Promise<Record<string, string>>;

  /** Borra todo el historial. La confirmación es de la interfaz. */
  deleteHistory(): Promise<boolean>;

  /** Aplica la retención y devuelve cuántas capturas se borraron. */
  applyRetention(days: number): Promise<number>;

  /** Programa o cancela la observación en segundo plano. */
  setBackgroundCapture(enabled: boolean, intervalHours: number): Promise<boolean>;

  /** Intentos de captura recientes, para explicar los huecos del historial. */
  recentAttempts(): Promise<CaptureAttempt[]>;
}

/** Error de lectura de la plataforma, con causa declarada (nunca silenciosa). */
export class CollectionError extends Error {
  readonly reason: 'permission' | 'platform' | 'invalid-data' | 'unavailable';

  constructor(reason: CollectionError['reason'], message: string) {
    super(message);
    this.name = 'CollectionError';
    this.reason = reason;
  }
}
