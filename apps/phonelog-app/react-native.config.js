/**
 * Enlaza los recursos estáticos declarados en el proyecto.
 *
 * `assets/fonts` es la fuente de verdad de las tipografías. En Android se copian con
 * `npm run sync:fonts` (nombre de fichero en minúsculas, que es como resuelve
 * `fontFamily` en esta plataforma); en iOS se añaden al target con Xcode.
 */
module.exports = {
  assets: ['./assets/fonts'],
};
