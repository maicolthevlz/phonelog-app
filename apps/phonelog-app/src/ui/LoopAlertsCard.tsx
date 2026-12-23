import { StyleSheet, Switch, View } from 'react-native';
import { useLoopAlerts } from '../state/useLoopAlerts';
import { Card, QuietButton, Txt } from './components';
import { space, useTheme } from './theme';

/**
 * Conmutador del aviso de bucles por notificación, con su explicación delante.
 *
 * La explicación va antes del diálogo de Android a propósito: quien lo enciende ya sabe para
 * qué es el permiso y cuántas veces como mucho le va a sonar el teléfono.
 */
export function LoopAlertsCard() {
  const theme = useTheme();
  const { enabled, canToggle, busy, problem, setEnabled, openSettings } = useLoopAlerts();

  const status = enabled
    ? 'Activado. Android revisa cada 15 min o más, así que el aviso llega unos minutos después.'
    : 'Te aviso cuando lleves un rato saltando entre apps, como mucho una vez cada 45 min.';

  return (
    <Card>
      <View style={styles.row}>
        <View style={styles.body}>
          <Txt token="rowTitle">Avisarme con una notificación</Txt>
          <Txt token="note" tone="text2">
            {status}
          </Txt>
        </View>
        <Switch
          value={enabled}
          disabled={!canToggle || busy}
          onValueChange={next => void setEnabled(next)}
          trackColor={{ true: theme.coral, false: theme.inset }}
          thumbColor="#FFFFFF"
          accessibilityLabel="Alternar aviso de bucles por notificación"
        />
      </View>
      {!enabled && problem === null ? (
        <Txt token="note" tone="text3" style={styles.note}>
          Al encenderlo, Android te pedirá permiso para mostrar notificaciones. Solo se usa para este
          aviso, y todo se calcula en el teléfono.
        </Txt>
      ) : null}
      {problem === 'denied' ? (
        <Txt token="note" tone="coral" style={styles.note}>
          Sin el permiso de notificaciones no puedo avisarte. Puedes volver a intentarlo cuando quieras.
        </Txt>
      ) : null}
      {problem === 'blocked' ? (
        <View style={styles.note}>
          <Txt token="note" tone="coral">
            Las notificaciones de PhoneLog están apagadas en Android. Enciéndelas en sus ajustes y
            vuelve aquí.
          </Txt>
          <QuietButton
            label="Abrir ajustes de notificaciones"
            icon="settings"
            onPress={openSettings}
            style={styles.button}
          />
        </View>
      ) : null}
    </Card>
  );
}

const styles = StyleSheet.create({
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
  },
  body: {
    flex: 1,
    gap: 2,
  },
  note: {
    marginTop: space.md,
  },
  button: {
    marginTop: space.md,
  },
});
