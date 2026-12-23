import { createContext, useContext, useEffect, useMemo, type ReactNode } from 'react';
import { Appearance, useColorScheme } from 'react-native';
import type { ThemePreference } from '../platform/types';
import { fontFamily } from '../design/tokens';

/**
 * Identidad visual «PHONELOG crema/coral».
 *
 * Es un **segundo** sistema de diseño, añadido junto al latón oscuro de
 * `src/design/tokens.ts`, que permanece intacto y sigue sirviendo a las pantallas de
 * `src/screens/`. Las dos identidades no comparten componentes porque no difieren solo
 * en color: una usa esquinas rectas y filetes de 1px; esta, radios de 16–24 px y sombras
 * muy suaves.
 *
 * Reglas de identidad:
 *  - fondo crema cálido, superficies blancas cálidas;
 *  - un acento protagonista (coral) y tres acentos de dato (verde, azul, gris);
 *  - radios 12/16/20/24 y pastillas;
 *  - sombras apenas perceptibles, nunca bordes marcados.
 */

export type ThemeMode = 'light' | 'dark';

/** Acentos de dato. Son semánticos: cada métrica tiene su color fijo en las dos modalidades. */
export interface Accent {
  /** Color del glifo. */
  fg: string;
  /** Fondo de la pastilla que lo contiene. */
  bg: string;
}

export interface Theme {
  mode: ThemeMode;

  /** Lienzo de la pantalla. */
  bg: string;
  /** Tarjetas y celdas. */
  surface: string;
  /** Superficie hundida (buscador, pastillas inertes). */
  inset: string;
  /** Superficie pulsada. */
  pressed: string;
  /** Cabecera oscura de Inicio: es negra en ambos modos, es parte de la composición. */
  headerBg: string;

  text: string;
  text2: string;
  text3: string;

  coral: string;
  /** Coral para texto pequeño: mismo tono, con contraste suficiente sobre el fondo. */
  coralText: string;
  coralDeep: string;
  /** Tinta sobre coral. */
  onCoral: string;
  /** Velo coral para fondos de pastilla. */
  coralSoft: string;

  green: Accent;
  blue: Accent;
  grey: Accent;
  coralAccent: Accent;

  line: string;
  lineSoft: string;
  /** Raíl vertical de la línea temporal. */
  rail: string;

  /** Sombra de tarjeta (se reparte en props nativas en `elevation.ts`). */
  shadow: string;
}

const CORAL = '#FF6257';
const CORAL_DEEP = '#F04E45';

export const lightTheme: Theme = {
  mode: 'light',

  bg: '#F8F5F0',
  surface: '#FFFCF8',
  inset: '#F2EEE8',
  pressed: '#EFEAE3',
  headerBg: '#111418',

  text: '#111418',
  text2: '#5F6268',
  text3: '#686B71',

  coral: CORAL,
  coralText: '#C2342B',
  coralDeep: CORAL_DEEP,
  onCoral: '#FFFFFF',
  coralSoft: '#FFE9E6',

  green: { fg: '#1FA97A', bg: '#D4F2E3' },
  blue: { fg: '#3B74F2', bg: '#DEE8FD' },
  grey: { fg: '#74777D', bg: '#EAE6E0' },
  coralAccent: { fg: CORAL, bg: '#FFE2DE' },

  line: 'rgba(17,20,24,0.08)',
  lineSoft: 'rgba(17,20,24,0.05)',
  rail: 'rgba(17,20,24,0.10)',

  shadow: '#A89C8C',
};

export const darkTheme: Theme = {
  mode: 'dark',

  bg: '#111418',
  surface: '#191D23',
  inset: '#1E232A',
  pressed: '#242A32',
  headerBg: '#111418',

  text: '#F7F5F2',
  text2: '#9BA0A7',
  text3: '#8C9198',

  coral: CORAL,
  coralText: '#FF7A70',
  coralDeep: CORAL_DEEP,
  onCoral: '#FFFFFF',
  coralSoft: 'rgba(255,98,87,0.16)',

  green: { fg: '#3BD69B', bg: 'rgba(59,214,155,0.16)' },
  blue: { fg: '#6E9BFF', bg: 'rgba(110,155,255,0.16)' },
  grey: { fg: '#9BA0A7', bg: 'rgba(255,255,255,0.08)' },
  coralAccent: { fg: CORAL, bg: 'rgba(255,98,87,0.18)' },

  line: 'rgba(255,255,255,0.09)',
  lineSoft: 'rgba(255,255,255,0.06)',
  rail: 'rgba(255,255,255,0.14)',

  shadow: '#000000',
};

export const radius = {
  sm: 10,
  md: 14,
  lg: 16,
  xl: 20,
  xxl: 24,
  /** Esquinas superiores de la hoja crema de Inicio. */
  sheet: 28,
  pill: 999,
} as const;

export const space = {
  xxs: 2,
  xs: 4,
  sm: 6,
  md: 8,
  lg: 12,
  xl: 16,
  xxl: 20,
  xxxl: 24,
  /** Margen horizontal estándar de pantalla. */
  screen: 18,
} as const;

/**
 * Escala tipográfica. Archivo ya viaja en `assets/fonts` para la identidad latón;
 * se reutiliza aquí (titulares en 600, métricas grandes, cuerpo en 400/500).
 */
export const type = {
  /** Titular de onboarding — 30/1.15 */
  display: { fontFamily: fontFamily.sans600, fontSize: 30, lineHeight: 35, letterSpacing: -0.6 },
  /** «Hoy» de Inicio y métrica mayor de Espacio — 34 */
  hero: { fontFamily: fontFamily.sans600, fontSize: 34, lineHeight: 38, letterSpacing: -0.8 },
  /** Título de pantalla — 22 */
  h1: { fontFamily: fontFamily.sans600, fontSize: 22, lineHeight: 27, letterSpacing: -0.4 },
  /** Título de tarjeta / marca de cabecera — 17 */
  h2: { fontFamily: fontFamily.sans600, fontSize: 17, lineHeight: 22, letterSpacing: -0.2 },
  /** Métrica de tarjeta de estado — 19 */
  metric: { fontFamily: fontFamily.sans600, fontSize: 19, lineHeight: 23, letterSpacing: -0.3 },
  /** Métrica en pantallas estrechas (≤360 px): cabe «5 h 03 min» sin recortarse. */
  metricSm: { fontFamily: fontFamily.sans600, fontSize: 15, lineHeight: 19, letterSpacing: -0.2 },
  /** Nombre de app / fila principal — 14,5 */
  rowTitle: { fontFamily: fontFamily.sans600, fontSize: 14.5, lineHeight: 19 },
  /** Cuerpo — 14 */
  body: { fontFamily: fontFamily.sans400, fontSize: 14, lineHeight: 20 },
  /** Cuerpo destacado — 14 */
  bodyStrong: { fontFamily: fontFamily.sans500, fontSize: 14, lineHeight: 20 },
  /** Secundario — 12,5 */
  sub: { fontFamily: fontFamily.sans400, fontSize: 12.5, lineHeight: 17 },
  /** Secundario destacado — 12,5 */
  subStrong: { fontFamily: fontFamily.sans500, fontSize: 12.5, lineHeight: 17 },
  /** Nota — 11,5 */
  note: { fontFamily: fontFamily.sans400, fontSize: 11.5, lineHeight: 16 },
  /** Nota destacada — 11,5 */
  noteStrong: { fontFamily: fontFamily.sans500, fontSize: 11.5, lineHeight: 16 },
  /** Hora de la línea temporal — 11,5 tabular */
  time: { fontFamily: fontFamily.sans500, fontSize: 11.5, lineHeight: 16 },
  /** Etiqueta de pestaña — 10 */
  tab: { fontFamily: fontFamily.sans500, fontSize: 10, lineHeight: 13 },
  /** Marca de la cabecera — 15, tracking amplio */
  brand: { fontFamily: fontFamily.sans600, fontSize: 15, lineHeight: 19, letterSpacing: 1.6 },
} as const;

export type TypeToken = keyof typeof type;

const ThemeContext = createContext<Theme>(lightTheme);

/**
 * Con `system` el tema es el del teléfono y cambia con él. Elegir claro u oscuro se comunica
 * también a Android, para que sus diálogos no salgan del revés.
 */
export function ThemeProvider({
  preference = 'light',
  children,
}: {
  preference?: ThemePreference;
  children: ReactNode;
}) {
  const system = useColorScheme();
  useEffect(() => {
    // react-native-web no lo implementa.
    Appearance.setColorScheme?.(preference === 'system' ? 'unspecified' : preference);
  }, [preference]);
  const mode: ThemeMode = preference === 'system' ? (system === 'dark' ? 'dark' : 'light') : preference;
  const theme = useMemo(() => (mode === 'dark' ? darkTheme : lightTheme), [mode]);
  return <ThemeContext.Provider value={theme}>{children}</ThemeContext.Provider>;
}

export function useTheme(): Theme {
  return useContext(ThemeContext);
}
