/**
 * Tokenizador compartido por los dos sustitutos del analizador de `transform` de
 * react-native-svg (ver `svg-transform-shim.ts` y `svg-transform-rn-shim.ts`).
 *
 * Existe solo para la vista previa web: el paquete publica esos dos analizadores
 * (generados con PEG) en CommonJS dentro de su build ESM, y Vite no puede importarlos.
 */

export interface TransformCommand {
  /** Nombre en minúsculas: `translate`, `scale`, `rotate`, `skewx`, `skewy`, `matrix`. */
  name: string;
  args: number[];
  /** Texto original, para los mensajes de error. */
  raw: string;
}

export class SvgTransformSyntaxError extends Error {}

const COMMAND = /([a-zA-Z]+)\s*\(([^)]*)\)/g;

/** Trocea `translate(4 2) rotate(45)` en comandos con sus argumentos numéricos. */
export function tokenize(source: string): TransformCommand[] {
  const commands: TransformCommand[] = [];

  COMMAND.lastIndex = 0;
  let match: RegExpExecArray | null = COMMAND.exec(source);
  while (match !== null) {
    const args = match[2]!
      .split(/[\s,]+/)
      .filter(part => part.length > 0)
      .map(Number);

    if (args.some(Number.isNaN)) {
      throw new SvgTransformSyntaxError(`argumento no numérico en «${match[0]}»`);
    }

    commands.push({ name: match[1]!.toLowerCase(), args, raw: match[0]! });
    match = COMMAND.exec(source);
  }

  if (commands.length === 0 && source.trim().length > 0) {
    throw new SvgTransformSyntaxError(`no se pudo interpretar la transformación «${source}»`);
  }

  return commands;
}
