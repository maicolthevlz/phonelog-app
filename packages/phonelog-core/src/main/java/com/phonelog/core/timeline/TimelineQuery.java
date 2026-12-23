package com.phonelog.core.timeline;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

/**
 * Qué trozo del historial quiere la pantalla.
 *
 * <p>La paginación es por <b>eventos</b>, no por bandejas: una bandeja («HOY») puede tener cien
 * eventos y partirla a mitad de página es correcto — la cabecera se repite en la página
 * siguiente. Paginar por bandejas obligaría a cargar la bandeja entera para saber dónde cortar.
 *
 * @param category filtro de categoría; {@link ChangeCategory#ALL} no filtra
 * @param search texto libre sobre título, subtítulo y paquete; vacío o {@code null} no filtra
 * @param offset eventos a saltar, ya filtrados y ordenados
 * @param limit máximo de eventos de esta página
 * @param reference instante que cuenta como "ahora" al calcular las bandejas
 * @param zone zona horaria para contar días de calendario (las bandejas son locales)
 */
public record TimelineQuery(
        ChangeCategory category, String search, int offset, int limit, Instant reference, ZoneId zone) {

    /** Tamaño de página por defecto: suficiente para llenar una pantalla alta sin cargar todo. */
    public static final int DEFAULT_LIMIT = 50;

    /** Techo duro: protege al puente de una petición absurda desde JavaScript. */
    public static final int MAX_LIMIT = 500;

    public TimelineQuery {
        category = category == null ? ChangeCategory.ALL : category;
        search = search == null ? "" : search.trim();
        Objects.requireNonNull(reference, "reference");
        zone = zone == null ? ZoneId.systemDefault() : zone;
        if (offset < 0) {
            throw new IllegalArgumentException("offset negativo: " + offset);
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit debe ser positivo: " + limit);
        }
        limit = Math.min(limit, MAX_LIMIT);
    }

    /** Primera página, sin filtros, con la referencia indicada. */
    public static TimelineQuery firstPage(Instant reference, ZoneId zone) {
        return new TimelineQuery(ChangeCategory.ALL, "", 0, DEFAULT_LIMIT, reference, zone);
    }

    /** La misma consulta desplazada: lo que pide la pantalla al llegar al final de la lista. */
    public TimelineQuery next() {
        return new TimelineQuery(category, search, offset + limit, limit, reference, zone);
    }

    public TimelineQuery withCategory(ChangeCategory value) {
        return new TimelineQuery(value, search, 0, limit, reference, zone);
    }

    public TimelineQuery withSearch(String value) {
        return new TimelineQuery(category, value, 0, limit, reference, zone);
    }

    public boolean hasSearch() {
        return !search.isEmpty();
    }
}
