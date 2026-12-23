import { Platform } from 'react-native';

/**
 * Tokens de diseño de PHONELOG.
 *
 * Traducción literal del prototipo visual
 * (`Respuestas sobre alcance y sistema de diseño/PHONELOG Prototipo.dc.html`).
 * Ninguna pantalla debe escribir un color o un tamaño literal: solo tokens.
 *
 * Reglas de identidad (no negociables):
 *  - esquinas rectas (radius 0) salvo pastillas explícitas;
 *  - separadores de 1px, nunca sombras;
 *  - micro-etiquetas monoespaciadas en mayúsculas con tracking;
 *  - un único acento: latón (#d9a44f).
 */

export const color = {
  /** fondo del lienzo (solo fuera de la app, en previsualizaciones) */
  canvas: '#0b0a09',
  /** fondo de la aplicación */
  bg: '#131211',
  /** superficie de tarjetas y celdas */
  surface: '#1b1a18',
  /** superficie pulsada (el hover del prototipo, traducido a touch) */
  surfacePressed: '#221f1b',
  /** fondo de glifos e iniciales */
  glyphBg: '#232120',
  /** fondo hundido (detalle expandido, avisos) */
  inset: '#100f0e',

  brass: '#d9a44f',
  brassHi: '#eabb6d',
  /** tinta sobre latón */
  ink: '#17150f',

  text: '#f2efea',
  text2: '#e6e2dc',
  text3: '#c8c2ba',
  dim: '#a09a92',
  faint: '#8a847c',
  faint2: '#6f6a63',
  muted: '#5c5852',
  ghost: '#4d4944',

  line: 'rgba(255,255,255,0.09)',
  lineSoft: 'rgba(255,255,255,0.07)',
  lineFaint: 'rgba(255,255,255,0.05)',
  lineStrong: 'rgba(255,255,255,0.16)',
  lineTrack: 'rgba(255,255,255,0.13)',
  lineRail: 'rgba(255,255,255,0.12)',
  brassLine: 'rgba(217,164,79,0.4)',

  barFaint: 'rgba(255,255,255,0.22)',
  barMid: 'rgba(255,255,255,0.3)',
  band: 'rgba(255,255,255,0.16)',
  dotIdle: 'rgba(255,255,255,0.18)',
  dotOff: 'rgba(255,255,255,0.2)',
} as const;

export const space = {
  xs: 4,
  sm: 6,
  md: 10,
  lg: 14,
  xl: 18,
  xxl: 22,
  /** padding horizontal estándar de pantalla */
  screen: 20,
} as const;

/** Hairline exacto del prototipo: 1px, sin sombras. */
export const hairline = 1;

export const radius = {
  none: 0,
  pill: 100,
} as const;

export const motion = {
  /** `plIn`: 0.28s ease, translateY(6px) → 0 */
  enterMs: 280,
  enterOffset: 6,
} as const;

/**
 * Familias de fuente por plataforma.
 * Android registra las fuentes por **nombre de fichero** (en minúsculas, como copia
 * `scripts/sync-fonts.mjs`); iOS por nombre PostScript, que no coincide con el de familia.
 * (Ver `assets/fonts` y el README del módulo nativo.)
 */
export const fontFamily = {
  sans400: Platform.select({
    android: 'archivo-400',
    ios: 'ArchivoRoman-Regular',
    web: 'archivo-400',
    default: 'Archivo',
  })!,
  sans500: Platform.select({
    android: 'archivo-500',
    ios: 'ArchivoRoman-Medium',
    web: 'archivo-500',
    default: 'Archivo',
  })!,
  sans600: Platform.select({
    android: 'archivo-600',
    ios: 'ArchivoRoman-SemiBold',
    web: 'archivo-600',
    default: 'Archivo',
  })!,
  mono400: Platform.select({
    android: 'ibmplexmono-regular',
    ios: 'IBMPlexMono-Regular',
    web: 'ibmplexmono-regular',
    default: 'monospace',
  })!,
  mono500: Platform.select({
    android: 'ibmplexmono-medium',
    ios: 'IBMPlexMono-Medium',
    web: 'ibmplexmono-medium',
    default: 'monospace',
  })!,
} as const;

const mono = { fontFamily: fontFamily.mono400 } as const;
const monoMedium = { fontFamily: fontFamily.mono500 } as const;

/**
 * Escala tipográfica del prototipo (tamaño / interlineado / peso / tracking en px).
 */
export const typeScale = {
  /** h1 de onboarding — 34/1.12, 600, -.02em */
  display: { fontFamily: fontFamily.sans600, fontSize: 34, lineHeight: 38, letterSpacing: -0.68 },
  /** h1 de pantalla de inicio — 32/1.1, 600, -.02em */
  h1: { fontFamily: fontFamily.sans600, fontSize: 32, lineHeight: 35, letterSpacing: -0.64 },
  /** h1 de pantalla secundaria — 26/1.1, 600, -.02em */
  screenTitle: { fontFamily: fontFamily.sans600, fontSize: 26, lineHeight: 29, letterSpacing: -0.52 },
  /** titular de onboarding ob2/ob3 — 24/1.3, 600 */
  title: { fontFamily: fontFamily.sans600, fontSize: 24, lineHeight: 31 },
  /** Valor de métrica — 22/1, mono 500 */
  metric: { ...monoMedium, fontSize: 22, lineHeight: 24 },
  /** valor de before/after — 17/1.1, mono 500 */
  value: { ...monoMedium, fontSize: 17, lineHeight: 19 },
  /** valor de transición (extremo antiguo) — 16/1, mono 500 */
  valueSm: { ...monoMedium, fontSize: 16, lineHeight: 18 },
  /** valor de transición — 18/1, mono 500 */
  valueLg: { ...monoMedium, fontSize: 18, lineHeight: 20 },
  /** título de tarjeta — 19/1.2, 600 */
  cardTitle: { fontFamily: fontFamily.sans600, fontSize: 19, lineHeight: 23 },
  /** texto destacado — 15/1.3, 500 */
  bodyStrong: { fontFamily: fontFamily.sans500, fontSize: 15, lineHeight: 20 },
  /** cuerpo — 15/1.4, 400 */
  body: { fontFamily: fontFamily.sans400, fontSize: 15, lineHeight: 21 },
  /** cuerpo menor — 14 */
  bodySm: { fontFamily: fontFamily.sans400, fontSize: 14, lineHeight: 20 },
  /** texto secundario — 13/1.5 */
  sub: { fontFamily: fontFamily.sans400, fontSize: 13, lineHeight: 20 },
  /** nota — 12/1.5 */
  note: { fontFamily: fontFamily.sans400, fontSize: 12, lineHeight: 18 },
  /** nota corta del detalle — 11/1.5 */
  noteSm: { fontFamily: fontFamily.sans400, fontSize: 11, lineHeight: 17 },
  /** fila compacta — 13/1.4 */
  row: { fontFamily: fontFamily.sans400, fontSize: 13, lineHeight: 18 },
  /** etiqueta mono — 11, tracking .06em */
  mono: { ...mono, fontSize: 11, lineHeight: 13, letterSpacing: 0.66 },
  /** etiqueta mono de sección — 10, tracking .16em, mayúsculas */
  monoLabel: { ...monoMedium, fontSize: 10, lineHeight: 14, letterSpacing: 1.6 },
  /** micro-etiqueta mono — 10, tracking .08–.14em */
  monoMicro: { ...mono, fontSize: 10, lineHeight: 13, letterSpacing: 1.0 },
  monoMicroWide: { ...monoMedium, fontSize: 10, lineHeight: 13, letterSpacing: 1.4 },
  /** dato mono pequeño — 11–12 */
  monoSm: { ...mono, fontSize: 12, lineHeight: 15 },
  monoXs: { ...mono, fontSize: 11, lineHeight: 14 },
  /** valor mono de tarjeta o fila — 13 */
  mono13: { ...monoMedium, fontSize: 13, lineHeight: 15 },
  /** valor mono de comparación — 14 */
  mono14: { ...monoMedium, fontSize: 14, lineHeight: 16 },
  /** sello de fecha de la cabecera de inicio — 11, tracking .14em */
  stamp: { ...monoMedium, fontSize: 11, lineHeight: 13, letterSpacing: 1.54 },
  /** etiqueta de pestaña — 9.5 */
  tab: { ...monoMedium, fontSize: 9.5, lineHeight: 12, letterSpacing: 0.57 },
  /** glifo de pestaña — 13 */
  tabGlyph: { ...mono, fontSize: 13, lineHeight: 15 },
  /** llamada principal — 15/1, 600 */
  cta: { fontFamily: fontFamily.sans600, fontSize: 15, lineHeight: 18 },
  /** título de tarjeta de título grande (onboarding/compare) — 28/1.1, 600 */
  screenDisplay: { fontFamily: fontFamily.sans600, fontSize: 28, lineHeight: 31, letterSpacing: -0.56 },
  /** código de color de magnitud 3 (acento) frente a 1–2 (gris) */
} as const;

export type TypeToken = keyof typeof typeScale;
export type ColorToken = keyof typeof color;
