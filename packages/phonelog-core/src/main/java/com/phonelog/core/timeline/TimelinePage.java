package com.phonelog.core.timeline;

import java.util.List;
import java.util.Map;
import com.phonelog.core.util.Streams;

/**
 * Una página del historial: las bandejas que caben y de cuánto es el total.
 *
 * @param sections bandejas no vacías, en orden cronológico descendente
 * @param total eventos que cumplen el filtro (no los de esta página): es el número que permite a
 *     la pantalla decir «32 cambios» sin haberlos cargado todos
 * @param returned eventos realmente incluidos en esta página
 * @param counts cuántos eventos tiene cada categoría <b>antes</b> de aplicar el filtro de
 *     categoría, para poder pintar el peso de cada pestaña sin recargar
 * @param deduplicated eventos descartados por ser repetidos; se informa en lugar de silenciarse
 */
public record TimelinePage(
        List<TimelineSection> sections,
        int total,
        int offset,
        int limit,
        int returned,
        boolean hasMore,
        Map<ChangeCategory, Integer> counts,
        int deduplicated) {

    public TimelinePage {
        sections = sections == null ? List.of() : List.copyOf(sections);
        // Map.copyOf y no new EnumMap<>(counts): el constructor de copia de EnumMap lanza
        // IllegalArgumentException con un mapa vacío que no sea ya un EnumMap, y "sin eventos"
        // es un caso normal (historial recién empezado).
        counts = counts == null ? Map.of() : Map.copyOf(counts);
    }

    /** Página vacía: no hay historial o el filtro no deja pasar nada. */
    public static TimelinePage empty(TimelineQuery query, Map<ChangeCategory, Integer> counts) {
        return new TimelinePage(List.of(), 0, query.offset(), query.limit(), 0, false, counts, 0);
    }

    public boolean isEmpty() {
        return returned == 0;
    }

    /** Eventos de todas las bandejas, aplanados en el mismo orden en que se presentan. */
    public List<com.phonelog.core.diff.ChangeEvent> events() {
        return sections.stream().flatMap(section -> section.events().stream()).collect(Streams.toList());
    }

    public int count(ChangeCategory category) {
        return counts.getOrDefault(category, 0);
    }
}
