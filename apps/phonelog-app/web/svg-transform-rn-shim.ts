import { SvgTransformSyntaxError, tokenize } from './svg-transform-tokens';

/**
 * Sustituto ESM de `react-native-svg/lib/module/lib/extract/transformToRn.js`, que
 * tiene el mismo problema de empaquetado que `transform.js` (CommonJS dentro del build
 * ESM). Ver `svg-transform-shim.ts`.
 *
 * Convierte la cadena `transform` de SVG al array de estilo de React Native. Solo lo usa
 * `extractTransformSvgView`, es decir, cuando se pasa `transform` como **cadena** al
 * elemento raíz `<Svg>`.
 */

export type RnTransform =
  | { translateX: number }
  | { translateY: number }
  | { scaleX: number }
  | { scaleY: number }
  | { rotate: string }
  | { skewX: string }
  | { skewY: string };

export { SvgTransformSyntaxError as SyntaxError };

export function parse(source: string): RnTransform[] {
  const out: RnTransform[] = [];

  for (const { name, args, raw } of tokenize(source)) {
    switch (name) {
      case 'translate':
        out.push({ translateX: args[0] ?? 0 });
        out.push({ translateY: args[1] ?? 0 });
        break;
      case 'scale': {
        const sx = args[0] ?? 1;
        out.push({ scaleX: sx });
        out.push({ scaleY: args[1] ?? sx });
        break;
      }
      case 'rotate':
        // El giro alrededor de un punto no tiene equivalente directo en el array de RN;
        // se emite el ángulo y se ignora el centro, que es como se comporta `rotate`
        // cuando el elemento ya está colocado por `origin`.
        out.push({ rotate: `${args[0] ?? 0}deg` });
        break;
      case 'skewx':
        out.push({ skewX: `${args[0] ?? 0}deg` });
        break;
      case 'skewy':
        out.push({ skewY: `${args[0] ?? 0}deg` });
        break;
      default:
        throw new SvgTransformSyntaxError(
          `«${raw}» no tiene equivalente en el transform de React Native`,
        );
    }
  }

  return out;
}

export default { parse, SyntaxError: SvgTransformSyntaxError };
