package com.phonelog.core.timeline;

import com.phonelog.core.diff.Buckets;
import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.diff.TimeBucket;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Convierte una lista de cambios en lo que la pantalla de historial dibuja.
 *
 * <p>Este motor <b>no detecta cambios</b>: los recibe ya detectados de {@code DiffEngine} y se
 * ocupa de orden, bandejas, filtros, búsqueda, deduplicación y paginación. Es la frontera
 * exacta: si una regla decide <i>si algo cambió</i> va en el motor de diff; si decide <i>cómo se
 * presenta</i> va aquí.
 *
 * <p>Nunca inventa eventos. Una bandeja sin eventos no aparece, y un historial vacío devuelve una
 * página vacía — no un relleno de ejemplo.
 */
public final class TimelineEngine {

    /**
     * Orden de presentación de las bandejas: de lo más reciente a lo más antiguo.
     * Coincide con {@code BUCKET_ORDER} en {@code src/domain/derive.ts}.
     */
    private static final List<TimeBucket> BUCKET_ORDER =
            List.of(TimeBucket.HOY, TimeBucket.AYER, TimeBucket.ESTA_SEMANA, TimeBucket.ANTES);

    /**
     * Página del historial para una consulta.
     *
     * <p>El pipeline es deliberado y su orden importa: deduplicar → filtrar → ordenar → contar →
     * recortar → agrupar. Contar antes de recortar es lo que permite informar del total real; y
     * las cuentas por categoría se calculan sobre el conjunto deduplicado pero <b>sin</b> el
     * filtro de categoría, para que las pestañas muestren su peso verdadero.
     */
    public TimelinePage page(List<ChangeEvent> events, TimelineQuery query) {
        Objects.requireNonNull(query, "query");
        List<ChangeEvent> source = events == null ? List.of() : events;

        List<ChangeEvent> unique = deduplicate(source);
        int deduplicated = source.size() - unique.size();

        // Las cuentas por pestaña ignoran el filtro de categoría (si no, la pestaña activa
        // sería la única con número) pero sí respetan la búsqueda: el usuario busca sobre todo
        // el historial y espera ver en qué categorías hay resultados.
        List<ChangeEvent> searched = applySearch(unique, query.search());
        Map<ChangeCategory, Integer> counts = countByCategory(searched);

        List<ChangeEvent> filtered = new ArrayList<>();
        for (ChangeEvent event : searched) {
            if (query.category().accepts(event.kind())) {
                filtered.add(event);
            }
        }
        if (filtered.isEmpty()) {
            return TimelinePage.empty(query, counts);
        }

        filtered.sort(byRecency());
        int total = filtered.size();
        if (query.offset() >= total) {
            // Petición más allá del final: página vacía, pero el total sigue siendo honesto.
            return new TimelinePage(
                    List.of(), total, query.offset(), query.limit(), 0, false, counts, deduplicated);
        }

        int end = Math.min(total, query.offset() + query.limit());
        List<ChangeEvent> window = filtered.subList(query.offset(), end);

        return new TimelinePage(
                group(window, query),
                total,
                query.offset(),
                query.limit(),
                window.size(),
                end < total,
                counts,
                deduplicated);
    }

    /**
     * Presenta una página que el almacén ya filtró, ordenó y recortó.
     *
     * <p>El resultado es el mismo que {@link #page}, sin cargar el historial de cambios entero
     * para enseñar cincuenta.
     *
     * @param total cuántos cumplen el filtro en total
     */
    public TimelinePage assemble(
            List<ChangeEvent> window,
            int total,
            Map<ChangeCategory, Integer> counts,
            int deduplicated,
            TimelineQuery query) {
        return new TimelinePage(
                group(window, query),
                total,
                query.offset(),
                query.limit(),
                window.size(),
                query.offset() + window.size() < total,
                counts,
                deduplicated);
    }

    /** Todas las bandejas de una vez (sin paginar): lo que necesita una exportación. */
    public List<TimelineSection> sections(List<ChangeEvent> events, TimelineQuery query) {
        List<ChangeEvent> unique = deduplicate(events == null ? List.of() : events);
        List<ChangeEvent> searched = applySearch(unique, query.search());
        List<ChangeEvent> filtered = new ArrayList<>();
        for (ChangeEvent event : searched) {
            if (query.category().accepts(event.kind())) {
                filtered.add(event);
            }
        }
        filtered.sort(byRecency());
        return group(filtered, query);
    }

    /**
     * Agrupa en bandejas. La bandeja se <b>recalcula</b> contra la referencia de la consulta y no
     * se toma de {@link ChangeEvent#bucket()}: el evento guardó la bandeja que tenía el día en que
     * se detectó, y un evento de "HOY" guardado hace tres días hoy pertenece a "ESTA SEMANA".
     */
    private List<TimelineSection> group(List<ChangeEvent> ordered, TimelineQuery query) {
        Map<TimeBucket, List<ChangeEvent>> byBucket = new EnumMap<>(TimeBucket.class);
        for (ChangeEvent event : ordered) {
            TimeBucket bucket = Buckets.of(event.at(), query.reference(), query.zone());
            byBucket.computeIfAbsent(bucket, key -> new ArrayList<>()).add(event);
        }
        List<TimelineSection> sections = new ArrayList<>();
        for (TimeBucket bucket : BUCKET_ORDER) {
            List<ChangeEvent> bucketEvents = byBucket.get(bucket);
            if (bucketEvents != null && !bucketEvents.isEmpty()) {
                sections.add(new TimelineSection(bucket, bucket.wire(), bucketEvents));
            }
        }
        return List.copyOf(sections);
    }

    /**
     * Quita repetidos conservando el primero visto.
     *
     * <p>Dos niveles, porque hay dos formas de duplicar:
     *
     * <ol>
     *   <li>por {@code id} — el mismo evento recalculado o reingerido dos veces;
     *   <li>por identidad semántica ({@code kind} + paquete + instante) — dos ejecuciones del
     *       motor sobre pares de capturas solapados producen ids distintos para el mismo hecho.
     * </ol>
     *
     * <p>El segundo nivel es el que importa tras una reconciliación en segundo plano.
     */
    private List<ChangeEvent> deduplicate(List<ChangeEvent> events) {
        Set<String> seenIds = new LinkedHashSet<>();
        Set<String> seenFacts = new LinkedHashSet<>();
        List<ChangeEvent> unique = new ArrayList<>(events.size());
        for (ChangeEvent event : events) {
            if (event == null) {
                continue;
            }
            if (!seenIds.add(event.id())) {
                continue;
            }
            if (!seenFacts.add(fact(event))) {
                continue;
            }
            unique.add(event);
        }
        return unique;
    }

    /** Identidad semántica de un hecho observado, independiente del id que le puso el motor. */
    private String fact(ChangeEvent event) {
        return event.kind().name()
                + '|'
                + (event.packageName() == null ? "-" : event.packageName())
                + '|'
                + event.at().toEpochMilli()
                + '|'
                + event.delta();
    }

    /**
     * Búsqueda sobre título, subtítulo, nota y paquete. Sin acentos ni mayúsculas: quien escribe
     * "camara" espera encontrar "Cámara".
     */
    private List<ChangeEvent> applySearch(List<ChangeEvent> events, String search) {
        if (search == null || search.isEmpty()) {
            return events;
        }
        String needle = normalize(search);
        List<ChangeEvent> matched = new ArrayList<>();
        for (ChangeEvent event : events) {
            if (matches(event, needle)) {
                matched.add(event);
            }
        }
        return matched;
    }

    private boolean matches(ChangeEvent event, String needle) {
        return normalize(event.title()).contains(needle)
                || normalize(event.sub()).contains(needle)
                || normalize(event.note()).contains(needle)
                || normalize(event.packageName()).contains(needle)
                || normalize(event.kind().name()).contains(needle);
    }

    /**
     * Minúsculas sin diacríticos. Se descompone a NFD y se quitan las marcas combinantes, que es
     * la única forma de que "camara" encuentre "Cámara" sin una tabla de equivalencias.
     */
    private static String normalize(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String decomposed =
                java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFD);
        StringBuilder plain = new StringBuilder(decomposed.length());
        for (int index = 0; index < decomposed.length(); index++) {
            char character = decomposed.charAt(index);
            if (Character.getType(character) != Character.NON_SPACING_MARK) {
                plain.append(character);
            }
        }
        return plain.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * Más reciente primero; a igualdad de instante, primero el de mayor magnitud y después por
     * id. El tercer criterio no es estético: sin un desempate total, dos llamadas con los mismos
     * datos podrían devolver órdenes distintos y la paginación duplicaría o se saltaría eventos.
     */
    private static Comparator<ChangeEvent> byRecency() {
        return Comparator.comparing(ChangeEvent::at, Comparator.reverseOrder())
                .thenComparing(Comparator.comparingInt(ChangeEvent::magnitude).reversed())
                .thenComparing(ChangeEvent::id, Comparator.nullsLast(Comparator.naturalOrder()));
    }

    private Map<ChangeCategory, Integer> countByCategory(List<ChangeEvent> events) {
        Map<ChangeCategory, Integer> counts = new EnumMap<>(ChangeCategory.class);
        for (ChangeCategory category : ChangeCategory.values()) {
            counts.put(category, 0);
        }
        for (ChangeEvent event : events) {
            ChangeCategory category = ChangeCategory.of(event.kind());
            counts.merge(category, 1, Integer::sum);
            counts.merge(ChangeCategory.ALL, 1, Integer::sum);
        }
        return counts;
    }
}
