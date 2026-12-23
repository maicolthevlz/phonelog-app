# ADR-0002 — Contenedor del cliente: React Native nativo (sin WebView)

- **Estado:** Aceptada (validada por el responsable del proyecto)
- **Fecha:** 2026-10-18
- **Contexto:** existe un prototipo HTML/CSS de alta fidelidad que define la experiencia
  visual (`Respuestas sobre alcance y sistema de diseño/PHONELOG Prototipo.dc.html`) y hay
  que migrarlo a React + TypeScript con destino Android.

## Opciones evaluadas

| Criterio | Capacitor (WebView) | **React Native (elegida)** | PWA |
|----------|--------------------|-----------------------------|-----|
| Reutilización del CSS del prototipo | Directa (casi 1:1) | **Reinterpretación a `StyleSheet`** | Directa |
| Rendimiento en listas largas (90+ apps) | WebView: peor | **Nativo: mejor** | Adecuado |
| Sensación Android (scroll, ripple, tipografía, teclado) | Aproximada | **Nativa** | Aproximada |
| Acceso a `UsageStatsManager`, `StorageStatsManager`, `PackageManager` | Plugin nativo obligatorio | **Módulo nativo (Kotlin)** | **Ninguno** |
| Reparto de código con el workbench | Solo tipos | **Tipos + lógica (`domain/`)** | Solo tipos |
| Elegido por | — | ✅ | — |

La fidelidad visual del prototipo **no se pierde por usar React Native**: sus decisiones de
diseño son traducibles a `StyleSheet` sin ambigüedad (ver `../design/DESIGN-SYSTEM.md`) —
colores, hairlines de 1px, esquinas rectas, tipografía Archivo/IBM Plex Mono, micro-etiquetas
monoespaciadas en mayúsculas y un único acento latón. Lo que se pierde es el HTML literal,
no la identidad.

## Decisión

1. **React Native con arquitectura nueva** (0.8x) es el contenedor del cliente.
2. **Sin WebView.** Todas las pantallas se reimplementan como componentes nativos.
3. La lógica de dominio se mantiene **fuera** de los componentes, en TypeScript puro
   (`src/domain`, `src/platform`), para que sea testeable con Jest sin dispositivo.
4. Los datos reales llegan por un **módulo nativo Kotlin** expuesto a JS mediante la
   interfaz `SnapshotSource`; mientras no exista, un adaptador `demo` sirve datos del
   prototipo.
5. La tipografía se empaqueta **localmente** (`assets/fonts`): Archivo e IBM Plex Mono son
   licencia OFL y no se pide ninguna fuente remota en runtime (P6).

## Consecuencias

- El prototipo HTML se conserva como **documento de referencia** y no se despliega; no se
  borra ni se modifica (es trabajo del diseño y sigue siendo la fuente de verdad visual).
- Las animaciones del prototipo (`plIn`, 0.28 s) se traducen a `Animated` con la misma
  duración y curva, para que la sensación sea idéntica.
- Coste asumido: el diseño de la línea temporal y de las tarjetas de evento se
  reimplementa; el explorador de variantes del prototipo (latón/rail/surco/cinta) se
  conserva como *prop* del componente, sin UI de exploración en el producto.
- Contrapartida futura: si se necesita compartir pantallas con web, la capa `domain/` ya es
  portable; solo la capa `screens/` sería específica de cada plataforma.
