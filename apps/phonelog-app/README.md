# PHONELOG — cliente Android

Historial privado del estado del teléfono. React Native + TypeScript para la interfaz, Kotlin para
la captura y el almacén, y el núcleo Java de [`packages/phonelog-core`](../../packages/phonelog-core)
compilado dentro del APK. Sin servidores, sin cuentas y sin permiso de Internet en release.

## Desarrollo

```powershell
npm ci
npx tsc --noEmit
npx eslint . --quiet
npx jest
npm run web      # vista previa con datos de demostración, solo en 127.0.0.1:8088
npm start        # Metro, para la compilación debug en un teléfono
```

## Android

Todo lo que hace falta para compilar, probar y firmar está en
[`android/RELEASE.md`](android/RELEASE.md). Los límites de arquitectura y las trampas del entorno,
en [`AGENTS.md`](../../AGENTS.md).

| Ruta | Qué hay |
|------|---------|
| `src/ui/` | Interfaz actual |
| `src/state/`, `src/platform/` | Estado y puente con el módulo nativo |
| `src/screens/`, `src/components/`, `src/AppRoot.tsx` | Interfaz anterior, conservada; no es la que se abre |
| `android/app/src/main/java/com/phonelogapp/collector/` | Captura, SQLite y WorkManager |
| `android/app/src/main/java/com/phonelogapp/expansion/` | Copias, seguridad, limpieza y avisos |

Solo se publica Android. `ios/` es el esqueleto sin usar de React Native.
