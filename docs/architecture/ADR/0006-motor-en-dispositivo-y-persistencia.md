# ADR-0006 — El motor canónico corre en el dispositivo; persistencia en SQLite

- Fecha: 2026-11-10
- Estado: aceptada
- Sustituye parcialmente a: la deuda 1 y 2 de `TECHNICAL-ROADMAP.md` §3
- Relacionada con: ADR-0001 (frontera Spring Boot), ADR-0003 (persistencia local), ADR-0004
  (fuentes de datos), ADR-0005 (estructura del cliente)

## Contexto

Hasta esta decisión, PHONELOG tenía un motor de cambios correcto y probado
(`packages/phonelog-core`, Java, 24 pruebas) que **no corría en el teléfono**. El módulo
nativo devolvía una lista vacía en `listChanges()` para no duplicar reglas de diff en
Kotlin, y el almacén guardaba las capturas como documentos JSON sueltos.

Eso dejaba tres problemas abiertos:

1. La app no podía mostrar cambios reales en el dispositivo.
2. El almacén JSON no permitía consultas históricas indexadas, paginación ni retención sin
   leer y parsear todo el historial.
3. Las capacidades viajaban como tres booleanos, así que la interfaz no podía distinguir
   «todavía no lo has concedido» de «Android no lo permite».

Además, el APK **nunca se había compilado**: el roadmap lo declaraba como deuda por falta de
SDK 37. Al verificarlo en este equipo, el SDK 37 y las build-tools 37.0.0 **sí estaban
instalados**, y el primer intento de compilación reveló dos errores de compilación reales en
el código Kotlin existente (`StorageManager.uuid`, que no existe como propiedad, y una
asignación `Long?` a un mapa de `Long`).

## Decisión

### 1. El núcleo viaja en el APK como código fuente

`app/build.gradle` añade `packages/phonelog-core/src/main/java` a los `sourceSets` del módulo
Android, con `sourceCompatibility`/`targetCompatibility` en Java 17.

Alternativas descartadas:

- **Publicar un artefacto** (mavenLocal o similar): añade un paso de publicación que se puede
  olvidar, y entonces el teléfono correría una versión distinta de la que prueban las pruebas
  JVM.
- **Build compuesto** (`includeBuild`): el build Android es independiente del de la raíz
  (tiene su propio `settings.gradle`), y `phonelog-core` es un subproyecto del build raíz, no
  un build autónomo. Convertirlo exigiría reorganizar los dos builds.

El directorio de fuentes consigue el objetivo sin esa cirugía y además da **verificación de
ART gratis**: si el núcleo usara una API que D8 no puede desugarizar, falla el build y no el
dispositivo del usuario.

Auditoría de compatibilidad (minSdk 26): `record` (Java 16) y `switch` como expresión los
desugariza D8; `java.time` es nativo desde API 26; los streams desde API 24;
`java.text.Normalizer` desde API 1. No hace falta *core library desugaring*.

**Verificado**: `app-debug.apk` contiene `com/phonelog/core/diff/DiffEngine`,
`timeline/TimelineEngine`, `insight/InsightsEngine`, `compare/ComparisonEngine`,
`capability/CapabilityRegistry` y `export/Exporter` en su dex.

### 2. Persistencia en SQLite con `SQLiteOpenHelper`, no Room

Se sustituye el almacén de documentos JSON por un esquema relacional (`SnapshotDatabase`,
`SnapshotRepository`).

Room sería la opción por defecto, y se descarta por tres razones concretas:

- Exige un procesador de anotaciones (KSP) en un build de React Native que ya arrastra el
  codegen de la New Architecture. Es coste de build y una fuente más de fallos de
  configuración, a cambio de generar el SQL que aquí se escribe a mano una vez.
- Todo lo que el producto necesita — transacciones, índices, migraciones versionadas,
  consultas por rango, paginación — es API de SQLite, no de Room.
- Las entidades ya existen como `record` de Java en `phonelog-core`, que es el contrato
  canónico. Con Room habría que duplicarlas como entidades anotadas y mantener dos modelos en
  paralelo: exactamente lo que esta arquitectura evita.

Decisiones del esquema:

- **Un snapshot es una fila + N filas de app**, no un JSON en una columna. Guardar el
  documento entero impediría consultar «el tamaño de Spotify a lo largo del tiempo» sin leer
  y parsear todo el historial.
- **`NULL` significa no observable.** Ninguna columna de dato tiene `DEFAULT 0`.
- **`capture_attempt` registra también los fallos.** Es lo que permite distinguir «Android lo
  impidió» de «nadie abrió la app» al explicar un hueco.
- **`ON DELETE CASCADE` y claves ajenas activadas** en `onConfigure`: no están activas por
  defecto en Android, y sin ellas la retención dejaría filas huérfanas.
- **`onDowngrade` lanza** en lugar de borrar: el comportamiento por defecto de
  `SQLiteOpenHelper` destruye la base de datos, y el historial del usuario es el producto.

### 3. Las capacidades tienen seis estados, no tres booleanos

`CapabilityRegistry` (en el núcleo, con `CapabilityState`) modela: disponible, requiere
autorización, denegada, restringida por Android, no compatible y temporalmente no disponible.
`CapabilityRegistryProbe` (Kotlin) los comprueba contra el sistema en cada consulta, sin
caché: el usuario puede retirar el permiso mientras la app está en segundo plano.

La proyección a los tres booleanos del contrato (`schemaVersion 1.0`) se conserva mediante
`toSnapshotCapabilities()`, así que el esquema congelado, el workbench y las pantallas
existentes siguen funcionando sin cambios.

### 4. Los motores nuevos viven en el núcleo, no en Kotlin ni en TypeScript

`TimelineEngine`, `InsightsEngine`, `ComparisonEngine` y `Exporter` son Java puro en
`phonelog-core`. El puente los invoca y serializa su resultado; el cliente los presenta.

Esto mantiene la regla 3 de arquitectura y tiene un efecto práctico: los cuatro se prueban en
la JVM, sin emulador y sin dispositivo. El adaptador de demostración **no los reimplementa**:
declara que la comparación y las observaciones se calculan en el dispositivo.

### 5. Capturas en segundo plano con WorkManager

`CaptureWorker` periódico (6 h por defecto, acotado a 1–24 h), con
`ExistingPeriodicWorkPolicy.KEEP` para que programar dos veces no duplique el trabajo, y
`setRequiresBatteryNotLow(true)`.

No se promete puntualidad: WorkManager respeta Doze y App Standby. Pedir exactitud exigiría
una alarma exacta o un servicio en primer plano, y observar el almacenamiento no justifica
ninguno de los dos. La capacidad `BACKGROUND_CAPTURE` declara cuando el sistema restringe la
app (`ActivityManager.isBackgroundRestricted`), y entonces la interfaz no ofrece un botón que
no arreglaría nada.

### 6. El historial no sale del dispositivo ni por respaldo

`allowBackup="false"` ya cerraba el respaldo en la nube. Se añade
`android:dataExtractionRules` (`res/xml/data_extraction_rules.xml`) porque desde Android 12 la
transferencia **dispositivo a dispositivo** se gobierna por separado: una app con
`allowBackup="false"` todavía puede ver sus datos copiados al teléfono nuevo del usuario.

La exportación JSON/CSV sigue existiendo y es explícita: ahí decide el usuario.

## Consecuencias

Positivas:

- `listChanges()` devuelve cambios reales calculados por el motor canónico en el dispositivo.
- El historial admite consultas por rango, paginación y retención sin leer todo.
- La pantalla de permisos puede decir *por qué* falta algo.
- El APK compila y está verificado en este equipo, con el núcleo dentro.

Costes asumidos:

- El SQL se escribe y se mantiene a mano. Mitigación: está todo en dos ficheros y nadie fuera
  de `SnapshotRepository` escribe SQL.
- El núcleo se compila dos veces (JVM para las pruebas, Android para el APK). Es intencionado:
  la segunda compilación es la verificación de ART.
- El módulo nativo sigue siendo un módulo heredado y no un TurboModule con codegen. La deuda
  se mantiene declarada; el puente ya la tolera.
- `CoreWire` serializa a mano. Un cambio de contrato obliga a tocar `types.ts`, el esquema
  JSON, el núcleo y `CoreWire`. El roadmap ya declara el riesgo de deriva de contrato.

## No verificado

Nada de esto se ha ejecutado en un teléfono físico ni en un emulador: no hay dispositivo
disponible en este equipo. Lo que está verificado es que **compila, que el núcleo está dentro
del APK y que las pruebas JVM del motor pasan**. El comportamiento de `UsageStatsManager`,
`StorageStatsManager` y WorkManager sobre hardware real queda pendiente de la Fase 3 del
roadmap.

> **Actualización 2026-12-15:** ya se ha ejecutado en dos teléfonos. Ver `TECHNICAL-ROADMAP.md` §0.
