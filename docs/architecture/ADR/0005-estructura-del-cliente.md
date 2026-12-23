# ADR-0005 — Estructura del cliente: puertos, adaptadores y un solo motor de cambios

- **Estado:** Aceptada
- **Fecha:** 2026-10-18

## Contexto

El cliente debe (a) migrar un prototipo visual rico, (b) funcionar sin permisos concedidos,
(c) funcionar en un entorno de desarrollo sin Android, y (d) no duplicar la lógica de
negocio que vive en `phonelog-core` (Java).

## Decisión

### 1. Puertos y adaptadores para todo lo que toca el sistema

```
screens/ ─► state/ ─► platform/SnapshotSource (puerto) ─┬─► demoSource  (fixtures del prototipo)
                                                        └─► nativeSource (módulo Kotlin)
```

- `platform/SnapshotSource` es la **única** frontera con el dispositivo.
- Ningún componente importa `NativeModules` directamente.
- Consecuencia: la app arranca en cualquier host (Jest, emulador sin permisos, dispositivo)
  y siempre hay algo que mostrar. Es lo que permite testear pantallas sin Android.

### 2. El dominio es TypeScript puro

`domain/` (formato y derivación de vistas) y `platform/types.ts` no importan React.
Se testean con Jest directamente. El cálculo de magnitudes y agrupaciones vive aquí.

### 3. Un solo motor de cambios

El motor canónico es `phonelog-core` (Java). El cliente **no reimplementa** las reglas de
diff en Fase 1: consume snapshots y, cuando el módulo nativo está presente, cambios ya
calculados o datos crudos suficientes para una derivación trivial (agrupar, formatear).

> Regla de paridad: si por rendimiento hubiera que replicar una regla en TS, debe existir un
> test que compare ambas salidas sobre los mismos fixtures (`tests/parity/`). Sin test de
> paridad, la regla no se duplica.

### 4. Estado: `useReducer` + Context, sin dependencias de navegación

- Un único reducer modela la navegación y las preferencias
  (`screen`, `tab`, `filter`, `sort`, `usageAccess`, `marker`, `openEvent`).
- **Sin `react-router`**: 5 pantallas, una barra de pestañas y un botón "atrás" no justifican
  una dependencia de navegación. Si en el futuro aparecen *deep links* o pilas anidadas, se
  añade una librería **detrás del mismo reducer** (la acción `NAVIGATE` no cambia).
- El botón físico "atrás" de Android se conecta al reducer (`BackHandler`), no al historial
  del navegador.

### 5. Tokens de diseño en TypeScript

`design/tokens.ts` es la traducción literal del prototipo (colores, tipografía, espaciado,
radios, duración de animación). Ninguna pantalla escribe un color literal: solo tokens. Es
la garantía de que la identidad visual del prototipo se conserva y de que un cambio de tema
se hace en un solo sitio.

### 6. Variantes de diseño como *props*, no como producto

El prototipo incluía un explorador de variantes (rail/surco/cinta, ficha/línea/compacto,
columnas/transición, tabs/tiempo). Es una herramienta de diseño, no una función de producto.
Se conserva la variante **elegida por defecto** en cada componente, expuesta como prop para
poder experimentar sin contaminar la UI.

## Consecuencias

- Cero dependencias de navegación y cero dependencias de estado: menos superficie de
  actualización en un proyecto que apunta a Android.
- El camino crítico para "ver la app funcionando" no depende de tener permisos ni de tener
  el módulo nativo compilado.
- Riesgo asumido: la duplicación futura de reglas entre Java y TS está prohibida por regla
  explícita; si aparece, exige test de paridad.
