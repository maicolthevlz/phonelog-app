# ADR-0004 — Fuentes de datos Android y política de confianza

- **Estado:** Aceptada
- **Fecha:** 2026-10-18
- **Documento detallado (con enlaces a la documentación oficial):** `../ANDROID-DATA-SOURCES.md`

## Contexto

PHONELOG solo puede mostrar lo que Android permite observar, y cada API tiene un coste
distinto en permisos, precisión y fiabilidad. Inventar un permiso o asumir un dato no
observable rompería P3 (honestidad del dato) y la credibilidad del producto.

## Decisión

1. **Cada familia de datos declara su fuente y su confianza**, y esa declaración viaja con
   el dato hasta la UI (campo `observations` del snapshot).
2. **Confianza por fuente** (no por capricho: derivada de la semántica de la API):

   | Fuente | Confianza | Motivo |
   |--------|-----------|--------|
   | `StatFs` (espacio libre/total) | **alta** | Medición directa y puntual, sin permiso |
   | `PackageInfo.firstInstallTime` / `lastUpdateTime` / `versionName` | **alta** | Los proporciona el sistema, son instantes conocidos |
   | `ActivityManager.MemoryInfo` / `BatteryManager` | **alta** | Lectura directa |
   | `AppOpsManager` (estado de un permiso) | **alta** | Estado declarado por el sistema |
   | `StorageStatsManager` por paquete | **media** | Se agrega por intervalos; no hay instante exacto por sesión |
   | `UsageStatsManager` (`queryUsageStats`) | **media** | Datos agregados por intervalo, redondeados |
   | `UsageStatsManager.queryEvents` | **media** | El sistema conserva eventos **solo unos días** y puede descartarlos |
   | Diff de paquetes (alta/baja de app) | **baja** | La visibilidad de paquetes está filtrada (API 30+): una app puede "desaparecer" sin desinstalarse |

3. **Política de permisos: mínimos, opcionales y reversibles.**

   | Permiso | Para qué | Si falta |
   |---------|----------|----------|
   | `android.permission.PACKAGE_USAGE_STATS` (declarado; concedido por el usuario en Ajustes) | Uso por aplicación **y** almacenamiento por aplicación | El historial omite uso y almacenamiento por app; el resto funciona igual |
   | `QUERY_ALL_PACKAGES` | Ver todas las apps instaladas | **No se solicita en Fase 1**: está sujeto a aprobación de Google Play. Se usa `<queries>` + la lista visible y se marca la limitación en la UI |

   No se declara ningún permiso que no tenga una función concreta y verificable en el código.

4. **La ausencia de dato es un dato.** `null` en el contrato significa "no observable" y la
   UI lo dice explícitamente ("Uso por aplicación no disponible"), con una acción concreta
   para activarlo.

5. **Nunca se infiere causalidad.** Los eventos se agrupan por ventana temporal
   ("entre ambos momentos"), y la UI declara que PHONELOG no puede determinar si un cambio
   causó otro.

## Consecuencias

- La pantalla de onboarding explica qué añade cada permiso **antes** de pedirlo (ya está en
  el prototipo y se conserva literalmente).
- El estado de capacidades se registra en cada snapshot: cuando el usuario concede un
  permiso, se genera un evento propio (`USAGE_PERMISSION_CHANGED`) y el historial anterior
  no se "rellena" retroactivamente, porque esos datos no existen.
- Distribución: si PHONELOG se publica en Google Play, `PACKAGE_USAGE_STATS` requiere
  justificación ante Google. La distribución directa (APK/F-Droid) no lo requiere. Es un
  riesgo de producto documentado en el roadmap, no un problema técnico.
