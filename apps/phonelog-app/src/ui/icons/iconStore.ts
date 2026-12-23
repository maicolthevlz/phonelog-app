import { useSyncExternalStore } from 'react';

/**
 * Los iconos reales de las aplicaciones, pedidos por lotes.
 *
 * Una lista de 250 apps monta decenas de filas en el mismo instante: en lugar de cruzar el
 * puente una vez por fila, se juntan las peticiones de un fotograma en una sola. Lo que Android
 * no sabe dibujar se recuerda como `null` para no volver a preguntar.
 */

type Loader = (packageNames: string[]) => Promise<Record<string, string>>;

/** El mismo tope que el módulo nativo. */
const BATCH = 100;

let loader: Loader | null = null;
const known = new Map<string, string | null>();
const wanted = new Set<string>();
const listeners = new Set<() => void>();
let timer: ReturnType<typeof setTimeout> | null = null;

function notify() {
  listeners.forEach(listener => listener());
}

async function flush() {
  timer = null;
  if (!loader || wanted.size === 0) {
    return;
  }
  const names = [...wanted].slice(0, BATCH);
  names.forEach(name => wanted.delete(name));
  let found: Record<string, string> = {};
  try {
    found = await loader(names);
  } catch {
    // Sin iconos se ve la reserva: no merece un error en pantalla.
  }
  names.forEach(name => known.set(name, found[name] ?? null));
  notify();
  if (wanted.size > 0) {
    schedule();
  }
}

function schedule() {
  timer ??= setTimeout(() => void flush(), 16);
}

function subscribe(packageName: string | null, listener: () => void) {
  listeners.add(listener);
  request(packageName);
  return () => {
    listeners.delete(listener);
  };
}

function request(packageName: string | null) {
  if (packageName && !known.has(packageName)) {
    wanted.add(packageName);
    schedule();
  }
}

/**
 * Conecta la fuente. Repetirlo tras una captura vuelve a preguntar por lo ya pedido (una app
 * pudo actualizarse); lo que se ve no parpadea, porque lo anterior vale hasta que llega lo nuevo.
 */
export function setIconLoader(next: Loader | null) {
  loader = next;
  known.forEach((_, name) => wanted.add(name));
  if (next && wanted.size > 0) {
    schedule();
  }
}

/** La imagen no se pudo abrir (p. ej. Android vació la caché): se usa la reserva. */
export function forgetIcon(packageName: string) {
  known.set(packageName, null);
  notify();
}

export function useIconUri(packageName: string | null): string | null {
  return useSyncExternalStore(
    listener => subscribe(packageName, listener),
    () => (packageName ? known.get(packageName) ?? null : null),
    () => null,
  );
}
