package com.phonelog.core.timeline;

import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.diff.ChangeKind;
import com.phonelog.core.diff.TimeBucket;
import com.phonelog.core.model.Confidence;
import com.phonelog.core.support.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** El motor de la línea temporal: orden, bandejas, filtros, búsqueda, dedupe y paginación. */
class TimelineEngineTest {

    private final TimelineEngine engine = new TimelineEngine();

    private static TimelineQuery query() {
        return TimelineQuery.firstPage(Fixtures.NOW, ZoneOffset.UTC);
    }

    private static ChangeEvent event(String id, ChangeKind kind, Instant at, String title) {
        return ChangeEvent.builder(kind, at, TimeBucket.HOY)
                .id(id)
                .title(title)
                .delta("+10 MB")
                .magnitude(1)
                .confidence(Confidence.ALTA)
                .source("prueba")
                .build();
    }

    private static ChangeEvent event(String id, ChangeKind kind, int daysAgo, String title) {
        return event(id, kind, Fixtures.daysBefore(daysAgo), title);
    }

    @Test
    @DisplayName("Un historial vacío devuelve una página vacía, no eventos de relleno")
    void emptyHistoryStaysEmpty() {
        TimelinePage page = engine.page(List.of(), query());

        assertTrue(page.isEmpty());
        assertEquals(0, page.total());
        assertTrue(page.sections().isEmpty());
        assertFalse(page.hasMore());
    }

    @Test
    @DisplayName("Los eventos se agrupan en bandejas por días de calendario locales")
    void groupsIntoBuckets() {
        TimelinePage page = engine.page(
                List.of(
                        event("a", ChangeKind.APP_INSTALLED, 0, "Hoy"),
                        event("b", ChangeKind.APP_UPDATED, 1, "Ayer"),
                        event("c", ChangeKind.APP_UPDATED, 4, "Esta semana"),
                        event("d", ChangeKind.APP_REMOVED, 30, "Antes")),
                query());

        assertEquals(
                List.of(TimeBucket.HOY, TimeBucket.AYER, TimeBucket.ESTA_SEMANA, TimeBucket.ANTES),
                page.sections().stream().map(TimelineSection::bucket).toList());
        assertEquals(4, page.total());
    }

    @Test
    @DisplayName("La bandeja se recalcula con la referencia, no se cree la que guardó el evento")
    void recomputesBucketAgainstReference() {
        // El evento se guardó etiquetado como HOY, pero ocurrió hace cuatro días.
        ChangeEvent stale = event("stale", ChangeKind.APP_INSTALLED, 4, "Guardado como HOY");

        TimelinePage page = engine.page(List.of(stale), query());

        assertEquals(TimeBucket.HOY, stale.bucket(), "el evento guardó su bandeja original");
        assertEquals(
                TimeBucket.ESTA_SEMANA,
                page.sections().get(0).bucket(),
                "pero hoy ese cambio pertenece a ESTA SEMANA");
    }

    @Test
    @DisplayName("Las bandejas vacías no aparecen")
    void skipsEmptyBuckets() {
        TimelinePage page = engine.page(List.of(event("a", ChangeKind.APP_INSTALLED, 1, "Ayer")), query());

        assertEquals(1, page.sections().size());
        assertEquals(TimeBucket.AYER, page.sections().get(0).bucket());
    }

    @Test
    @DisplayName("Orden descendente por instante")
    void ordersByRecency() {
        TimelinePage page = engine.page(
                List.of(
                        event("old", ChangeKind.APP_INSTALLED, 5, "Viejo"),
                        event("new", ChangeKind.APP_INSTALLED, 0, "Nuevo"),
                        event("mid", ChangeKind.APP_INSTALLED, 2, "Medio")),
                query());

        assertEquals(List.of("new", "mid", "old"), page.events().stream().map(ChangeEvent::id).toList());
    }

    @Test
    @DisplayName("El filtro de categoría deja pasar solo su familia de cambios")
    void filtersByCategory() {
        List<ChangeEvent> events = List.of(
                event("app", ChangeKind.APP_INSTALLED, 0, "App"),
                event("space", ChangeKind.DEVICE_STORAGE_CHANGED, 0, "Espacio"),
                event("usage", ChangeKind.APP_USAGE_CHANGED, 0, "Uso"),
                event("perm", ChangeKind.USAGE_PERMISSION_CHANGED, 0, "Permiso"));

        assertEquals(1, engine.page(events, query().withCategory(ChangeCategory.APPS)).total());
        assertEquals(1, engine.page(events, query().withCategory(ChangeCategory.SPACE)).total());
        assertEquals(1, engine.page(events, query().withCategory(ChangeCategory.USAGE)).total());
        assertEquals(1, engine.page(events, query().withCategory(ChangeCategory.OBSERVATION)).total());
        assertEquals(4, engine.page(events, query().withCategory(ChangeCategory.ALL)).total());
    }

    @Test
    @DisplayName("Un cambio de permiso es «Observación», no «Uso»: cambió lo que se ve, no el hábito")
    void permissionChangeIsObservation() {
        assertEquals(
                ChangeCategory.OBSERVATION, ChangeCategory.of(ChangeKind.USAGE_PERMISSION_CHANGED));
        assertEquals(ChangeCategory.USAGE, ChangeCategory.of(ChangeKind.APP_USAGE_CHANGED));
    }

    @Test
    @DisplayName("Las cuentas por pestaña ignoran el filtro activo para mostrar su peso real")
    void countsIgnoreActiveCategoryFilter() {
        List<ChangeEvent> events = List.of(
                event("a", ChangeKind.APP_INSTALLED, 0, "App"),
                event("b", ChangeKind.APP_UPDATED, 0, "App"),
                event("c", ChangeKind.DEVICE_STORAGE_CHANGED, 0, "Espacio"));

        TimelinePage page = engine.page(events, query().withCategory(ChangeCategory.SPACE));

        assertEquals(1, page.total(), "la página solo trae los de Espacio");
        assertEquals(2, page.count(ChangeCategory.APPS), "pero la pestaña Apps sigue declarando 2");
        assertEquals(3, page.count(ChangeCategory.ALL));
    }

    @Test
    @DisplayName("La búsqueda ignora mayúsculas y acentos")
    void searchIsAccentInsensitive() {
        List<ChangeEvent> events = List.of(event("a", ChangeKind.APP_UPDATED, 0, "Cámara"));

        assertEquals(1, engine.page(events, query().withSearch("camara")).total());
        assertEquals(1, engine.page(events, query().withSearch("CÁMARA")).total());
        assertEquals(1, engine.page(events, query().withSearch("cám")).total());
        assertEquals(0, engine.page(events, query().withSearch("spotify")).total());
    }

    @Test
    @DisplayName("La búsqueda también entra por nombre de paquete y por tipo técnico")
    void searchMatchesPackageAndKind() {
        ChangeEvent event = ChangeEvent.builder(ChangeKind.APP_INSTALLED, Fixtures.NOW, TimeBucket.HOY)
                .id("a")
                .title("Spotify")
                .packageName("com.spotify.music")
                .source("prueba")
                .build();

        assertEquals(1, engine.page(List.of(event), query().withSearch("spotify.music")).total());
        assertEquals(1, engine.page(List.of(event), query().withSearch("APP_INSTALLED")).total());
    }

    @Test
    @DisplayName("Dos eventos con el mismo id cuentan como uno")
    void deduplicatesById() {
        ChangeEvent event = event("same", ChangeKind.APP_INSTALLED, 0, "Una vez");

        TimelinePage page = engine.page(List.of(event, event), query());

        assertEquals(1, page.total());
        assertEquals(1, page.deduplicated());
    }

    @Test
    @DisplayName("Dos ids distintos para el mismo hecho observado también se deduplican")
    void deduplicatesBySemanticFact() {
        // Lo que produce una reconciliación: el motor corrió dos veces sobre pares solapados
        // y le puso identificadores distintos al mismo hecho.
        Instant at = Fixtures.daysBefore(1);
        ChangeEvent first = ChangeEvent.builder(ChangeKind.APP_INSTALLED, at, TimeBucket.AYER)
                .id("run-1-evt")
                .title("Spotify")
                .delta("nueva")
                .packageName("com.spotify.music")
                .source("prueba")
                .build();
        ChangeEvent second = ChangeEvent.builder(ChangeKind.APP_INSTALLED, at, TimeBucket.AYER)
                .id("run-2-evt")
                .title("Spotify")
                .delta("nueva")
                .packageName("com.spotify.music")
                .source("prueba")
                .build();

        TimelinePage page = engine.page(List.of(first, second), query());

        assertEquals(1, page.total(), "el mismo hecho no se cuenta dos veces");
        assertEquals(1, page.deduplicated());
    }

    @Test
    @DisplayName("Dos apps distintas instaladas en el mismo instante no son un duplicado")
    void doesNotOverDeduplicate() {
        Instant at = Fixtures.daysBefore(1);
        ChangeEvent spotify = ChangeEvent.builder(ChangeKind.APP_INSTALLED, at, TimeBucket.AYER)
                .id("a")
                .title("Spotify")
                .packageName("com.spotify.music")
                .source("prueba")
                .build();
        ChangeEvent maps = ChangeEvent.builder(ChangeKind.APP_INSTALLED, at, TimeBucket.AYER)
                .id("b")
                .title("Maps")
                .packageName("com.google.maps")
                .source("prueba")
                .build();

        assertEquals(2, engine.page(List.of(spotify, maps), query()).total());
    }

    @Test
    @DisplayName("La paginación no pierde ni repite eventos")
    void paginatesWithoutLossOrRepetition() {
        List<ChangeEvent> events = new ArrayList<>();
        for (int index = 0; index < 25; index++) {
            events.add(event("e" + index, ChangeKind.APP_UPDATED, Fixtures.NOW.minusSeconds(index * 3600L), "E" + index));
        }

        TimelineQuery first = new TimelineQuery(ChangeCategory.ALL, "", 0, 10, Fixtures.NOW, ZoneOffset.UTC);
        TimelinePage pageOne = engine.page(events, first);
        TimelinePage pageTwo = engine.page(events, first.next());
        TimelinePage pageThree = engine.page(events, first.next().next());

        assertEquals(25, pageOne.total());
        assertEquals(10, pageOne.returned());
        assertEquals(10, pageTwo.returned());
        assertEquals(5, pageThree.returned());
        assertTrue(pageOne.hasMore());
        assertTrue(pageTwo.hasMore());
        assertFalse(pageThree.hasMore(), "la última página no promete más");

        List<String> seen = new ArrayList<>();
        pageOne.events().forEach(e -> seen.add(e.id()));
        pageTwo.events().forEach(e -> seen.add(e.id()));
        pageThree.events().forEach(e -> seen.add(e.id()));
        assertEquals(25, seen.size());
        assertEquals(25, seen.stream().distinct().count(), "ninguna página repite un evento");
    }

    @Test
    @DisplayName("Pedir más allá del final devuelve vacío pero mantiene el total honesto")
    void offsetBeyondEndReportsHonestTotal() {
        List<ChangeEvent> events = List.of(event("a", ChangeKind.APP_INSTALLED, 0, "Uno"));

        TimelinePage page =
                engine.page(events, new TimelineQuery(ChangeCategory.ALL, "", 50, 10, Fixtures.NOW, ZoneOffset.UTC));

        assertTrue(page.isEmpty());
        assertEquals(1, page.total());
        assertFalse(page.hasMore());
    }

    @Test
    @DisplayName("El límite de página tiene techo: el puente no acepta peticiones absurdas")
    void clampsLimit() {
        TimelineQuery huge =
                new TimelineQuery(ChangeCategory.ALL, "", 0, 10_000, Fixtures.NOW, ZoneOffset.UTC);

        assertEquals(TimelineQuery.MAX_LIMIT, huge.limit());
    }

    @Test
    @DisplayName("El orden es estable: mismos datos, mismo resultado")
    void orderIsDeterministic() {
        // Tres apps distintas actualizadas en el mismo instante y con la misma magnitud: sin un
        // desempate total por id, el orden podría variar entre llamadas y la paginación
        // duplicaría o se saltaría eventos.
        Instant at = Fixtures.NOW;
        List<ChangeEvent> events = List.of(
                updateOf("c", "com.tres", at),
                updateOf("a", "com.uno", at),
                updateOf("b", "com.dos", at));

        List<String> once = engine.page(events, query()).events().stream().map(ChangeEvent::id).toList();
        List<String> twice = engine.page(events, query()).events().stream().map(ChangeEvent::id).toList();

        assertEquals(once, twice);
        assertEquals(List.of("a", "b", "c"), once, "desempate por id, ascendente");
    }

    private static ChangeEvent updateOf(String id, String packageName, Instant at) {
        return ChangeEvent.builder(ChangeKind.APP_UPDATED, at, TimeBucket.HOY)
                .id(id)
                .title(packageName)
                .delta("+10 MB")
                .packageName(packageName)
                .source("prueba")
                .build();
    }

    @Test
    @DisplayName("Una lista nula se trata como historial vacío y no revienta el puente")
    void nullListIsEmptyHistory() {
        assertTrue(engine.page(null, query()).isEmpty());
    }

    @Test
    @DisplayName("sections() devuelve todas las bandejas sin paginar")
    void sectionsReturnsEverything() {
        List<ChangeEvent> events = new ArrayList<>();
        for (int index = 0; index < 120; index++) {
            events.add(event("e" + index, ChangeKind.APP_UPDATED, Fixtures.NOW.minusSeconds(index * 3600L), "E"));
        }

        List<TimelineSection> sections = engine.sections(events, query());
        int total = sections.stream().mapToInt(TimelineSection::size).sum();

        assertEquals(120, total, "la exportación no pagina");
    }

    @Test
    @DisplayName("Una búsqueda sin resultados no es un error, es una página vacía")
    void searchWithoutMatchesIsEmptyPage() {
        TimelinePage page = engine.page(
                List.of(event("a", ChangeKind.APP_INSTALLED, 0, "Spotify")), query().withSearch("zzz"));

        assertTrue(page.isEmpty());
        assertEquals(0, page.total());
    }

    @Test
    @DisplayName("Cambiar de categoría o de búsqueda reinicia el desplazamiento")
    void changingFilterResetsOffset() {
        TimelineQuery deep = new TimelineQuery(ChangeCategory.ALL, "", 80, 10, Fixtures.NOW, ZoneOffset.UTC);

        assertEquals(0, deep.withCategory(ChangeCategory.APPS).offset());
        assertEquals(0, deep.withSearch("spotify").offset());
    }

    @Test
    @DisplayName("Una consulta en blanco no declara búsqueda; con texto, sí")
    void reportsWhetherItSearches() {
        assertFalse(query().hasSearch());
        assertFalse(query().withSearch("   ").hasSearch(), "solo espacios no es una búsqueda");
        assertTrue(query().withSearch("spotify").hasSearch());
    }
}
