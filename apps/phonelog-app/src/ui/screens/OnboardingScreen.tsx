import { StyleSheet, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import Svg, { Circle, Defs, LinearGradient, Path, Rect, Stop } from 'react-native-svg';
import { Press, PrimaryButton, Txt, cardShadow } from '../components';
import { AppIcon, EventTile } from '../icons/AppIcon';
import { UiIcon, type UiIconName } from '../icons/UiIcon';
import { radius, space, useTheme, type Theme } from '../theme';

/**
 * Onboarding de tres pasos.
 *
 * Las ilustraciones son composiciones de la propia interfaz (tarjetas, marcas, raíl
 * temporal) en lugar de imágenes: así no hay assets que mantener y el onboarding
 * enseña exactamente los elementos que el usuario encontrará después.
 */

export type OnboardingStep = 1 | 2 | 3;

const COPY: Record<OnboardingStep, { title: string; body: string; cta: string }> = {
  1: {
    title: 'Tu teléfono\ntiene una historia.',
    body: 'Cada instalación, actualización y cambio de espacio forma parte de ella. PHONELOG te ayuda a entenderla.',
    cta: 'Empezar',
  },
  2: {
    title: 'Descubre\nqué cambió.',
    body: 'Compara dos momentos cualesquiera y mira qué se movió entre ellos.',
    cta: 'Continuar',
  },
  3: {
    title: 'Tu historial\nse queda contigo.',
    body: 'Para mostrarte qué cambió, PHONELOG lee qué apps tienes instaladas y el estado del teléfono. Lo hace al abrirla y cada 6 horas, también cuando no la usas. Todo se guarda aquí, no se envía a ningún sitio y puedes apagarlo en Ajustes.',
    cta: 'Aceptar y empezar',
  },
};

/** Paso 1: raíl temporal coral con marcas reales orbitando un teléfono. */
function StoryArt({ theme }: { theme: Theme }) {
  return (
    <View style={styles.art}>
      <View style={[styles.phone, { backgroundColor: theme.surface }, cardShadow(theme)]}>
        <Svg width={92} height={150} viewBox="0 0 92 150">
          <Defs>
            <LinearGradient id="rail" x1="0" y1="0" x2="0" y2="150">
              <Stop offset="0" stopColor="#FF6257" stopOpacity={0.15} />
              <Stop offset="0.5" stopColor="#FF6257" stopOpacity={1} />
              <Stop offset="1" stopColor="#FF6257" stopOpacity={0.15} />
            </LinearGradient>
          </Defs>
          <Rect x={30} y={16} width={2.5} height={118} rx={1.25} fill="url(#rail)" />
          {[30, 58, 86, 114].map(y => (
            <Circle key={y} cx={31} cy={y} r={5} fill="#FF6257" />
          ))}
          {[30, 58, 86, 114].map(y => (
            <Rect key={`bar-${y}`} x={46} y={y - 4} width={34} height={8} rx={4} fill="#EFE9E1" />
          ))}
        </Svg>
      </View>

      <View style={[styles.orbit, styles.orbitTopLeft]}>
        <AppIcon packageName="com.android.vending" size={40} />
      </View>
      <View style={[styles.orbit, styles.orbitLeft]}>
        <AppIcon packageName="com.instagram.android" size={38} />
      </View>
      <View style={[styles.orbit, styles.orbitRight]}>
        <AppIcon packageName="com.spotify.music" size={40} />
      </View>
    </View>
  );
}

/** Paso 2: las dos tarjetas Antes/Ahora y las filas que se comparan. */
function CompareArt({ theme }: { theme: Theme }) {
  return (
    <View style={styles.art}>
      <View style={styles.compareCards}>
        <View style={[styles.beforeAfter, { backgroundColor: theme.surface }, cardShadow(theme)]}>
          <Txt token="note" tone="text3">
            Antes
          </Txt>
          <Txt token="h2">43,8 GB</Txt>
        </View>
        <View
          style={[
            styles.beforeAfter,
            styles.afterCard,
            { backgroundColor: theme.surface },
            cardShadow(theme),
          ]}
        >
          <Txt token="note" tone="text3">
            Ahora
          </Txt>
          <Txt token="h2" tone="coral">
            39,2 GB
          </Txt>
        </View>
      </View>

      <View style={styles.compareRows}>
        <CompareRow icon="apps" accent={theme.grey} label="Aplicaciones" from="87" to="88" />
        <CompareRow icon="clock" accent={theme.blue} label="Uso diario" from="3 h 42" to="5 h 03" />
      </View>
    </View>
  );
}

function CompareRow({
  icon,
  accent,
  label,
  from,
  to,
}: {
  icon: UiIconName;
  accent: { fg: string; bg: string };
  label: string;
  from: string;
  to: string;
}) {
  const theme = useTheme();
  return (
    <View style={styles.compareRow}>
      <EventTile size={30} bg={accent.bg}>
        <UiIcon name={icon} size={16} color={accent.fg} strokeWidth={2} />
      </EventTile>
      <View style={styles.compareRowBody}>
        <Txt token="note" tone="text2">
          {label}
        </Txt>
        <View style={styles.compareValues}>
          <Txt token="subStrong" tone="text2">
            {from}
          </Txt>
          <UiIcon name="chevronRight" size={13} color={theme.text3} strokeWidth={2.4} />
          <Txt token="subStrong">{to}</Txt>
        </View>
      </View>
    </View>
  );
}

/** Paso 3: el escudo coral. */
function PrivacyArt() {
  return (
    <View style={styles.art}>
      <Svg width={150} height={160} viewBox="0 0 150 160">
        <Defs>
          <LinearGradient id="shield" x1="30" y1="10" x2="120" y2="150">
            <Stop offset="0" stopColor="#FF6257" />
            <Stop offset="1" stopColor="#F04E45" />
          </LinearGradient>
        </Defs>
        <Circle cx={75} cy={80} r={66} fill="#FF6257" opacity={0.08} />
        <Circle cx={75} cy={80} r={52} fill="#FF6257" opacity={0.1} />
        <Path
          d="M75 22c12 9 26 14 36 14a5 5 0 0 1 5 5v37c0 28-20 42-39 49a6 6 0 0 1-4 0c-19-7-39-21-39-49V41a5 5 0 0 1 5-5c10 0 24-5 36-14z"
          fill="url(#shield)"
        />
        <Path
          d="M60 80.5 71.5 92 94 69.5"
          stroke="#FFFFFF"
          strokeWidth={7}
          strokeLinecap="round"
          strokeLinejoin="round"
          fill="none"
        />
      </Svg>
    </View>
  );
}

const BENEFITS: Array<{ icon: UiIconName; title: string; body: string }> = [
  { icon: 'lock', title: 'Datos locales', body: 'en tu dispositivo' },
  { icon: 'user', title: 'Sin cuenta', body: 'obligatoria' },
  { icon: 'sliders', title: 'Tú controlas', body: 'los permisos' },
];

export function OnboardingScreen({
  step,
  onNext,
  onSkip,
}: {
  step: OnboardingStep;
  onNext: () => void;
  onSkip: () => void;
}) {
  const theme = useTheme();
  const insets = useSafeAreaInsets();
  const copy = COPY[step];

  return (
    <View style={[styles.screen, { backgroundColor: theme.bg, paddingTop: insets.top + space.lg }]}>
      <View style={styles.topBar}>
        <Txt token="brand" tone="text2">
          PHONELOG
        </Txt>
        {step < 3 ? (
          <Press onPress={onSkip} accessibilityLabel="Saltar la introducción">
            <Txt token="sub" tone="text3">
              Saltar
            </Txt>
          </Press>
        ) : null}
      </View>

      <View style={styles.middle}>
        {step === 1 ? <StoryArt theme={theme} /> : null}
        {step === 2 ? <CompareArt theme={theme} /> : null}
        {step === 3 ? <PrivacyArt /> : null}
      </View>

      <View style={styles.copy}>
        <Txt token="display">{copy.title}</Txt>
        <Txt token="body" tone="text2">
          {copy.body}
        </Txt>

        {step === 3 ? (
          <View style={styles.benefits}>
            {BENEFITS.map(benefit => (
              <View key={benefit.title} style={styles.benefit}>
                <EventTile size={34} bg={theme.coralAccent.bg}>
                  <UiIcon name={benefit.icon} size={17} color={theme.coral} strokeWidth={2} />
                </EventTile>
                <Txt token="sub" tone="text2">
                  <Txt token="subStrong">{benefit.title}</Txt> {benefit.body}
                </Txt>
              </View>
            ))}
          </View>
        ) : null}
      </View>

      <View style={[styles.bottom, { paddingBottom: insets.bottom + space.xxl }]}>
        <View style={styles.dots}>
          {[1, 2, 3].map(dot => (
            <View
              key={dot}
              style={[
                styles.dot,
                {
                  backgroundColor: dot === step ? theme.coral : theme.line,
                  width: dot === step ? 20 : 6,
                },
              ]}
            />
          ))}
        </View>
        <PrimaryButton label={copy.cta} onPress={onNext} />
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  screen: {
    flex: 1,
    paddingHorizontal: space.xxl,
  },
  topBar: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  middle: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  art: {
    alignItems: 'center',
    justifyContent: 'center',
    height: 230,
    width: '100%',
  },
  phone: {
    borderRadius: radius.xl,
    padding: space.lg,
  },
  orbit: {
    position: 'absolute',
  },
  orbitTopLeft: {
    left: 18,
    top: 24,
  },
  orbitLeft: {
    left: 40,
    bottom: 36,
  },
  orbitRight: {
    right: 26,
    top: 62,
  },
  compareCards: {
    flexDirection: 'row',
    gap: space.lg,
  },
  beforeAfter: {
    borderRadius: radius.md,
    paddingHorizontal: space.xl,
    paddingVertical: space.lg,
    gap: 2,
    minWidth: 104,
  },
  afterCard: {
    marginTop: space.xxl,
  },
  compareRows: {
    marginTop: space.xxl,
    gap: space.lg,
    alignSelf: 'stretch',
    paddingHorizontal: space.md,
  },
  compareRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
  },
  compareRowBody: {
    gap: 1,
  },
  compareValues: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.sm,
  },
  copy: {
    gap: space.lg,
  },
  benefits: {
    marginTop: space.md,
    gap: space.lg,
  },
  benefit: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
  },
  bottom: {
    paddingTop: space.xxl,
    gap: space.xl,
  },
  dots: {
    flexDirection: 'row',
    gap: space.sm,
    alignItems: 'center',
  },
  dot: {
    height: 6,
    borderRadius: 3,
  },
});
