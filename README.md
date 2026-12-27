# PhoneLog

**Estado:** beta para Android. Aplicación local-first con cliente React Native y núcleo Java.

[Portafolio y capturas de mis aplicaciones](https://maicolthevlz.github.io/)

App Android **local-first** para ver lo que hace tu teléfono, con tu permiso y sin enviar nada a ningún sitio: uso de apps, almacenamiento, versiones y espacio libre, con un historial que vive en el propio dispositivo.

<img src="docs/screenshots/inicio.png" alt="Pantalla de inicio" width="720">

## Tecnología

- **Cliente:** React Native + TypeScript (Android), sin WebView.
- **Núcleo:** Java puro, con el modelo, las bandejas temporales y el motor que detecta cambios.
- **Pruebas:** Jest en el cliente y JUnit en el núcleo.

## Estructura

| Ruta | Qué es |
|---|---|
| `apps/phonelog-app/` | Cliente React Native |
| `packages/phonelog-core/` | Núcleo Java |
| `docs/architecture/` | Arquitectura |

## Ejecutar

```bash
cd apps/phonelog-app
npm ci
npm test
npx react-native run-android
```

## Probarla

Descarga **PhoneLog-1.0.1-beta.apk** desde [Releases](../../releases). Es una beta de prueba firmada con certificado de depuración, no una versión publicada en Google Play.

---

© 2026 Michael Velásquez. Código publicado como portafolio; todos los derechos reservados.
