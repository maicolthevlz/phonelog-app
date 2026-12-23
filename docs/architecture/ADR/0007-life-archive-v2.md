# ADR-0007 — Life Archive v2: archivo por registros, sellado y con cifrado opcional

- Fecha: 2026-12-15
- Estado: aceptada
- Sustituye a: la envoltura JSON de Life Archive v1 (8 MiB al leer, 4 MiB al exportar)
- Relacionada con: ADR-0003 (persistencia local), ADR-0006 (motor en el dispositivo)

## Contexto

La versión 1 metía todo el historial en un solo JSON en memoria. Con un año de capturas no cabía
en su propio límite, y subirlo habría agotado la memoria de un teléfono de gama baja. Además no
incluía los experimentos y no ofrecía cifrado.

## Decisión

1. **Formato propio por registros** (`PHLGARC2`), leído y escrito en flujo: gzip, un registro por
   captura y cada estado de aplicación una sola vez, como en la base de datos. El detalle de
   bytes está en `ArchiveFormat.java`.
2. **Cierre obligatorio**: número de registros y SHA-256. Un archivo cortado a mitad de copia no
   se puede confundir con uno completo.
3. **Cifrado opcional con contraseña**: AES-256-GCM por bloques de 64 KB, clave derivada con
   PBKDF2 (310.000 iteraciones). Cada bloque lleva su posición y si es el último, así que
   reordenar, repetir o quitar bloques también se detecta.
4. **Importación en dos pasos.** El archivo se lee entero a una base temporal y se comprueba
   hasta el último byte sin abrir el historial. Solo tras la confirmación se añade lo que falte,
   en una única transacción. Si algo falla, no cambia nada.
5. **Nunca se reemplaza**: una captura con el mismo identificador y otro contenido detiene la
   restauración y se explica.
6. **Los archivos v1 se siguen leyendo** (`ArchiveCodec`). Ya no se escriben.

## Alternativas descartadas

- **Copiar el fichero SQLite**: ata la copia a la versión del esquema, y abrir una base ajena
  significa confiar en ella.
- **JSON más grande, o JSON Lines en un ZIP**: no resuelve el cifrado, y el ZIP cifrado estándar
  es débil o exige una dependencia.
- **Clave guardada en Android Keystore**: no sale del teléfono, así que la copia no serviría en
  el teléfono nuevo, que es para lo que existe.

## Consecuencias

- **Una contraseña olvidada no se puede recuperar.** La interfaz lo dice antes de exportar.
- Una contraseña equivocada y un principio de archivo dañado no se distinguen. El mensaje cubre
  las dos posibilidades.
- La huella demuestra que el archivo no se dañó, no quién lo hizo. Por eso cada campo se valida
  igualmente al importar.
- Importar necesita espacio libre para la base temporal.
