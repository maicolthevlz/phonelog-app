import { useCallback, useEffect, useState } from 'react';
import { AppState as RNAppState } from 'react-native';
import { requestNotificationPermission } from '../platform/notifications';
import { useApp } from './AppStateProvider';

/** Por qué el aviso no puede salir aunque el usuario lo quiera. */
export type LoopAlertProblem = 'denied' | 'blocked' | null;

export interface LoopAlertsResult {
  /** Lo que está guardado en el teléfono. */
  enabled: boolean;
  /** Si el conmutador se puede tocar: hace falta un dispositivo real con acceso de uso. */
  canToggle: boolean;
  busy: boolean;
  problem: LoopAlertProblem;
  setEnabled: (next: boolean) => Promise<void>;
  openSettings: () => void;
}

/**
 * Aviso de bucles por notificación.
 *
 * El permiso se pide en el momento de encenderlo, nunca antes: quien no usa el aviso no ve el
 * diálogo. Si Android ya no deja preguntar, se ofrece abrir sus ajustes. Al volver de ellos
 * (la app pasa a primer plano) se comprueba otra vez.
 */
export function useLoopAlerts(): LoopAlertsResult {
  const { source, state, preferences, savePreferences } = useApp();
  const [notificationsAllowed, setNotificationsAllowed] = useState<boolean | null>(null);
  const [problem, setProblem] = useState<LoopAlertProblem>(null);
  const [busy, setBusy] = useState(false);
  // release/1.0 guarda las capacidades en el estado, no en cada captura.
  const usageAccess = state.capabilities.usageAccess;
  const isDemo = state.sourceKind === 'demo';
  const enabled = preferences?.loopAlerts ?? false;

  const check = useCallback(async () => {
    if (!source || isDemo) {
      return;
    }
    try {
      setNotificationsAllowed(await source.areNotificationsEnabled());
    } catch {
      setNotificationsAllowed(null);
    }
  }, [source, isDemo]);

  useEffect(() => {
    void check();
    const subscription = RNAppState.addEventListener('change', next => {
      if (next === 'active') {
        void check();
      }
    });
    return () => subscription.remove();
  }, [check]);

  const setEnabled = useCallback(
    async (next: boolean) => {
      if (!next) {
        setProblem(null);
        await savePreferences({ loopAlerts: false });
        return;
      }
      setBusy(true);
      try {
        const permission = await requestNotificationPermission();
        if (permission !== 'granted') {
          setProblem(permission);
          return;
        }
        const allowed = source ? await source.areNotificationsEnabled() : false;
        setNotificationsAllowed(allowed);
        if (!allowed) {
          setProblem('blocked');
          return;
        }
        setProblem(null);
        await savePreferences({ loopAlerts: true });
      } finally {
        setBusy(false);
      }
    },
    [savePreferences, source],
  );

  const openSettings = useCallback(() => {
    void source?.openNotificationSettings();
  }, [source]);

  return {
    enabled,
    canToggle: preferences !== null && !isDemo && usageAccess,
    busy,
    // Encendido pero con las notificaciones apagadas después en Android: también es un bloqueo.
    problem: problem ?? (enabled && notificationsAllowed === false ? 'blocked' : null),
    setEnabled,
    openSettings,
  };
}
