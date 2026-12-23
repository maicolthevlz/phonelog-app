import path from 'node:path';
import react from '@vitejs/plugin-react';
import { defineConfig, type Plugin } from 'vite';

/**
 * Vista previa web SOLO de desarrollo (react-native-web).
 *
 * No forma parte del APK ni del build de Android: sirve para mirar las pantallas en un
 * navegador cuando no hay emulador. En web el módulo nativo no existe, así que la app
 * degrada a modo demostración (ver `src/platform/nativeSource.ts`).
 */

const appDir = path.resolve(import.meta.dirname);
const webDir = path.join(appDir, 'web');

/**
 * `react-native-svg` publica sus dos analizadores PEG (`lib/extract/transform.js` y
 * `lib/extract/transformToRn.js`) en CommonJS dentro de su build ESM
 * (`module.exports = { parse }`). Metro lo tolera; Vite, en ESM estricto, no encuentra
 * el export `parse` y la página no llega a montar.
 *
 * Los imports son relativos (`./transform`), así que un alias por especificador no los
 * alcanza: hay que interceptarlos por importador. Se sustituyen por reimplementaciones
 * ESM equivalentes.
 */
function patchSvgTransformParsers(): Plugin {
  const replacements: Record<string, string> = {
    './transform': path.join(webDir, 'svg-transform-shim.ts'),
    './transformToRn': path.join(webDir, 'svg-transform-rn-shim.ts'),
  };
  return {
    name: 'phonelog:rn-svg-transform-cjs',
    enforce: 'pre',
    resolveId(source, importer) {
      const target = replacements[source];
      if (
        target &&
        importer?.replaceAll('\\', '/').includes('react-native-svg/lib/module/lib/extract/')
      ) {
        return target;
      }
      return null;
    },
  };
}

export default defineConfig({
  root: webDir,
  plugins: [patchSvgTransformParsers(), react()],
  resolve: {
    alias: {
      'react-native': path.join(webDir, 'rn-shim.ts'),
      // El build web de react-native-svg importa el registro de assets de Metro, que no
      // es dependencia de este proyecto y aquí no hace falta (todo el SVG es en línea).
      '@react-native/assets-registry/registry': path.join(webDir, 'assets-registry-stub.ts'),
    },
    // `.web.js` antes que `.js`: así `react-native-svg` resuelve su build web
    // (`ReactNativeSVG.web.js` → `elements.web.js`) en lugar de los componentes Fabric,
    // que importan `codegenNativeComponent` de react-native y no existen en el navegador.
    extensions: ['.web.tsx', '.web.ts', '.web.js', '.tsx', '.ts', '.jsx', '.js', '.json'],
  },
  // El pre-empaquetado de dependencias usa su propio resolutor y no aplica
  // `resolve.extensions`, así que resolvería la variante nativa de estos paquetes (los
  // componentes Fabric de react-native-svg, el spec de safe-area-context) en lugar de
  // su build web. Excluyéndolos, Vite los sirve como fuente y sí prefiere `.web.js`.
  optimizeDeps: {
    exclude: ['react-native-svg', 'react-native-safe-area-context'],
  },
  define: {
    __DEV__: 'true',
    global: 'window',
  },
  server: {
    host: '127.0.0.1',
    port: 8088,
    strictPort: true,
    fs: {
      allow: [appDir],
    },
  },
});
