/**
 * Copia las fuentes canónicas de `assets/fonts` a los directorios nativos.
 *
 * Por qué existe este script:
 *  - Android resuelve `fontFamily` por **nombre de fichero** dentro de
 *    `android/app/src/main/assets/fonts/`, y el nombre debe ir en minúsculas;
 *  - iOS resuelve por nombre PostScript, así que basta con arrastrar los `.ttf`
 *    al proyecto Xcode (ver README), sin renombrar nada.
 *
 * `assets/fonts` es la única fuente de verdad. Este script nunca se ejecuta solo:
 * se lanza con `npm run sync:fonts` y es idempotente.
 */

import { copyFile, mkdir, readdir } from 'node:fs/promises';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, '..');
const source = join(root, 'assets', 'fonts');
const androidTarget = join(root, 'android', 'app', 'src', 'main', 'assets', 'fonts');

/** Nombre de fichero nativo (minúsculas) para cada fuente canónica. */
const ANDROID_NAMES = new Map([
  ['Archivo-400.ttf', 'archivo-400.ttf'],
  ['Archivo-500.ttf', 'archivo-500.ttf'],
  ['Archivo-600.ttf', 'archivo-600.ttf'],
  ['IBMPlexMono-Regular.ttf', 'ibmplexmono-regular.ttf'],
  ['IBMPlexMono-Medium.ttf', 'ibmplexmono-medium.ttf'],
]);

await mkdir(androidTarget, { recursive: true });

const present = await readdir(source);
const missing = [];
for (const [from, to] of ANDROID_NAMES) {
  if (!present.includes(from)) {
    missing.push(from);
    continue;
  }
  await copyFile(join(source, from), join(androidTarget, to));
}
const extra = present.filter(name => name.endsWith('.ttf') && !ANDROID_NAMES.has(name));

if (missing.length > 0) {
  console.error(`Faltan fuentes canónicas en assets/fonts: ${missing.join(', ')}`);
  process.exitCode = 1;
} else {
  console.log(`Fuentes sincronizadas en android/app/src/main/assets/fonts (${ANDROID_NAMES.size}).`);
}
if (extra.length > 0) {
  console.warn(`Fuentes sin destino declarado (revisa tokens.ts): ${extra.join(', ')}`);
}
