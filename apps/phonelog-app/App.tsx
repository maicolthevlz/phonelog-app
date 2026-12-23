import { PhonelogApp } from './src/ui/PhonelogApp';
import { AppStateProvider } from './src/state/AppStateProvider';

/**
 * PHONELOG — historial privado del estado del teléfono.
 *
 * Sin cuentas, sin servidores: todo lo que se ve aquí se leyó (o se simuló, en modo
 * demostración) en el propio dispositivo.
 *
 * La interfaz es la identidad crema/coral (`src/ui/`). La anterior, en latón oscuro,
 * sigue intacta en `src/AppRoot.tsx` y se puede volver a ella cambiando este import;
 * en la vista previa web está disponible en `?ui=latón`.
 *
 * Aquí no hay `SafeAreaView`: cada pantalla aplica sus propios insets, porque la
 * cabecera de Inicio tiene que pintarse **por debajo** de la barra de estado.
 */

function App() {
  return (
    <AppStateProvider>
      <PhonelogApp />
    </AppStateProvider>
  );
}

export default App;
