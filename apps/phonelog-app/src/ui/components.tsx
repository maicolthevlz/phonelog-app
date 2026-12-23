import type { ReactNode } from 'react';
import {
  Animated,
  Pressable,
  StyleSheet,
  Text,
  TextInput,
  View,
  type StyleProp,
  type TextStyle,
  type ViewStyle,
} from 'react-native';
import { AppIcon, EventTile } from './icons/AppIcon';
import { UiIcon, type UiIconName } from './icons/UiIcon';
import { useEnter } from './motion';
import { radius, space, type, useTheme, type Accent, type Theme, type TypeToken } from './theme';

/**
 * Primitivas de la identidad crema/coral.
 *
 * Ninguna pantalla escribe un color o un radio literal: todo sale de `useTheme()` y de
 * los tokens. Es lo que permite que la misma pantalla sirva en claro y en oscuro.
 */

// ── Texto ────────────────────────────────────────────────────────────────────

export type Tone = 'text' | 'text2' | 'text3' | 'coral' | 'onCoral' | 'green' | 'blue';

function toneColor(tone: Tone, theme: Theme): string {
  switch (tone) {
    case 'text2':
      return theme.text2;
    case 'text3':
      return theme.text3;
    case 'coral':
      return theme.coralText;
    case 'onCoral':
      return theme.onCoral;
    case 'green':
      return theme.green.fg;
    case 'blue':
      return theme.blue.fg;
    case 'text':
    default:
      return theme.text;
  }
}

export function Txt({
  token = 'body',
  tone = 'text',
  children,
  style,
  numberOfLines,
  heading = false,
}: {
  token?: TypeToken;
  tone?: Tone;
  children: ReactNode;
  style?: StyleProp<TextStyle>;
  numberOfLines?: number;
  /** TalkBack permite saltar de encabezado en encabezado. */
  heading?: boolean;
}) {
  const theme = useTheme();
  return (
    <Text
      style={[type[token], { color: toneColor(tone, theme) }, style]}
      numberOfLines={numberOfLines}
      accessibilityRole={heading ? 'header' : undefined}
    >
      {children}
    </Text>
  );
}

// ── Pulsable ─────────────────────────────────────────────────────────────────

/**
 * Pulsable con respuesta táctil sobria: baja la opacidad, sin rebotes.
 *
 * Sin `onPress` **no** se renderiza un `Pressable` desactivado, sino una `View`: en
 * react-native-web un pulsable desactivado anula los eventos de puntero de todo su
 * subárbol, y eso dejaba muerto cualquier control interactivo dentro de la fila (así
 * se quedó sin funcionar el interruptor de modo oscuro de Ajustes).
 */
export function Press({
  onPress,
  children,
  style,
  disabled,
  accessibilityLabel,
  accessibilityRole = 'button',
  selected,
}: {
  onPress?: () => void;
  children: ReactNode;
  style?: StyleProp<ViewStyle>;
  disabled?: boolean;
  accessibilityLabel?: string;
  accessibilityRole?: 'button' | 'tab' | 'link' | 'checkbox';
  /** Para TalkBack: qué opción está elegida. */
  selected?: boolean;
}) {
  if (!onPress) {
    return <View style={style}>{children}</View>;
  }
  return (
    <Pressable
      onPress={onPress}
      disabled={disabled}
      accessibilityRole={accessibilityRole}
      accessibilityLabel={accessibilityLabel}
      accessibilityState={
        accessibilityRole === 'checkbox' ? { checked: selected ?? false, disabled } : { selected, disabled }
      }
      hitSlop={6}
      style={({ pressed }) => [style, pressed && !disabled ? styles.pressed : null]}
    >
      {children}
    </Pressable>
  );
}

/** Entrada escalonada de una fila. */
export function Appear({
  index = 0,
  children,
  style,
}: {
  index?: number;
  children: ReactNode;
  style?: StyleProp<ViewStyle>;
}) {
  const progress = useEnter(Math.min(index, 8) * 40);
  return (
    <Animated.View
      style={[
        style,
        {
          opacity: progress,
          transform: [
            { translateY: progress.interpolate({ inputRange: [0, 1], outputRange: [8, 0] }) },
          ],
        },
      ]}
    >
      {children}
    </Animated.View>
  );
}

// ── Superficies ──────────────────────────────────────────────────────────────

/** Sombra apenas perceptible: la identidad pide volumen, no contorno. */
export function cardShadow(theme: Theme): ViewStyle {
  return {
    shadowColor: theme.shadow,
    shadowOpacity: theme.mode === 'dark' ? 0.4 : 0.1,
    shadowRadius: 10,
    shadowOffset: { width: 0, height: 3 },
    elevation: 2,
  };
}

export function Card({
  children,
  style,
  padded = true,
}: {
  children: ReactNode;
  style?: StyleProp<ViewStyle>;
  padded?: boolean;
}) {
  const theme = useTheme();
  return (
    <View
      style={[
        {
          backgroundColor: theme.surface,
          borderRadius: radius.lg,
          padding: padded ? space.xl : 0,
        },
        cardShadow(theme),
        style,
      ]}
    >
      {children}
    </View>
  );
}

// ── Botones ──────────────────────────────────────────────────────────────────

export interface ButtonProps {
  label: string;
  /** Sin acción el botón se ve apagado. */
  onPress?: () => void;
  icon?: UiIconName;
  style?: StyleProp<ViewStyle>;
}

export function PrimaryButton({
  label,
  onPress,
  icon,
  style,
}: ButtonProps) {
  const theme = useTheme();
  return (
    <Press onPress={onPress} accessibilityLabel={label} style={style}>
      <View style={[styles.primary, { backgroundColor: theme.coral }, onPress ? null : styles.inert]}>
        {icon ? <UiIcon name={icon} size={19} color={theme.onCoral} strokeWidth={2.2} /> : null}
        <Txt token="h2" tone="onCoral" style={styles.buttonText}>
          {label}
        </Txt>
      </View>
    </Press>
  );
}

/** Acción secundaria: la pantalla tiene un solo botón coral, o ninguno destaca. */
export function QuietButton({ label, onPress, icon, style, danger = false }: ButtonProps & { danger?: boolean }) {
  const theme = useTheme();
  const color = danger ? theme.coralText : theme.text;
  return (
    <Press onPress={onPress} accessibilityLabel={label} style={style}>
      <View style={[styles.quiet, { backgroundColor: theme.inset }, onPress ? null : styles.inert]}>
        {icon ? <UiIcon name={icon} size={17} color={color} strokeWidth={2} /> : null}
        <Txt token="bodyStrong" tone={danger ? 'coral' : 'text'} style={styles.buttonText}>
          {label}
        </Txt>
      </View>
    </Press>
  );
}

/** Título de sección con una línea opcional que explica qué hay debajo. */
export function SectionTitle({ title, caption }: { title: string; caption?: string }) {
  return (
    <View style={styles.sectionTitle}>
      <Txt token="h2">{title}</Txt>
      {caption ? (
        <Txt token="note" tone="text2">
          {caption}
        </Txt>
      ) : null}
    </View>
  );
}

// ── Chips ────────────────────────────────────────────────────────────────────

export function ChipRow<T extends string>({
  options,
  value,
  onChange,
  style,
}: {
  options: readonly T[];
  value: T;
  onChange: (next: T) => void;
  style?: StyleProp<ViewStyle>;
}) {
  const theme = useTheme();
  return (
    <View style={[styles.chipRow, style]}>
      {options.map(option => {
        const active = option === value;
        return (
          <Press key={option} onPress={() => onChange(option)} accessibilityLabel={option} selected={active}>
            <View
              style={[
                styles.chip,
                {
                  backgroundColor: active ? theme.coral : theme.inset,
                },
              ]}
            >
              <Text
                style={[
                  type.subStrong,
                  { color: active ? theme.onCoral : theme.text2 },
                ]}
              >
                {option}
              </Text>
            </View>
          </Press>
        );
      })}
    </View>
  );
}

// ── Buscador ─────────────────────────────────────────────────────────────────

/**
 * react-native-web pinta un contorno azul de foco que no pertenece a la identidad.
 * `outlineStyle` solo existe en react-native-web, no en los tipos de React Native.
 */
const noFocusRing = { outlineStyle: 'none' } as unknown as TextStyle;

export function SearchField({
  value,
  onChange,
  placeholder,
}: {
  value: string;
  onChange: (next: string) => void;
  placeholder: string;
}) {
  const theme = useTheme();
  return (
    <View style={[styles.search, { backgroundColor: theme.inset }]}>
      <UiIcon name="search" size={17} color={theme.text3} strokeWidth={2} />
      <TextInput
        value={value}
        onChangeText={onChange}
        placeholder={placeholder}
        placeholderTextColor={theme.text3}
        style={[type.body, styles.searchInput, noFocusRing, { color: theme.text }]}
        returnKeyType="search"
        accessibilityLabel={placeholder}
      />
    </View>
  );
}

// ── Cabecera de pantalla ─────────────────────────────────────────────────────

export function ScreenHeader({
  title,
  subtitle,
  onBack,
  right,
}: {
  title: string;
  subtitle?: string;
  onBack?: () => void;
  right?: ReactNode;
}) {
  const theme = useTheme();
  return (
    <View style={styles.screenHeader}>
      <View style={styles.screenHeaderTop}>
        {onBack ? (
          <Press onPress={onBack} accessibilityLabel="Volver" style={styles.backButton}>
            <UiIcon name="arrowLeft" size={21} color={theme.text} strokeWidth={2} />
          </Press>
        ) : null}
        <Txt token="h1" style={styles.screenHeaderTitle} heading>
          {title}
        </Txt>
        {right}
      </View>
      {subtitle ? (
        <Txt token="sub" tone="text2" style={onBack ? styles.screenHeaderSub : undefined}>
          {subtitle}
        </Txt>
      ) : null}
    </View>
  );
}

// ── Fila con icono, textos y chevrón ─────────────────────────────────────────

export interface RowProps {
  packageName?: string | null;
  /** Alternativa al icono de app: glifo de interfaz sobre pastilla de color. */
  glyph?: { name: UiIconName; accent: Accent };
  title: string;
  subtitle?: ReactNode;
  meta?: string;
  onPress?: () => void;
  trailing?: ReactNode;
}

export function IconRow({ packageName, glyph, title, subtitle, meta, onPress, trailing }: RowProps) {
  const theme = useTheme();
  return (
    // Sin etiqueta propia: TalkBack lee todo el texto de la fila, no solo el título.
    <Press onPress={onPress}>
      <View style={styles.row}>
        {glyph ? (
          <EventTile size={36} bg={glyph.accent.bg}>
            <UiIcon name={glyph.name} size={18} color={glyph.accent.fg} strokeWidth={2} />
          </EventTile>
        ) : (
          <AppIcon packageName={packageName ?? null} label={title} size={36} />
        )}
        <View style={styles.rowBody}>
          <Txt token="rowTitle" numberOfLines={1}>
            {title}
          </Txt>
          {subtitle ? <View style={styles.rowSub}>{subtitle}</View> : null}
          {meta ? (
            <Txt token="note" tone="text3" numberOfLines={1}>
              {meta}
            </Txt>
          ) : null}
        </View>
        {trailing}
        {onPress ? <UiIcon name="chevronRight" size={18} color={theme.text3} strokeWidth={2} /> : null}
      </View>
    </Press>
  );
}

// ── Estado vacío ─────────────────────────────────────────────────────────────

export function EmptyState({ message }: { message: string }) {
  return (
    <View style={styles.empty}>
      <Txt token="sub" tone="text3" style={styles.emptyText}>
        {message}
      </Txt>
    </View>
  );
}

// ── Aviso de datos sintéticos ────────────────────────────────────────────────

/**
 * El brief es explícito: los datos de demostración deben ir marcados y nunca
 * presentarse como lecturas reales del dispositivo.
 */
export function DemoBadge() {
  const theme = useTheme();
  return (
    <View style={[styles.demoBadge, { backgroundColor: theme.coralSoft }]}>
      <Txt token="note" tone="coral">
        Datos de demostración
      </Txt>
    </View>
  );
}

const styles = StyleSheet.create({
  pressed: {
    opacity: 0.6,
  },
  primary: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: space.md,
    minHeight: 54,
    borderRadius: radius.lg,
    paddingHorizontal: space.xxl,
    paddingVertical: space.lg,
  },
  quiet: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: space.md,
    minHeight: 46,
    borderRadius: radius.md,
    paddingHorizontal: space.xl,
    paddingVertical: space.md,
  },
  buttonText: {
    flexShrink: 1,
    textAlign: 'center',
  },
  inert: {
    opacity: 0.45,
  },
  // Se reparten en varias líneas: una opción cortada por el borde no parece una opción.
  sectionTitle: {
    marginTop: space.lg,
    gap: 2,
  },
  chipRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: space.md,
  },
  chip: {
    minHeight: 36,
    paddingVertical: space.sm,
    paddingHorizontal: space.lg,
    borderRadius: radius.pill,
    alignItems: 'center',
    justifyContent: 'center',
  },
  search: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.md,
    minHeight: 44,
    borderRadius: radius.pill,
    paddingHorizontal: space.xl,
  },
  searchInput: {
    flex: 1,
    minHeight: 48,
    padding: 0,
  },
  screenHeader: {
    gap: space.xs,
  },
  screenHeaderTop: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
  },
  screenHeaderTitle: {
    flex: 1,
  },
  screenHeaderSub: {
    // Alinea el subtítulo con el título cuando hay flecha de volver.
    marginLeft: 21 + space.lg - space.xs,
  },
  // Zona de toque de 48 sin mover el título: lo que crece por dentro se resta por fuera.
  backButton: {
    padding: 8,
    margin: -8,
    marginLeft: -space.xs - 8,
  },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.lg,
    paddingVertical: space.lg,
  },
  rowBody: {
    flex: 1,
    gap: 1,
  },
  rowSub: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: space.xs,
    flexWrap: 'wrap',
  },
  empty: {
    paddingVertical: 40,
    alignItems: 'center',
  },
  emptyText: {
    textAlign: 'center',
  },
  demoBadge: {
    alignSelf: 'flex-start',
    paddingHorizontal: space.lg,
    paddingVertical: space.xs,
    borderRadius: radius.pill,
  },
});
