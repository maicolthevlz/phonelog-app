import { Image, StyleSheet, Text, View } from 'react-native';
import { radius, useTheme, type Theme } from '../theme';
import { forgetIcon, useIconUri } from './iconStore';
import {
  FallbackTile,
  GooglePlayMark,
  InstagramMark,
  MapsMark,
  NotionMark,
  SpotifyMark,
  TelegramMark,
  TikTokMark,
  WhatsAppMark,
  YouTubeMark,
  type MarkProps,
} from './brands';

/**
 * Icono de una aplicación a partir de su nombre de paquete.
 *
 * Orden de preferencia:
 *  1. El icono real que dibuja Android (`iconStore`), si la app está instalada.
 *  2. La marca vectorial de `brands.tsx`, si el paquete es conocido.
 *  3. Reserva: inicial del nombre sobre baldosa neutra.
 */

type Mark = (props: MarkProps) => React.ReactElement;

/**
 * Paquetes conocidos. Las claves son las que usa el escenario de demostración
 * (`src/platform/fixtures.ts`) más los alias reales de cada marca, para que al conectar
 * el colector Android los paquetes verdaderos también encuentren su icono.
 */
const MARKS: Record<string, Mark> = {
  'com.spotify.music': SpotifyMark,

  'com.tiktok.app': TikTokMark,
  'com.zhiliaoapp.musically': TikTokMark,
  'com.ss.android.ugc.trill': TikTokMark,

  'com.instagram.android': InstagramMark,

  'com.notion.app': NotionMark,
  'notion.id': NotionMark,

  'com.telegram.messenger': TelegramMark,
  'org.telegram.messenger': TelegramMark,

  'com.whatsapp': WhatsAppMark,

  'com.google.maps': MapsMark,
  'com.google.android.apps.maps': MapsMark,

  'com.android.vending': GooglePlayMark,
  'com.google.play': GooglePlayMark,

  'com.google.youtube': YouTubeMark,
  'com.google.android.youtube': YouTubeMark,
};

function resolveMark(packageName: string | null | undefined): Mark | null {
  return packageName ? MARKS[packageName] ?? null : null;
}

/** Baldosa de reserva: color estable derivado del paquete, nunca aleatorio. */
function fallbackTone(packageName: string, theme: Theme): string {
  const tones = [theme.grey.bg, theme.blue.bg, theme.green.bg, theme.coralAccent.bg];
  let hash = 0;
  for (let i = 0; i < packageName.length; i += 1) {
    hash = (hash * 31 + packageName.charCodeAt(i)) >>> 0;
  }
  return tones[hash % tones.length]!;
}

export interface AppIconProps {
  packageName: string | null;
  /** Nombre visible, usado solo por la reserva. */
  label?: string;
  size?: number;
}

export function AppIcon({ packageName, label, size = 36 }: AppIconProps) {
  const theme = useTheme();
  const iconUri = useIconUri(packageName);

  // El icono es decorativo: el nombre de la app ya está escrito al lado.
  if (iconUri && packageName) {
    return (
      <Image
        source={{ uri: iconUri }}
        style={{ width: size, height: size }}
        fadeDuration={0}
        onError={() => forgetIcon(packageName)}
        accessibilityIgnoresInvertColors
      />
    );
  }

  const Mark = resolveMark(packageName);
  if (Mark) {
    return <Mark size={size} />;
  }

  const initial = (label ?? packageName ?? '?').trim().charAt(0).toUpperCase() || '?';
  return (
    <View
      style={{ width: size, height: size }}
      importantForAccessibility="no-hide-descendants"
      accessibilityElementsHidden
    >
      <FallbackTile size={size} bg={fallbackTone(packageName ?? initial, theme)} />
      <View style={[StyleSheet.absoluteFill, styles.center]}>
        <Text
          allowFontScaling={false}
          style={{
            color: theme.text2,
            fontSize: size * 0.42,
            lineHeight: size * 0.5,
            fontWeight: '600',
          }}
        >
          {initial}
        </Text>
      </View>
    </View>
  );
}

/**
 * Baldosa de icono para sucesos que no son de una app (espacio del dispositivo, uso…).
 * Mantiene el mismo tamaño y radio que `AppIcon` para que las filas queden alineadas.
 */
export function EventTile({
  size = 36,
  bg,
  children,
}: {
  size?: number;
  bg: string;
  children: React.ReactNode;
}) {
  return (
    <View
      style={[
        styles.center,
        { width: size, height: size, borderRadius: radius.sm, backgroundColor: bg },
      ]}
    >
      {children}
    </View>
  );
}

const styles = StyleSheet.create({
  center: {
    alignItems: 'center',
    justifyContent: 'center',
  },
});
