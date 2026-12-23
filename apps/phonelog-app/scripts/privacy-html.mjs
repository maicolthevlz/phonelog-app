/**
 * Genera la política de privacidad que se publica en la web, con el mismo texto que la app.
 *
 *   node scripts/privacy-html.mjs --desarrollador "Nombre o empresa" --contacto "correo@ejemplo.com"
 *
 * Google Play exige ambos datos. Sin ellos se genera un borrador con los huecos señalados.
 */
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const arg = name => {
  const index = process.argv.indexOf(`--${name}`);
  return index > 0 ? process.argv[index + 1] : undefined;
};
const escape = text =>
  text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const path = relative => fileURLToPath(new URL(relative, import.meta.url));

const policy = JSON.parse(readFileSync(path('../src/ui/privacyPolicy.json'), 'utf8'));
const developer = arg('desarrollador');
const contact = arg('contacto');
const missing = text => `<mark>PENDIENTE: ${text}</mark>`;

const sections = policy.sections
  .map(
    section =>
      `<h2>${escape(section.title)}</h2>\n${section.paragraphs.map(text => `<p>${escape(text)}</p>`).join('\n')}`,
  )
  .join('\n');

const html = `<!DOCTYPE html>
<html lang="es">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${escape(policy.title)}</title>
<style>
body{font:17px/1.6 system-ui,sans-serif;max-width:42rem;margin:0 auto;padding:2rem 1.25rem;color:#111418;background:#f8f5f0}
h1{font-size:1.8rem;line-height:1.2}h2{font-size:1.15rem;margin-top:2rem}p{margin:.6rem 0}mark{background:#ffd9d5}
</style>
</head>
<body>
<h1>${escape(policy.title)}</h1>
<p>Última actualización: ${escape(policy.updated)}</p>
<p>${escape(policy.summary)}</p>
${sections}
<h2>Responsable y contacto</h2>
<p>Responsable: ${developer ? escape(developer) : missing('nombre o empresa, igual que en Google Play')}</p>
<p>Contacto de privacidad: ${contact ? escape(contact) : missing('correo de contacto')}</p>
</body>
</html>
`;
const out = path('../../../docs/release/politica-de-privacidad.html');
writeFileSync(out, html);
console.log(`${developer && contact ? '✓ lista para publicar' : '! borrador: faltan responsable o contacto'}: ${out}`);
