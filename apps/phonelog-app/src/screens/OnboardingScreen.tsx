import { Pressable, ScrollView, StyleSheet, View } from 'react-native';
import { color, hairline, space } from '../design/tokens';
import { Mono, Sans } from '../components/Text';
import { Panel } from '../components/Panel';
import { LinkText } from '../components/Link';
import { useApp } from '../state/AppStateProvider';

/**
 * Onboarding en tres pasos (fiel al prototipo):
 *  1. qué es PHONELOG, con la ilustración de una línea temporal;
 *  2. cómo funciona, capa por capa;
 *  3. permisos, **leídos del dispositivo**, no prometidos.
 *
 * No se pide ningún permiso desde aquí: si el usuario quiere ampliar el historial, se
 * le lleva a los Ajustes de Android (el sistema no permite concederlo desde una app).
 */

const RAIL: Array<{ width: number; label?: string; tone: 'dim' | 'mid' | 'brass' }> = [
  { width: 18, label: '6 días', tone: 'dim' },
  { width: 34, label: '8 días', tone: 'dim' },
  { width: 26, tone: 'dim' },
  { width: 58, label: '10 días', tone: 'mid' },
  { width: 44, tone: 'mid' },
  { width: 96, label: '12 días', tone: 'brass' },
  { width: 130, label: 'HOY', tone: 'brass' },
];

export function OnboardingScreen() {
  const { state, dispatch, source } = useApp();
  const { capabilities, onboardingStep } = state;
  const isLast = onboardingStep === 3;

  const railColor = (tone: 'dim' | 'mid' | 'brass') =>
    tone === 'brass' ? color.brass : tone === 'mid' ? color.dotOff : color.lineTrack;

  const permissions = [
    {
      name: 'Acceso de uso',
      state: capabilities.usageAccess ? 'CONCEDIDO' : 'OPCIONAL',
      tone: capabilities.usageAccess ? 'brass' : 'brass',
      unlocks: 'Añade uso por aplicación a tu historial.',
    },
    {
      name: 'Tamaño por aplicación',
      state: capabilities.appStorageStats ? 'DISPONIBLE' : 'SEGÚN DISPOSITIVO',
      tone: capabilities.appStorageStats ? 'text3' : 'dim',
      unlocks: 'Depende de los permisos y de la visibilidad que conceda Android.',
    },
    {
      name: 'Espacio del dispositivo',
      state: 'SIEMPRE DISPONIBLE',
      tone: 'text3',
      unlocks: 'No requiere ningún permiso: es un dato observable del sistema.',
    },
  ] as const;

  return (
    <View style={styles.container}>
      <View style={styles.topRow}>
        <View style={styles.dots}>
          {([1, 2, 3] as const).map(step => (
            <View
              key={step}
              style={[
                styles.dot,
                { backgroundColor: step === onboardingStep ? color.brass : color.dotIdle },
              ]}
            />
          ))}
        </View>
        <LinkText label="saltar" onPress={() => dispatch({ type: 'onboarding/finish' })} />
      </View>

      <ScrollView contentContainerStyle={styles.content} showsVerticalScrollIndicator={false}>
        {onboardingStep === 1 ? (
          <View style={styles.step}>
            <View style={styles.rail}>
              {RAIL.map((entry, index) => (
                <View key={`${entry.width}-${index}`} style={styles.railRow}>
                  <View
                    style={{
                      width: entry.width,
                      height: 2,
                      backgroundColor: railColor(entry.tone),
                    }}
                  />
                  {entry.label ? (
                    <Mono token="monoMicro" tone="ghost">
                      {entry.label}
                    </Mono>
                  ) : null}
                </View>
              ))}
            </View>
            <Sans token="display" tone="text">
              Entiende cómo cambia tu teléfono.
            </Sans>
          </View>
        ) : null}

        {onboardingStep === 2 ? (
          <View style={styles.step}>
            <Sans token="title" tone="text">
              PHONELOG compara estados del dispositivo para construir un historial privado.
            </Sans>
            <Panel padded={false} style={styles.layers}>
              {[
                ['CAPTURA', 'lee lo que Android permite observar'],
                ['SNAPSHOT', 'guarda ese estado en tu dispositivo'],
                ['DIFF', 'compara dos estados'],
                ['HISTORIAL', 'ordena los cambios en el tiempo'],
              ].map(([k, v]) => (
                <View key={k} style={styles.layerRow}>
                  <Mono token="monoMicro" tone="brass" style={styles.layerKey}>
                    {k}
                  </Mono>
                  <Sans token="sub" tone="dim" style={styles.layerValue}>
                    {v}
                  </Sans>
                </View>
              ))}
            </Panel>
            <Mono token="monoSm" tone="faint2">
              Sin cuenta. Sin servidor. Todo permanece en el dispositivo.
            </Mono>
          </View>
        ) : null}

        {isLast ? (
          <View style={styles.step}>
            <Sans token="title" tone="text">
              Permisos opcionales
            </Sans>
            <Sans token="sub" tone="dim">
              Puedes usar PHONELOG sin conceder nada. Cada permiso añade una parte del
              historial.
            </Sans>
            <View style={styles.permissions}>
              {permissions.map(permission => (
                <View key={permission.name} style={styles.permission}>
                  <View style={styles.permissionHead}>
                    <Sans token="bodySm" tone="text">
                      {permission.name}
                    </Sans>
                    <Mono
                      token="monoMicroWide"
                      tone={permission.tone}
                      style={styles.permissionState}
                    >
                      {permission.state}
                    </Mono>
                  </View>
                  <Sans token="note" tone="faint">
                    {permission.unlocks}
                  </Sans>
                </View>
              ))}
            </View>
            {!capabilities.usageAccess ? (
              <Mono token="monoMicro" tone="faint2">
                {state.sourceKind === 'demo'
                  ? 'En modo demostración el permiso no se puede conceder: los datos son sintéticos.'
                  : 'Android no permite conceder Acceso de uso desde una app: se abre en Ajustes.'}
              </Mono>
            ) : null}
          </View>
        ) : null}
      </ScrollView>

      <View style={styles.footer}>
        <Pressable
          accessibilityRole="button"
          onPress={() => {
            if (onboardingStep === 1) {
              dispatch({ type: 'onboarding/step', step: 2 });
            } else if (onboardingStep === 2) {
              dispatch({ type: 'onboarding/step', step: 3 });
            } else {
              dispatch({ type: 'onboarding/finish' });
            }
          }}
          style={({ pressed }) => [
            styles.cta,
            pressed && { backgroundColor: color.brassHi },
          ]}
        >
          <Sans token="cta" tone="ink">
            {isLast ? 'Entrar sin conceder nada' : 'Continuar'}
          </Sans>
        </Pressable>
        {isLast && !capabilities.usageAccess && source && state.sourceKind === 'native' ? (
          <Pressable
            accessibilityRole="button"
            onPress={() => {
              void source.openUsageAccessSettings();
            }}
            style={({ pressed }) => [styles.secondary, pressed && { opacity: 0.7 }]}
          >
            <Mono token="monoMicroWide" tone="brass">
              ABRIR AJUSTES DE ACCESO DE USO
            </Mono>
          </Pressable>
        ) : null}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
    backgroundColor: color.bg,
    paddingTop: space.xxl + 6,
    paddingHorizontal: 24,
    paddingBottom: 24,
  },
  topRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  dots: {
    flexDirection: 'row',
    gap: space.sm,
  },
  dot: {
    width: 22,
    height: 2,
  },
  content: {
    flexGrow: 1,
    justifyContent: 'center',
    paddingVertical: space.xxl,
  },
  step: {
    gap: space.xxl,
  },
  rail: {
    gap: 3,
  },
  railRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
  },
  layers: {
    padding: space.xl,
    gap: space.md,
  },
  layerRow: {
    flexDirection: 'row',
    alignItems: 'baseline',
    gap: 12,
  },
  layerKey: {
    width: 74,
  },
  layerValue: {
    flex: 1,
  },
  permissions: {
    backgroundColor: color.line,
    gap: hairline,
  },
  permission: {
    backgroundColor: color.surface,
    paddingHorizontal: space.xl,
    paddingVertical: space.lg,
    gap: space.sm,
  },
  permissionHead: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: space.md,
  },
  permissionState: {
    borderWidth: hairline,
    borderColor: color.lineTrack,
    paddingHorizontal: 7,
    paddingVertical: 5,
  },
  footer: {
    gap: space.md,
  },
  cta: {
    height: 52,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: color.brass,
  },
  secondary: {
    alignItems: 'center',
    paddingVertical: 12,
    borderWidth: hairline,
    borderColor: color.brass,
  },
});
