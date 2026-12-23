import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { AppRoot } from '../src/AppRoot';
import { AppStateProvider } from '../src/state/AppStateProvider';
import { PhonelogApp } from '../src/ui/PhonelogApp';

/**
 * Punto de entrada de la vista previa web (dev). Monta las mismas pantallas que el APK;
 * sin módulo nativo, `resolveSource()` elige la fuente de demostración.
 *
 * Por defecto se muestra la identidad crema/coral. La anterior, en latón oscuro, sigue
 * disponible en `?ui=laton` para poder compararlas sin tocar código.
 */

const host = document.getElementById('root');
if (!host) {
  throw new Error('Falta el contenedor #root');
}

const brass = new URLSearchParams(window.location.search).get('ui') === 'laton';

// El marco del preview acompaña a la identidad elegida (el lienzo latón es casi negro).
document.body.dataset.ui = brass ? 'laton' : 'coral';

createRoot(host).render(
  <StrictMode>
    <AppStateProvider>{brass ? <AppRoot /> : <PhonelogApp />}</AppStateProvider>
  </StrictMode>,
);
