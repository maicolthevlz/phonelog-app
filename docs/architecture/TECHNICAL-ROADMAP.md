# PHONELOG — Roadmap técnico

> Acompaña a `ARCHITECTURE.md` (qué es y por qué) y a los ADR (decisiones concretas).
> Este documento responde a otra pregunta: **en qué orden se construye y cómo se sabe que
> cada paso está terminado**.

- Fecha de revisión: 2026-12-16
- Alcance del producto: app Android local-first; el PC solo hospeda un banco de trabajo de
  desarrollo (ADR-0001).

---

## 0. Estado verificado (2026-12-16)

| Componente | Comando | Resultado |
|-----------|---------|-----------|
| Cliente | `npx tsc --noEmit`, `npx eslint . --quiet`, `npx jest` | Sin errores; **10 suites / 84 pruebas** |
| Núcleo Java | `.\gradlew.bat :packages:phonelog-core:test` | **151 pruebas** |
| Banco de trabajo | `.\gradlew.bat :tools:workbench:test` | **6 pruebas** |
| Pruebas instrumentadas | `scripts/test-device.sh` en el Xiaomi | **53 pruebas** (todas pasan, 507 s) |
| Release con R8 | `assembleRelease` + `scripts/smoke-release.sh` | Arranca sin Metro; 13,2 MB (`armeabi-v7a`) |
| AAB | `bundleRelease` | 41,9 MB, cuatro ABI, sin firmar, librerías alineadas a 16 KB |
| Permisos del APK | `scripts/check-apk.mjs` | Cumple; sin `INTERNET` |
| CI | `.github/workflows/ci.yml` | **Escrita y nunca ejecutada**: no hay repositorio remoto |

### En un teléfono real

Xiaomi 23026RN54G: Android 13, 32 bits, 1,8 GB de RAM, 98 % del almacenamiento ocupado.

| Medida | Resultado |
|---|---|
| Arranque en frío hasta el primer fotograma (5 veces) | 428–532 ms |
| Lista de 174 apps, desplazándola deprisa | 7,9 % de fotogramas tarde; percentil 95: 34 ms |
| Memoria con la app abierta | 178 MB PSS |
| Cabeceras de 1 año / 3 años | 47 ms / 116 ms |
| Base de datos de 1 año / 3 años | 13,8 MB / 42 MB |
| Historial completo de 1 año / 3 años | 2,8 s / 13,6 s; ya no se lee al abrir |
| Observaciones («lo habitual») con 3 años | menos de 0,6 s; antes leía todo el historial |
| Comparar 1 año / 3 años completos | 3,3 s / 15 s, en segundo plano |
| Captura en segundo plano, 175 apps: primera del proceso / siguientes | 1,2–2,3 s / 0,24–0,43 s de procesador |
| Fotogramas al entrar en Espacio: normal / con movimiento reducido | 9–12 / 2–4 |
| Copia cifrada de un año: guardar / comprobar / restaurar | 17 s / 50 s / 39 s; pico de memoria 71 MB |
| Security Guardian, 175 apps: primera vez / siguientes | 6,1 s / 0,8 s |

Los historiales de 1 y 3 años son sintéticos (4 capturas diarias, 255 apps), en bases aparte.

Con cuatro capturas al día, y contando todas como la primera, son menos de 10 s de procesador
diarios. La medida empieza con el proceso ya abierto. Es tiempo del proceso de PHONELOG: no incluye lo que trabaja Android al
contestar, ni es una medida de batería.

### Comprobado para la 1.0

- **Segundo plano.** En el Xiaomi, una captura natural llegó 1 h después de la anterior, sin abrir la
  app. En un emulador con Android 17 volvió sola tras reiniciar.
- **Avisos.** Una notificación real en el Xiaomi, con los datos y la hora inyectados por la prueba
  (`AlertsIntegrationTest`): ninguna de noche y una al día como mucho.
- **TalkBack**, en el emulador: Inicio, Apps, Batería, Ajustes e Historial.
- **64 bits**: la release `x86_64` en Android 17 con páginas de 16 KB, instalación limpia y 44
  pruebas instrumentadas. El APK `arm64-v8a` lleva las mismas librerías, alineadas a 16 KB.

### Sin comprobar

- El APK `arm64-v8a` en un teléfono de verdad: `sh scripts/test-device.sh`.
- Android 8–12 y 14–16.
- Varios días seguidos de capturas, y su gasto de batería.
- Que llegue un aviso por un cambio real, sin datos inyectados.
- TalkBack en un teléfono, el deslizador de Replay y el Centro de control con la voz.
- Borrar o enviar a la papelera archivos elegidos a mano en Smart Cleaner.

Herramientas: Gradle **9.4.1** (wrapper raíz, compartido), Java **21** (toolchain), Spring
Boot **4.1.1**, React Native **0.88** + React **19.3**, TypeScript 6, H2 en fichero.

---

## 1. Fases

### Fase 0 — Arquitectura y contrato ✅ cerrada

- Entregables: `ARCHITECTURE.md`, ADR 0001–0005, esquemas JSON, este roadmap,
  investigación de fuentes de datos (`ANDROID-DATA-SOURCES.md`).
- Criterio de cierre: la frontera de Spring Boot está decidida y validada; el contrato de
  snapshot está congelado como `schemaVersion 1.0`; el flujo de agentes (CodeGraph/Graphify)
  está documentado en `AGENTS.md`.

### Fase 1 — Andamiaje que compila y se prueba ✅ cerrada (con una deuda declarada)

- Cliente React Native migrado: pantallas, componentes, tokens, estado (`useReducer` +
  contexto), puertos/adaptadores (`demoSource`/`nativeSource`), tema y tipografías locales.
- Captura desde la Home: primer estado cuando no hay snapshots, refresco manual y error
  visible. En demostración la acción se declara y no inventa capturas.
- Núcleo Java `packages/phonelog-core` con el motor canónico de cambios y pruebas.
- Banco de trabajo con ingesta de bundles, validación de contrato y API local.
- La deuda de entonces (APK sin compilar ni ejecutar) quedó saldada: ver §0.

### Fase 2 — El motor corre en el dispositivo ✅ cerrada (ADR-0006)

> Queda la migración a TurboModule (punto 3), como deuda declarada.

Objetivo: que `listChanges()` del módulo nativo devuelva cambios reales calculados por el
mismo motor Java, sin duplicar reglas (regla 3 de arquitectura).

Trabajo:

1. **Empaquetar `phonelog-core` para ART.**
   - El build del núcleo ya usa Java 21; para Android se compila con `--release 17` y
     *core library desugaring* (AGP) o se añade como módulo del build Android.
   - Auditar APIs hostiles a ART antes de cerrar: `java.time` (API 26+ nativo — ok con
     `minSdk 26`), `records` (D8 los soporta), streams (API 24+). Cualquier otra cosa
     (`String.formatted`, text blocks) se sustituye en el núcleo, no se parchea en Android.
   - Añadir en el build Android una *parity test* que ejecute los mismos casos que
     `DiffEngineTest` sobre el artefacto usado por la app.
2. **`SnapshotStore` + motor en el módulo:** al capturar, calcular diffs contra la captura
   anterior (y línea base de uso, que ya vive en el motor) y guardarlos junto al histórico.
   `listChanges(from, to)` filtra por rango.
3. **Migrar el módulo a TurboModule con codegen** (deuda técnica asumida): hoy es un
   módulo heredado registrado por `ReactPackage`; el puente ya lo tolera, pero la
   New Architecture prefiere un *spec* (`NativePhoneLogCollector.ts`) generado.
4. Criterio de cierre: en un dispositivo, capturar dos veces → la app muestra los cambios
   reales; `exportBundle()` → `POST /api/bundles` → informe `coherent: true` (con la
   salvedad conocida de `APP_REMOVED`, que se declara, no se oculta).

### Fase 3 — Captura real verificada en dispositivo 🟡 en parte

> Verificada en un Galaxy A14 (Android 15) y en un Xiaomi (Android 13). Falta el criterio de los
> dos días con capturas reales.

1. Compilar `assembleDebug` (requiere SDK 37 y build-tools 37) y ejecutar en un teléfono
   físico con Android 8+ (idealmente también uno con Android 14+ para `cycleCount`).
2. Checklist de `ANDROID-DATA-SOURCES.md` §7: permisos, segunda captura, retirada de
   permiso, exportación e ingesta.
3. Medir coste real de la captura (número de apps × `StorageStatsManager`) y fijar
   presupuesto: si supera ~2 s en gama media, trocear (inventario primero, almacenamiento
   en segundo plano con progreso).
4. Criterio de cierre: tres capturas en dos días producen un historial navegable con
   bandejas correctas (HOY/AYER/ESTA SEMANA/ANTES) y observaciones honestas.

### Fase 4 — Producto ✅ implementada

> Lo que falta comprobar en un teléfono está en §0.

1. Pantallas sobre datos reales: comparación entre capturas, detalle de app, estadísticas.
2. Onboarding de permisos (explicar qué se gana y qué no), sin bloquear nunca (P4/P6).
3. Rendimiento de listas (FlatList con `getItemLayout`), memoria con ~90 apps.
4. Accesibilidad: contrastes del tema oscuro, tamaños de toque, lectores de pantalla en
   las micro-etiquetas mono.
5. Empaquetado: R8 + reglas de *keep* para el puente; declaración de permisos en Play si
   se publica (uso de accesos justificado, sin `QUERY_ALL_PACKAGES`).

### Fase 5 — Solo si el producto lo pide

> Las capturas programadas y los avisos ya existen; la exportación incremental no.

- Capturas programadas (WorkManager) con presupuesto de batería y sin servicio permanente.
- Notificaciones de cambios relevantes (requiere permiso de notificaciones).
- Exportación incremental (bundles parciales) y comparación de bundles en el banco.

---

## 2. Riesgos y mitigaciones

| Riesgo | Probabilidad | Impacto | Mitigación |
|--------|--------------|---------|------------|
| R8 elimina algo que se usa por reflexión | Media | Alto | `scripts/smoke-release.sh` tras cada cambio de dependencias nativas. Ya ocurrió con WorkManager |
| Fricción del Acceso de uso (usuario no lo concede) | Alta | Medio | La app funciona sin él; UI de "modo limitado" con explicación y atajo a Ajustes |
| `StorageStatsManager` lento con muchas apps | Media | Medio | Executor dedicado, resultado parcial, presupuesto medido en Fase 3 |
| `queryEvents` devuelve `null` (dispositivo recién arrancado) | Media | Bajo | Fallback a agregados; la captura declara la fuente usada |
| Play rechaza el permiso de uso | Baja | Medio | Distribución local válida; si se publica, declaración honesta del uso |
| OneDrive interfiere con builds Gradle | Alta | Bajo | `org.gradle.vfs.watch=false` en `gradle.properties` (hecho); datos del banco en `build/run` |
| Deriva de contrato TS↔Java | Media | Alto | Espejo en `types.ts` + esquemas JSON + pruebas de paridad de formato y motor |

---

## 3. Deudas técnicas declaradas (conscientes, con dueño)

1. **Módulo nativo heredado** en lugar de TurboModule con codegen (Fase 2).
2. **Firma de publicación**: la clave la crea quien publica (`android/RELEASE.md`).
3. **Demo como única fuente** en todos los entornos sin Android; los números derivan de un
   escenario sintético y la UI lo declara.
4. **CI sin estrenar**: `.github/workflows/ci.yml` está escrito y validado como YAML, pero nunca
   se ha ejecutado porque no hay repositorio remoto.
5. **`failedToLaunch` del gesto de permisos**: `openUsageAccessSettings()` puede no existir
   en algún OEM; devuelve `false` y la UI mantiene las instrucciones escritas.

---

## 4. Flujo de trabajo para agentes (CodeGraph-first)

1. **Antes de explorar**: si existe `.codegraph/`, preguntar ahí primero
   (`codegraph explore "..."`); evita búsquedas globales.
2. **Antes de editar el motor**: leer `DiffEngineTest` y `FormatTest`; son el contrato.
3. **Antes de editar el contrato**: tocar a la vez `types.ts`, `snapshot.schema.json` y
   `phonelog-core` (los tres espejos), y correr las tres suites.
4. **Nunca** implementar una regla de diff en TS o Kotlin "de momento": o vive en el
   núcleo, o no existe.
5. Al cerrar un bloque de trabajo: `npx tsc --noEmit`, `npx jest`, `gradlew test`, y
   regenerar el grafo si el cambio alteró la estructura.

---

## 5. Definición de "terminado" de una fase

- Compila: cliente (`tsc`), núcleo y banco (Gradle) sin errores.
- Se prueba: suites verdes y **evidencia pegada en el informe** (número de pruebas).
- Se documenta: decisión en ADR si cambia una frontera; contrato actualizado en los tres
  espejos si cambia la forma de los datos.
- Se declara lo no verificado: si algo no se pudo ejecutar en el entorno, se dice, con la
  razón y el riesgo asociado.
