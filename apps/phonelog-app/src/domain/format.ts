/**
 * Formato de valores para es-ES.
 *
 * Sin `Intl`: Hermes y el render determinista de tests no deben depender del ICU del
 * dispositivo, y la app es monolingüe por ahora. Si se añade i18n, este es el único
 * fichero a tocar (y habrá que revisar `Intl` como alternativa).
 */

/** Signo menos tipográfico real (U+2212), como en el prototipo. */
const MINUS = '\u2212';

function nf(value: number, decimals: number): string {
  const fixed = Math.abs(value).toFixed(decimals);
  const [intPart, decPart] = fixed.split('.');
  const grouped = intPart.replace(/\B(?=(\d{3})+(?!\d))/g, '.');
  return decPart ? `${grouped},${decPart}` : grouped;
}

/**
 * Bytes legibles. Reproduce la convención del prototipo:
 *   < 1 GB → MB sin decimales       (842 MB, 428 MB, 96 MB)
 *   ≥ 1 GB → GB con un decimal      (1,4 GB, 39,2 GB)
 */
export function formatBytes(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || !Number.isFinite(bytes)) {
    return 'no disponible';
  }
  const abs = Math.abs(bytes);
  const gb = 1024 ** 3;
  if (abs >= gb) {
    return `${nf(bytes / gb, 1)} GB`;
  }
  const mb = 1024 ** 2;
  if (abs >= mb) {
    return `${nf(bytes / mb, 0)} MB`;
  }
  const kb = 1024;
  if (abs >= kb) {
    return `${nf(bytes / kb, 0)} KB`;
  }
  return `${nf(bytes, 0)} B`;
}

/** Delta de bytes con signo: `+428 MB`, `−4,6 GB`, `sin cambios`. */
export function formatBytesDelta(bytes: number | null | undefined): string {
  if (bytes === null || bytes === undefined || !Number.isFinite(bytes)) {
    return 'no disponible';
  }
  if (bytes === 0) {
    return 'sin cambios';
  }
  const sign = bytes > 0 ? '+' : MINUS;
  return `${sign}${formatBytes(Math.abs(bytes))}`;
}

/** Duración `5 h 03 min` · `47 min` · `12 s`. */
export function formatDuration(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || !Number.isFinite(ms)) {
    return 'no disponible';
  }
  const totalSeconds = Math.round(Math.max(0, ms) / 1000);
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  if (hours > 0) {
    return `${hours} h ${String(minutes).padStart(2, '0')} min`;
  }
  if (minutes > 0) {
    return `${minutes} min`;
  }
  return `${totalSeconds} s`;
}

/** Duración abreviada sin unidad de minutos: `5 h 03` (usada en comparaciones). */
export function formatDurationShort(ms: number | null | undefined): string {
  if (ms === null || ms === undefined || !Number.isFinite(ms)) {
    return '—';
  }
  const totalMinutes = Math.round(Math.max(0, ms) / 60000);
  const hours = Math.floor(totalMinutes / 60);
  const minutes = totalMinutes % 60;
  if (hours > 0) {
    return `${hours} h ${String(minutes).padStart(2, '0')}`;
  }
  return `${minutes} min`;
}

/** Porcentaje con signo: `+61%`, `−8%`. */
export function formatPercentDelta(ratio: number): string {
  const pct = Math.round(ratio * 100);
  if (pct === 0) {
    return '0%';
  }
  return `${pct > 0 ? '+' : MINUS}${Math.abs(pct)}%`;
}

/** Fecha/hora local `20:17`. */
export function formatClock(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) {
    return '—';
  }
  return `${d.getHours()}:${String(d.getMinutes()).padStart(2, '0')}`;
}

const WEEKDAYS = ['DOM', 'LUN', 'MAR', 'MIÉ', 'JUE', 'VIE', 'SÁB'] as const;
const MONTHS = [
  'ENE', 'FEB', 'MAR', 'ABR', 'MAY', 'JUN',
  'JUL', 'AGO', 'SEP', 'OCT', 'NOV', 'DIC',
] as const;

/** `MIÉ 13 AGO` (fiel al prototipo). */
export function formatDayStamp(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) {
    return '—';
  }
  return `${WEEKDAYS[d.getDay()]} ${d.getDate()} ${MONTHS[d.getMonth()]}`;
}

/** `13 AGO` */
export function formatShortDate(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) {
    return '—';
  }
  return `${d.getDate()} ${MONTHS[d.getMonth()]}`;
}

/** `13 AGO · 19:40`, o `8 AGO` si la hora no es fiable (`withTime = false`). */
export function formatObservedAt(iso: string, withTime = true): string {
  const date = formatShortDate(iso);
  return withTime ? `${date} · ${formatClock(iso)}` : date;
}

/** Fecha larga en español para notas: `28 de julio`. */
export function formatLongDate(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) {
    return '—';
  }
  const names = [
    'enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio',
    'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre',
  ];
  return `${d.getDate()} de ${names[d.getMonth()]}`;
}

/**
 * Días **de calendario** entre dos instantes, en hora local.
 *
 * Es la semántica de "hoy" y "ayer" del usuario, no la de las horas transcurridas: un
 * cambio de las 23:50 visto a las 00:10 ocurrió *ayer*, aunque hayan pasado 20 minutos.
 * La sección de cambios y `phonelog-core` usan esta misma regla de bandejas.
 */
export function daysBetween(fromIso: string, toIso: string): number {
  const from = new Date(fromIso);
  const to = new Date(toIso);
  if (Number.isNaN(from.getTime()) || Number.isNaN(to.getTime())) {
    return 0;
  }
  // Se normaliza cada instante a medianoche local vía UTC: la resta no se ve afectada
  // por cambios de horario (DST) ni por fracciones de hora del día.
  const dayFrom = Date.UTC(from.getFullYear(), from.getMonth(), from.getDate());
  const dayTo = Date.UTC(to.getFullYear(), to.getMonth(), to.getDate());
  return Math.round((dayTo - dayFrom) / 86400000);
}

/**
 * Android fecha en 2009 o similar lo que viene de fábrica. PHONELOG exige Android 8 (2017):
 * una instalación anterior no es una fecha real.
 */
export function isFactoryDate(iso: string): boolean {
  return new Date(iso).getFullYear() < 2017;
}

/** `hace 7 días` · `ayer` · `hoy`; a partir de dos meses, en meses o años. */
export function describeAge(fromIso: string, nowIso: string): string {
  const days = daysBetween(fromIso, nowIso);
  if (days <= 0) {
    return 'hoy';
  }
  if (days === 1) {
    return 'ayer';
  }
  if (days >= 730) {
    return `hace ${Math.floor(days / 365)} años`;
  }
  return days >= 60 ? `hace ${Math.floor(days / 30.4)} meses` : `hace ${days} días`;
}
