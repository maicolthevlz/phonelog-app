/**
 * Alias de `react-native` para la vista previa web.
 *
 * `nativeSource.ts` consulta `TurboModuleRegistry` para decidir si existe el colector
 * Kotlin. react-native-web no lo expone y en un navegador el colector nunca existe:
 * el stub devuelve `null` y la app arranca en modo demostración.
 */

export * from 'react-native-web';

export const NativeModules: Record<string, unknown> = {};

export const TurboModuleRegistry = {
  get: (_name: string): unknown => null,
};

/**
 * react-native-web no trae `PermissionsAndroid`. En un navegador nunca se pide nada
 * (`notifications.ts` sale antes por `Platform.OS`); el stub solo evita que falle el import.
 */
export const PermissionsAndroid = {
  PERMISSIONS: {} as Record<string, string | undefined>,
  RESULTS: { GRANTED: 'granted', DENIED: 'denied', NEVER_ASK_AGAIN: 'never_ask_again' },
  request: async (_permission: string): Promise<string> => 'denied',
  check: async (_permission: string): Promise<boolean> => false,
};
