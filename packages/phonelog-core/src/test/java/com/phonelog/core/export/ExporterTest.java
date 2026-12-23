package com.phonelog.core.export;

import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.diff.ChangeKind;
import com.phonelog.core.diff.TimeBucket;
import com.phonelog.core.model.Confidence;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.support.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.phonelog.core.support.Fixtures.GB;
import static com.phonelog.core.support.Fixtures.MB;
import static com.phonelog.core.support.Fixtures.app;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exportación: el formato del contrato, y que «no observable» sobreviva al viaje. */
class ExporterTest {

    private static Snapshot sample() {
        return Fixtures.snapshot(
                "snp_1",
                Fixtures.NOW,
                true,
                List.of(app("com.spotify.music", "Spotify").storage(500 * MB).usage(1800_000L).build()),
                40 * GB);
    }

    @Test
    @DisplayName("El JSON declara versión de esquema e instante de exportación")
    void jsonDeclaresSchemaAndExportTime() {
        String json = Exporter.toJson(List.of(sample()), List.of(), Fixtures.NOW);

        assertTrue(json.contains("\"schemaVersion\":\"1.0\""));
        assertTrue(json.contains("\"exportedAt\":\"2026-08-13T12:00:00Z\""));
        assertTrue(json.contains("\"snapshots\":["));
        assertTrue(json.contains("\"changes\":["));
    }

    @Test
    @DisplayName("Un historial vacío produce un documento válido, no una cadena vacía")
    void emptyHistoryIsStillValidJson() {
        String json = Exporter.toJson(List.of(), List.of(), Fixtures.NOW);

        assertTrue(json.startsWith("{"));
        assertTrue(json.endsWith("}"));
        assertTrue(json.contains("\"snapshots\":[]"));
        assertTrue(json.contains("\"changes\":[]"));
    }

    @Test
    @DisplayName("Un campo no observable viaja como null, nunca como cero")
    void nullTravelsAsNull() {
        Snapshot withoutData = Fixtures.snapshot(
                "snp_2",
                Fixtures.NOW,
                false,
                List.of(app("com.a", "A").withoutStorage().withoutUsage().withoutVersion().build()),
                null);

        String json = Exporter.toJson(List.of(withoutData), List.of(), Fixtures.NOW);

        assertTrue(json.contains("\"storageBytes\":null"), "sin almacenamiento observado: null");
        assertTrue(json.contains("\"foregroundMillis\":null"), "sin uso observado: null");
        assertTrue(json.contains("\"versionName\":null"));
        assertFalse(json.contains("\"storageBytes\":0"), "un cero sería una mentira");
    }

    @Test
    @DisplayName("Las cadenas con comillas y saltos de línea se escapan")
    void escapesStrings() {
        Snapshot tricky = Fixtures.snapshot(
                "snp_3",
                Fixtures.NOW,
                true,
                List.of(app("com.a", "App \"rara\"\ncon salto").storage(MB).build()),
                GB);

        String json = Exporter.toJson(List.of(tricky), List.of(), Fixtures.NOW);

        assertTrue(json.contains("App \\\"rara\\\"\\ncon salto"), "comillas y saltos escapados");
    }

    @Test
    @DisplayName("Los cambios se exportan con su ventana de observación")
    void exportsChangeWindow() {
        ChangeEvent event = ChangeEvent.builder(
                        ChangeKind.APP_USAGE_CHANGED, Fixtures.NOW, TimeBucket.HOY)
                .id("evt_1")
                .title("Spotify")
                .delta("+120 %")
                .magnitude(3)
                .confidence(Confidence.MEDIA)
                .source("UsageStatsManager")
                .packageName("com.spotify.music")
                .window(new com.phonelog.core.diff.ObservationWindow(
                        Fixtures.daysBefore(1), Fixtures.NOW))
                .build();

        String json = Exporter.toJson(List.of(), List.of(event), Fixtures.NOW);

        assertTrue(json.contains("\"kind\":\"APP_USAGE_CHANGED\""));
        assertTrue(json.contains("\"window\":{\"from\":\"2026-08-12T12:00:00Z\""));
        assertTrue(json.contains("\"magnitude\":3"));
    }

    @Test
    @DisplayName("Un cambio sin ventana la declara como null")
    void changeWithoutWindowIsNull() {
        ChangeEvent event = ChangeEvent.builder(ChangeKind.APP_INSTALLED, Fixtures.NOW, TimeBucket.HOY)
                .id("evt_2")
                .title("Nueva")
                .source("PackageManager")
                .build();

        assertTrue(Exporter.toJson(List.of(), List.of(event), Fixtures.NOW).contains("\"window\":null"));
    }

    @Test
    @DisplayName("El CSV de apps lleva cabecera y una fila por captura y app")
    void appsCsvHasHeaderAndRows() {
        String csv = Exporter.appsToCsv(List.of(sample(), sample()));
        String[] lines = csv.split("\n");

        assertTrue(lines[0].startsWith("capturedAt,snapshotId,packageName"));
        assertEquals(3, lines.length, "cabecera + dos filas");
        assertTrue(lines[1].contains("com.spotify.music"));
    }

    @Test
    @DisplayName("Una celda con coma se entrecomilla para no partir la fila")
    void quotesCellsContainingCommas() {
        Snapshot tricky = Fixtures.snapshot(
                "snp_4",
                Fixtures.NOW,
                true,
                List.of(app("com.a", "Calendario, Tareas y Notas").storage(MB).build()),
                GB);

        String csv = Exporter.appsToCsv(List.of(tricky));

        assertTrue(csv.contains("\"Calendario, Tareas y Notas\""));
        // La fila sigue teniendo el número de columnas de la cabecera.
        assertEquals(
                csv.split("\n")[0].split(",").length,
                11,
                "once columnas declaradas en la cabecera");
    }

    @Test
    @DisplayName("Una celda con comillas las duplica (RFC 4180)")
    void doublesQuotesInCells() {
        Snapshot tricky = Fixtures.snapshot(
                "snp_5",
                Fixtures.NOW,
                true,
                List.of(app("com.a", "App \"Pro\"").storage(MB).build()),
                GB);

        assertTrue(Exporter.appsToCsv(List.of(tricky)).contains("\"App \"\"Pro\"\"\""));
    }

    @Test
    @DisplayName("En CSV, un valor no observado queda vacío y no como cero")
    void csvLeavesUnobservedEmpty() {
        Snapshot withoutData = Fixtures.snapshot(
                "snp_6",
                Fixtures.NOW,
                false,
                List.of(app("com.a", "A").withoutStorage().withoutUsage().build()),
                null);

        String row = Exporter.appsToCsv(List.of(withoutData)).split("\n")[1];

        assertTrue(row.contains(",,"), "las columnas sin dato van vacías: " + row);
        assertFalse(row.matches(".*,0,.*"), "y no como cero");
    }

    @Test
    @DisplayName("El CSV de cambios lleva una fila por cambio")
    void changesCsv() {
        ChangeEvent event = ChangeEvent.builder(ChangeKind.APP_UPDATED, Fixtures.NOW, TimeBucket.HOY)
                .id("evt_3")
                .title("Spotify")
                .delta("1.0 → 2.0")
                .magnitude(2)
                .source("PackageManager")
                .packageName("com.spotify.music")
                .build();

        String[] lines = Exporter.changesToCsv(List.of(event)).split("\n");

        assertTrue(lines[0].startsWith("at,kind,bucket,packageName"));
        assertEquals(2, lines.length);
        assertTrue(lines[1].contains("APP_UPDATED"));
    }

    @Test
    @DisplayName("Una lista nula produce solo la cabecera, no un fallo")
    void nullListProducesHeaderOnly() {
        assertEquals(1, Exporter.appsToCsv(null).split("\n").length);
        assertEquals(1, Exporter.changesToCsv(null).split("\n").length);
    }
}
