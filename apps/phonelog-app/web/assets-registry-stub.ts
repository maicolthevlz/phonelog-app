/**
 * Stub de `@react-native/assets-registry/registry` para la vista previa web.
 *
 * El build web de `react-native-svg` importa el registro de assets para poder resolver
 * `require('./algo.png')` dentro de un `<Image>` SVG. Ese paquete no está instalado (no
 * es dependencia declarada de este proyecto) y aquí no hace falta: todas las marcas e
 * iconos son SVG en línea, nunca assets numéricos.
 *
 * Solo afecta al navegador. En Android, Metro resuelve `resolveAssetUri.js` (la variante
 * nativa), que no pasa por el registro.
 */

export interface PackagerAsset {
  httpServerLocation: string;
  name: string;
  type: string;
  width?: number;
  height?: number;
  scales: number[];
}

export function getAssetByID(_assetId: number): PackagerAsset | undefined {
  return undefined;
}

export function registerAsset(_asset: PackagerAsset): number {
  return 0;
}

export default { getAssetByID, registerAsset };
