import { PermissionsAndroid, Platform } from 'react-native';

/**
 * Resultado de pedir el permiso de notificaciones.
 *
 * - `granted`: se puede avisar.
 * - `denied`: el usuario dijo que no; Android puede volver a preguntar.
 * - `blocked`: Android ya no muestra el diálogo; solo queda abrir los ajustes.
 */
export type NotificationPermission = 'granted' | 'denied' | 'blocked';

/** Primera versión de Android en la que las notificaciones son un permiso que se pide. */
export const NOTIFICATION_PERMISSION_API = 33;

/**
 * Pide el permiso de notificaciones si hace falta.
 *
 * Antes de Android 13 no existe como permiso: las notificaciones vienen permitidas y el
 * usuario solo puede apagarlas en Ajustes. Eso se comprueba aparte con
 * `areNotificationsEnabled`, que cubre los dos casos.
 */
export async function requestNotificationPermission(): Promise<NotificationPermission> {
  if (Platform.OS !== 'android') {
    return 'granted';
  }
  if (typeof Platform.Version === 'number' && Platform.Version < NOTIFICATION_PERMISSION_API) {
    return 'granted';
  }
  const permission = PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS;
  if (!permission) {
    return 'granted';
  }
  const result = await PermissionsAndroid.request(permission);
  if (result === PermissionsAndroid.RESULTS.GRANTED) {
    return 'granted';
  }
  if (result === PermissionsAndroid.RESULTS.NEVER_ASK_AGAIN) {
    return 'blocked';
  }
  return 'denied';
}
