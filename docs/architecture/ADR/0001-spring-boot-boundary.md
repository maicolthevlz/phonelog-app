# ADR-0001 — Frontera de Spring Boot: fuera del dispositivo

- **Estado:** Aceptada (validada por el responsable del proyecto)
- **Fecha:** 2026-10-18
- **Contexto:** el stack objetivo declarado incluye *Backend: Java + Spring Boot*, pero la
  plataforma objetivo es **Android** y la filosofía es **local-first sin servidores**.

## Problema

¿Puede un backend Spring Boot formar parte de PHONELOG tal como se despliega en Android?

### Hallazgos

1. **Android no ejecuta una JVM de escritorio.** Ejecuta ART. No hay contenedor de
   servlets, ni JMX, ni `java.lang.management`, ni la API de ficheros completa que asumen
   Tomcat/Jetty/Undertow. Un fat-jar de Spring Boot no arranca en un APK: no es una
   limitación de configuración, es un modelo de ejecución distinto.
2. **No hay soporte oficial ni mantenido.** *Spring for Android* (el proyecto histórico que
   acercaba Spring al móvil) fue retirado en 2019 y era un cliente REST, no un contenedor.
   No existe una vía soportada para Spring Boot sobre Android.
3. **Aunque se forzara, no aportaría nada.** La única forma de "tener un backend" en el
   dispositivo sería levantar un servidor HTTP embebido (tipo NanoHTTPD) dentro de un
   `foreground service` permanente:
   - coste de batería y de memoria en un dispositivo de gama media;
   - una superficie de ataque (socket local) que no existe hoy;
   - serialización HTTP + JSON entre la UI y la lógica, con la lógica en el mismo proceso:
     puro coste, cero beneficio;
   - **sigue sin poder acceder a `UsageStatsManager` desde "el servidor"**: acabaría siendo
     una llamada al mismo proceso, es decir, un `bridge` peor que el nativo.
4. **El permiso crítico tampoco se resuelve con un backend.** `PACKAGE_USAGE_STATS` es un
   permiso de sistema que el usuario concede en Ajustes. Ningún proceso fuera del dispositivo
   puede obtener esos datos: si PHONELOG los enviara a un backend, sería precisamente la
   violación de privacidad que P1 prohíbe.

### Opciones evaluadas

| Opción | Viable | Veredicto |
|--------|--------|-----------|
| Spring Boot embebido en el APK (servidor local permanente) | No | Imposible sobre ART; degrada batería, privacidad y rendimiento sin beneficio |
| Spring Boot como backend remoto (nube) | Técnicamente sí | **Rechazada**: viola P1/P2/P3 (local-first, sin servidor, sin envío de estadísticas) |
| Backend REST en la red local (PC) consultado por la app | Técnicamente sí | **Rechazada** como arquitectura del producto: la app pasaría a depender de otro equipo |
| **Spring Boot como *workbench* local de escritorio, fuera del producto** | Sí | **Aceptada** |
| Eliminar Java por completo | Sí | Viable pero pierde el motor de cambios testeable y el requisito de stack |

## Decisión

1. **El APK de PHONELOG no contiene servidor HTTP, ni Spring, ni servicio permanente.**
   Es un proceso único que hace UI, lógica y recolección.
2. Se conserva Java donde aporta valor real: `packages/phonelog-core`, una **librería Java
   pura** (records, `java.time`, `java.util`; sin Spring, sin Android, sin Jackson) con el
   modelo de snapshot y el **motor de cambios**. Es la única fuente de verdad de las reglas
   de diff y se puede ejecutar tanto en ART (módulo Android, minSdk 26) como en la JVM.
3. Se mantiene Spring Boot en **`tools/workbench`**, un servicio **de escritorio** que:
   - corre en `127.0.0.1` (nunca `0.0.0.0`), sin nube, sin cuentas, sin telemetría;
   - ingiere *bundles* de snapshots exportados manualmente desde el teléfono;
   - ejecuta diffs y estadísticas pesadas, y valida el contrato de datos;
   - separa `web` (controladores), `service` (casos de uso), `domain` (modelo) y
     `persistence` (JPA + H2 local), cumpliendo el requisito de estructura del stack;
   - **no es requisito** para que la app funcione: si desaparece, PHONELOG sigue completo.

## Consecuencias

**Positivas**
- La app enviada no paga el coste de un servidor: arranque, batería y memoria quedan limpios.
- Las reglas de negocio (diff, confianza, magnitud) se escriben una vez y se testean sin
  dispositivo ni emulador.
- El stack pedido se respeta: React + TypeScript en el cliente, Java y Spring Boot en el
  lugar donde son apropiados, con capas separadas.

**Negativas / costes asumidos**
- Dos contextos de ejecución que mantener en el workbench (JVM) y el cliente (ART) → se
  mitiga manteniendo el núcleo libre de dependencias y con `minSdk 26`.
- El workbench no puede "abrir la app" ni servir datos en vivo: requiere un paso manual de
  exportación. Es un intercambio consciente a cambio de privacidad.

## Verificación

- `packages/phonelog-core` compila con Java 21 y sus tests pasan sin Android ni Spring.
- `tools/workbench` arranca y expone `/api/health` en `127.0.0.1:8787`.
- En el APK: ausencia de `spring-*`, de sockets de escucha y de `foreground services`.
