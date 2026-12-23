# ADR-0003 — Persistencia local: documentos JSON + índice

- **Estado:** Aceptada (revisable al superar los umbrales indicados)
- **Fecha:** 2026-10-18

## Contexto

El sistema de registro de PHONELOG vive en el dispositivo. Hay que decidir dónde y cómo se
guardan los snapshots y el historial derivado, con tres restricciones: P1 (local-first),
P6 (sin red) y P4 (los permisos son opcionales, así que el esquema debe admitir campos
ausentes sin migraciones destructivas).

## Opciones evaluadas

| Opción | Ventajas | Inconvenientes | Veredicto |
|--------|----------|----------------|-----------|
| **Documentos JSON + índice** (elegida) | Un único formato, idéntico al que consume el workbench; escribible con APIs estándar; inspeccionable por el usuario; sin dependencia nativa | Consultas ad-hoc costosas; el índice hay que mantenerlo | ✅ Fase 1–2 |
| SQLite (Room / expo-sqlite / op-sqlite) | Consultas e índices reales; robusto a escala | Dependencia nativa; esquema rígido ante campos nuevos; duplica el formato del contrato | Fase 3+, si se superan umbrales |
| Realm / WatermelonDB | Rendimiento y reactividad | Dependencia pesada, ataduras, migraciones | Rechazada |
| `AsyncStorage` (clave-valor) | Trivial | Sin garantías de atomicidad ni tamaño; no apto para documentos | Rechazada |

## Decisión

1. **Un snapshot = un documento JSON** en el almacenamiento privado de la app:
   `snapshots/<id>.json`, con el formato exacto de `snapshot.schema.json`.
2. **`index.json`** mantiene `id`, `capturedAt`, `appCount`, `freeBytes` y `capabilities`
   de cada captura. Permite pintar la pantalla de inicio y la lista de historial sin abrir
   los documentos.
3. **Escritura atómica:** se escribe en `<id>.json.tmp` y se renombra; el índice se
   actualiza **después** de que el documento esté íntegro. Si el proceso muere a medias, el
   peor caso es un fichero huérfano, nunca un índice que apunta a la nada.
4. **El historial de cambios no se persiste en Fase 1**: se recalcula desde los snapshots
   con el motor de diff. Es determinista y barato a esta escala; persistirlo duplicaría el
   estado y crearía la posibilidad de que la historia y los datos discrepen.
5. **La exportación es copia literal** de los documentos + índice en un `.zip`/`.json`
   (`bundle`). Sin transformación, sin subida a ningún sitio.
6. **Cifrado:** no en Fase 1. El directorio privado de la app ya está aislado por el sistema
   (y por el cifrado de disco del dispositivo en Android 7+). Cifrar con una clave guardada
   en el mismo dispositivo daría una falsa sensación de seguridad. **Decisión diferida con
   umbral explícito**: si se añade exportación a almacenamiento compartido o backup en
   nube, se revisa esta decisión.

## Umbrales que obligan a revisar esta decisión

- El índice supera **10 MB** o el historial supera **200 snapshots**.
- Una pantalla necesita consultar más de ~50 snapshots a la vez.
- Se añade búsqueda por texto sobre apps o eventos.

Cuando ocurra, se migra a SQLite **detrás del mismo puerto** (`SnapshotStore`), sin tocar la
UI ni el dominio: la interfaz no cambia, solo el adaptador.
