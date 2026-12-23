import { SvgTransformSyntaxError, tokenize } from './svg-transform-tokens';

/**
 * Sustituto ESM de `react-native-svg/lib/module/lib/extract/transform.js`.
 *
 * Ese fichero se publica en CommonJS (`module.exports = { parse }`) dentro del build
 * ESM del paquete. Metro lo tolera; Vite, en ESM estricto, no encuentra el export y la
 * página entera deja de montar. Aquí se reimplementa el único símbolo que consume
 * `extractTransform`: el analizador de la cadena `transform` de SVG.
 *
 * Solo afecta a la vista previa web; en Android, Metro usa el fichero original.
 *
 * Contrato (deducido de `extractTransform.js`, que hace
 * `append(t[0], t[3], t[1], t[4], t[2], t[5])`): `parse` devuelve la matriz en orden de
 * fila `[a, c, e, b, d, f]`, es decir
 *
 *     | a c e |
 *     | b d f |
 *     | 0 0 1 |
 */

/** Matriz en el orden de `matrix(a,b,c,d,e,f)` de SVG. */
type Matrix = [number, number, number, number, number, number];

const IDENTITY: Matrix = [1, 0, 0, 1, 0, 0];
const DEG = Math.PI / 180;

/** Producto `m · n`. */
function multiply(m: Matrix, n: Matrix): Matrix {
  return [
    m[0] * n[0] + m[2] * n[1],
    m[1] * n[0] + m[3] * n[1],
    m[0] * n[2] + m[2] * n[3],
    m[1] * n[2] + m[3] * n[3],
    m[0] * n[4] + m[2] * n[5] + m[4],
    m[1] * n[4] + m[3] * n[5] + m[5],
  ];
}

function rotationMatrix(angleDeg: number): Matrix {
  const cos = Math.cos(angleDeg * DEG);
  const sin = Math.sin(angleDeg * DEG);
  return [cos, sin, -sin, cos, 0, 0];
}

export { SvgTransformSyntaxError as SyntaxError };

export function parse(source: string): Matrix {
  let result: Matrix = IDENTITY;

  for (const { name, args, raw } of tokenize(source)) {
    let step: Matrix;
    switch (name) {
      case 'translate':
        step = [1, 0, 0, 1, args[0] ?? 0, args[1] ?? 0];
        break;
      case 'scale': {
        const sx = args[0] ?? 1;
        step = [sx, 0, 0, args[1] ?? sx, 0, 0];
        break;
      }
      case 'rotate': {
        const angle = rotationMatrix(args[0] ?? 0);
        if (args.length >= 3) {
          // Rotación alrededor de (cx, cy): T(c) · R · T(−c).
          const cx = args[1]!;
          const cy = args[2]!;
          step = multiply(multiply([1, 0, 0, 1, cx, cy], angle), [1, 0, 0, 1, -cx, -cy]);
        } else {
          step = angle;
        }
        break;
      }
      case 'skewx':
        step = [1, 0, Math.tan((args[0] ?? 0) * DEG), 1, 0, 0];
        break;
      case 'skewy':
        step = [1, Math.tan((args[0] ?? 0) * DEG), 0, 1, 0, 0];
        break;
      case 'matrix':
        if (args.length !== 6) {
          throw new SvgTransformSyntaxError(
            `matrix() espera 6 argumentos, recibió ${args.length} en «${raw}»`,
          );
        }
        step = args as Matrix;
        break;
      default:
        throw new SvgTransformSyntaxError(`transformación desconocida: «${raw}»`);
    }

    result = multiply(result, step);
  }

  return [result[0], result[2], result[4], result[1], result[3], result[5]];
}

export default { parse, SyntaxError: SvgTransformSyntaxError };
