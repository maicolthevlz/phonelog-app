import Svg, {
  Circle,
  ClipPath,
  Defs,
  G,
  LinearGradient,
  Path,
  Rect,
  Stop,
} from 'react-native-svg';

/**
 * Marcas reales de aplicaciones, dibujadas como SVG vectorial.
 *
 * Por qué vectorial y no mapas de bits: el APK no puede redistribuir los PNG oficiales de
 * cada marca, y las URL remotas están prohibidas (la app es local-first y sin red). Cada
 * marca se reconstruye aquí con su geometría y su color oficiales, que es lo que la hace
 * reconocible.
 *
 * En Android con integración nativa, `AppIcon` prefiere el icono real que entrega
 * `PackageManager`; estas marcas son el recurso del prototipo y del preview web.
 *
 * Cada marca se dibuja en un lienzo de 40×40 e incluye su propio fondo, porque en varias
 * de ellas (Instagram, TikTok) el fondo *es* la identidad.
 */

export interface MarkProps {
  size?: number;
}

/** Radio de la baldosa, proporcional al tamaño (iOS/Android usan ~22% del lado). */
const TILE_R = 9.5;

/** Baldosa clara para marcas cuyo logotipo es un glifo sobre blanco. */
function Tile({ fill = '#FFFFFF', stroke }: { fill?: string; stroke?: string }) {
  return (
    <Rect
      x={0}
      y={0}
      width={40}
      height={40}
      rx={TILE_R}
      fill={fill}
      stroke={stroke}
      strokeWidth={stroke ? 1 : 0}
    />
  );
}

function Canvas({ size = 36, children }: { size?: number; children: React.ReactNode }) {
  return (
    <Svg width={size} height={size} viewBox="0 0 40 40">
      {children}
    </Svg>
  );
}

/** Instagram: baldosa con el degradado característico y la cámara en trazo blanco. */
export function InstagramMark({ size }: MarkProps) {
  return (
    <Canvas size={size}>
      <Defs>
        <LinearGradient id="ig" x1="0" y1="40" x2="34" y2="2">
          <Stop offset="0" stopColor="#FEDA75" />
          <Stop offset="0.25" stopColor="#FA7E1E" />
          <Stop offset="0.5" stopColor="#D62976" />
          <Stop offset="0.75" stopColor="#962FBF" />
          <Stop offset="1" stopColor="#4F5BD5" />
        </LinearGradient>
      </Defs>
      <Rect x={0} y={0} width={40} height={40} rx={TILE_R} fill="url(#ig)" />
      <Rect
        x={10}
        y={10}
        width={20}
        height={20}
        rx={6}
        fill="none"
        stroke="#FFFFFF"
        strokeWidth={2.4}
      />
      <Circle cx={20} cy={20} r={5} fill="none" stroke="#FFFFFF" strokeWidth={2.4} />
      <Circle cx={26.6} cy={13.4} r={1.7} fill="#FFFFFF" />
    </Canvas>
  );
}

/** Spotify: círculo verde con las tres ondas negras. */
export function SpotifyMark({ size }: MarkProps) {
  return (
    <Canvas size={size}>
      <Tile />
      <Circle cx={20} cy={20} r={14} fill="#1DB954" />
      <G stroke="#000000" strokeLinecap="round" fill="none">
        <Path d="M11.8 15.4c5.3-1.8 11.2-1.3 16 1.3" strokeWidth={2.7} />
        <Path d="M13.4 20.3c4.3-1.4 9-1 12.9 1.1" strokeWidth={2.2} />
        <Path d="M14.9 24.7c3.3-1.1 6.9-.8 9.9.9" strokeWidth={1.8} />
      </G>
    </Canvas>
  );
}

/** YouTube: el distintivo rojo con el triángulo blanco. */
export function YouTubeMark({ size }: MarkProps) {
  return (
    <Canvas size={size}>
      <Tile />
      <Rect x={4.5} y={11} width={31} height={18} rx={5.6} fill="#FF0000" />
      <Path d="M17.4 15.6 25.8 20l-8.4 4.4z" fill="#FFFFFF" />
    </Canvas>
  );
}

/**
 * TikTok: baldosa negra con la nota desdoblada en cian y rojo.
 * El desplazamiento de las tres copias es lo que hace reconocible la marca.
 */
export function TikTokMark({ size }: MarkProps) {
  const note =
    'M21.6 7.5h4.2c.35 2.75 1.9 5.1 4.2 6.15.75.35 1.55.55 2.4.62v4.3c-2.45-.1-4.75-.95-6.65-2.4v7.98c0 4.6-3.75 8.35-8.35 8.35S9.05 28.75 9.05 24.15 12.8 15.8 17.4 15.8c.42 0 .83.03 1.23.09v4.4c-.4-.1-.8-.15-1.23-.15-2.25 0-4.05 1.82-4.05 4.05s1.8 4.05 4.05 4.05 4.2-1.82 4.2-4.05V7.5z';
  return (
    <Canvas size={size}>
      <Rect x={0} y={0} width={40} height={40} rx={TILE_R} fill="#010101" />
      <Path d={note} fill="#25F4EE" transform="translate(-1.6,-1.4)" />
      <Path d={note} fill="#FE2C55" transform="translate(1.6,1.4)" />
      <Path d={note} fill="#FFFFFF" />
    </Canvas>
  );
}

/** Telegram: círculo azul con el avión de papel. */
export function TelegramMark({ size }: MarkProps) {
  return (
    <Canvas size={size}>
      <Tile />
      <Defs>
        <LinearGradient id="tg" x1="20" y1="6" x2="20" y2="34">
          <Stop offset="0" stopColor="#2AABEE" />
          <Stop offset="1" stopColor="#229ED9" />
        </LinearGradient>
      </Defs>
      <Circle cx={20} cy={20} r={14} fill="url(#tg)" />
      <Path
        d="M13.1 19.7 27 14.4c.64-.23 1.2.16 1 1.11l-2.37 11.2c-.16.77-.62.96-1.26.6l-3.47-2.56-1.67 1.61c-.19.19-.35.35-.71.35l.25-3.57 6.5-5.88c.28-.25-.06-.39-.44-.14l-8.04 5.06-3.46-1.08c-.75-.24-.77-.75.17-1.11z"
        fill="#FFFFFF"
      />
    </Canvas>
  );
}

/** Notion: baldosa blanca con filete y la N. */
export function NotionMark({ size }: MarkProps) {
  return (
    <Canvas size={size}>
      <Tile fill="#FFFFFF" stroke="rgba(17,20,24,0.18)" />
      <Path
        d="M13 28.5V11.5h4.3l7.1 10.6V11.5h3.4v17h-4.2l-7.2-10.7v10.7z"
        fill="#111418"
      />
    </Canvas>
  );
}

/** Google Play: el triángulo de cuatro colores. */
export function GooglePlayMark({ size }: MarkProps) {
  return (
    <Canvas size={size}>
      <Tile />
      <Path d="M11 6 18.5 20 11 34z" fill="#00A0FF" />
      <Path d="M11 6 26.1 16.1 18.5 20z" fill="#00E676" />
      <Path d="M26.1 16.1 32 20l-5.9 3.9L18.5 20z" fill="#FFCE00" />
      <Path d="M11 34l15.1-10.1L18.5 20z" fill="#FF3A44" />
    </Canvas>
  );
}

/** WhatsApp: círculo verde con el auricular. */
export function WhatsAppMark({ size }: MarkProps) {
  return (
    <Canvas size={size}>
      <Tile />
      <Circle cx={20} cy={20} r={14} fill="#25D366" />
      <Path
        d="M25.9 22.6c-.3-.16-1.85-.9-2.14-1s-.5-.16-.7.15-.8 1-.98 1.22-.36.23-.67.08a8.6 8.6 0 0 1-2.5-1.55 9.4 9.4 0 0 1-1.74-2.15c-.18-.31 0-.48.14-.63s.3-.36.46-.54a2 2 0 0 0 .3-.5.57.57 0 0 0 0-.55c-.08-.15-.7-1.68-.95-2.3s-.5-.52-.7-.53h-.6a1.15 1.15 0 0 0-.83.39 3.5 3.5 0 0 0-1.08 2.6 6.05 6.05 0 0 0 1.28 3.22c.15.2 2.2 3.37 5.34 4.72a17 17 0 0 0 1.78.66 4.3 4.3 0 0 0 1.97.12 3.2 3.2 0 0 0 2.1-1.48 2.6 2.6 0 0 0 .18-1.48c-.07-.13-.27-.2-.57-.35z"
        fill="#FFFFFF"
      />
      <Path
        d="M20 10.8a9.1 9.1 0 0 0-7.77 13.84l-1.18 4.3 4.42-1.16A9.1 9.1 0 1 0 20 10.8zm0 1.9a7.2 7.2 0 1 1-3.73 13.37l-.27-.16-2.62.69.7-2.55-.18-.28A7.2 7.2 0 0 1 20 12.7z"
        fill="#FFFFFF"
      />
    </Canvas>
  );
}

/**
 * Google Maps: el pin rojo sobre el lienzo del mapa.
 *
 * Las bandas de color van recortadas dentro de la baldosa (`ClipPath`); sin recorte se
 * salen del radio y la marca deja de leerse como un icono de aplicación.
 */
export function MapsMark({ size }: MarkProps) {
  return (
    <Canvas size={size}>
      <Defs>
        <ClipPath id="maps-tile">
          <Rect x={0} y={0} width={40} height={40} rx={TILE_R} />
        </ClipPath>
      </Defs>
      <G clipPath="url(#maps-tile)">
        <Rect x={0} y={0} width={40} height={40} fill="#F1F3F4" />
        {/* Vías y zona verde, como el fondo del mapa. */}
        <Path d="M0 27h40v13H0z" fill="#CFE8CF" />
        <Path d="M26 0h5v40h-5z" fill="#FFFFFF" />
        <Path d="M0 18h40v4H0z" fill="#FFFFFF" />
        <Path d="M0 30 40 12v4L0 34z" fill="#FDD663" />
      </G>
      <Path
        d="M20 6.5a8 8 0 0 0-8 8c0 6 8 15 8 15s8-9 8-15a8 8 0 0 0-8-8z"
        fill="#EA4335"
      />
      <Circle cx={20} cy={14.4} r={3} fill="#FFFFFF" />
    </Canvas>
  );
}

/**
 * Reserva: solo la baldosa neutra. La inicial la superpone `AppIcon` con `Text` de RN,
 * porque la familia tipográfica de la app no se resuelve igual dentro de `react-native-svg`
 * en las tres plataformas.
 */
export function FallbackTile({ size = 36, bg }: MarkProps & { bg: string }) {
  return (
    <Canvas size={size}>
      <Rect x={0} y={0} width={40} height={40} rx={TILE_R} fill={bg} />
    </Canvas>
  );
}
