package com.phonelog.core.text;

import com.phonelog.core.support.Fixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Contrato de presentación compartido con el cliente.
 *
 * <p><b>Estos literales son los mismos que comprueba {@code __tests__/format.test.ts}</b>. Si uno
 * de los dos lados cambia el formato de un número visible, la otra mitad debe cambiar a la vez:
 * esta prueba es el recordatorio de esa obligación (regla 3 de arquitectura).
 */
class FormatTest {

    private static final ZoneId UTC = ZoneId.of("UTC");

    @Test
    @DisplayName("bytes: MB sin decimales, GB con uno, y miles con punto")
    void bytes() {
        assertEquals("842 MB", Format.bytes(842 * Fixtures.MB));
        assertEquals("1,4 GB", Format.bytes(1434 * Fixtures.MB));
        assertEquals("2.355,0 GB", Format.bytes(2355 * Fixtures.GB));
        assertEquals("142 B", Format.bytes(142L));
    }

    @Test
    @DisplayName("'no disponible' no es cero")
    void notAvailable() {
        assertEquals("no disponible", Format.bytes(null));
        assertEquals("no disponible", Format.bytesDelta(null));
        assertEquals("no disponible", Format.duration(null));
        assertEquals("\u2014", Format.durationShort(null));
    }

    @Test
    @DisplayName("delta con signo menos tipográfico (U+2212)")
    void delta() {
        assertEquals("\u22124,6 GB", Format.bytesDelta(Math.round(-4.6 * Fixtures.GB)));
        assertEquals("+428 MB", Format.bytesDelta(428 * Fixtures.MB));
        assertEquals("sin cambios", Format.bytesDelta(0L));
    }

    @Test
    @DisplayName("duraciones: horas con minutos a dos dígitos")
    void durations() {
        assertEquals("5 h 03 min", Format.duration(303 * Fixtures.MINUTE));
        assertEquals("47 min", Format.duration(47 * Fixtures.MINUTE));
        assertEquals("12 s", Format.duration(12_000L));
        assertEquals("5 h 03", Format.durationShort(303 * Fixtures.MINUTE));
        assertEquals("47 min", Format.durationShort(47 * Fixtures.MINUTE));
    }

    @Test
    @DisplayName("porcentajes con signo y redondeo")
    void percents() {
        assertEquals("+78%", Format.percentDelta(103.0 / 58.0 - 1));
        assertEquals("\u22128%", Format.percentDelta(-0.08));
        assertEquals("0%", Format.percentDelta(0));
    }

    @Test
    @DisplayName("recorrido de una serie en minutos")
    void range() {
        assertEquals("36\u201358 min", Format.rangeMinutes(36 * Fixtures.MINUTE, 58 * Fixtures.MINUTE));
        assertEquals("47 min", Format.rangeMinutes(47 * Fixtures.MINUTE, 47 * Fixtures.MINUTE));
    }

    @Test
    @DisplayName("fechas y horas locales en es-ES")
    void dates() {
        Instant at = Instant.parse("2026-08-13T20:17:00Z");
        assertEquals("20:17", Format.clock(at, UTC));
        assertEquals("13 AGO", Format.shortDate(at, UTC));
        assertEquals("JUE 13 AGO", Format.dayStamp(at, UTC));
        assertEquals("13 AGO \u00B7 20:17", Format.observedAt(at, UTC, true));
        assertEquals("13 AGO", Format.observedAt(at, UTC, false));
        assertEquals("13 de agosto", Format.longDate(at, UTC));
    }

    @Test
    @DisplayName("números es-ES sin depender del idioma del dispositivo")
    void numbers() {
        assertEquals("2.355", Format.number(2355, 0));
        assertEquals("2.355,4", Format.number(2355.42, 1));
        assertEquals("842", Format.number(842.4, 0));
    }

    @Test
    @DisplayName("la variación relativa se expresa en porcentaje mientras informe")
    void deviationKeepsUsefulPercentages() {
        assertEquals("+45%", Format.deviationDelta(0.45));
        assertEquals("−8%", Format.deviationDelta(-0.08));
        // +900 % es escandaloso pero todavía legible: nueve veces la referencia.
        assertEquals("+900%", Format.deviationDelta(9.0));
    }

    @Test
    @DisplayName("por encima de diez veces la referencia el porcentaje se calla")
    void deviationDropsUninformativePercentages() {
        // Caso real observado en un teléfono: una app con mediana de uso de segundos pasó a
        // 1 h 21 min y la pantalla mostraba «+65707 %». Los valores absolutos ya lo cuentan.
        assertEquals("", Format.deviationDelta(656.07));
        assertEquals("", Format.deviationDelta(10.0));
        assertEquals("", Format.deviationDelta(-12.5));
    }
}
