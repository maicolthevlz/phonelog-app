package com.phonelog.core.diff;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * La regla de bandejas es la del usuario, no la de las horas transcurridas: "ayer" significa
 * ayer en el calendario, aunque hayan pasado veinte horas o treinta y seis.
 */
class BucketsTest {

    private static final ZoneId UTC = ZoneId.of("UTC");
    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");

    @Test
    @DisplayName("cuenta días de calendario, no horas transcurridas")
    void calendarDays() {
        // 23:50 de ayer visto a las 00:10 de hoy: veinte minutos, pero es "ayer".
        Instant justBeforeMidnight = Instant.parse("2026-08-12T23:50:00Z");
        Instant justAfterMidnight = Instant.parse("2026-08-13T00:10:00Z");
        assertEquals(1, Buckets.daysBetween(justBeforeMidnight, justAfterMidnight, UTC));
        assertEquals(TimeBucket.AYER, Buckets.of(justBeforeMidnight, justAfterMidnight, UTC));

        // 36 horas antes pueden ser ayer o anteayer según la hora del día.
        assertEquals(TimeBucket.AYER, Buckets.of(Instant.parse("2026-08-12T06:00:00Z"), NOW, UTC));
        assertEquals(TimeBucket.ESTA_SEMANA, Buckets.of(Instant.parse("2026-08-11T22:00:00Z"), NOW, UTC));
    }

    @Test
    @DisplayName("hoy, ayer, esta semana y antes")
    void buckets() {
        assertEquals(TimeBucket.HOY, Buckets.of(NOW, NOW, UTC));
        assertEquals(TimeBucket.HOY, Buckets.of(NOW.minusSeconds(7200), NOW, UTC));
        assertEquals(TimeBucket.AYER, Buckets.of(Instant.parse("2026-08-12T08:00:00Z"), NOW, UTC));
        assertEquals(TimeBucket.ESTA_SEMANA, Buckets.of(Instant.parse("2026-08-07T08:00:00Z"), NOW, UTC));
        assertEquals(TimeBucket.ANTES, Buckets.of(Instant.parse("2026-08-01T08:00:00Z"), NOW, UTC));
    }

    @Test
    @DisplayName("un instante futuro no se esconde: se presenta como hoy")
    void futureInstants() {
        assertEquals(TimeBucket.HOY, Buckets.of(NOW.plusSeconds(3600), NOW, UTC));
    }

    @Test
    @DisplayName("las bandejas viajan con el texto que pinta la interfaz")
    void wireValues() {
        assertEquals("HOY", TimeBucket.HOY.wire());
        assertEquals("AYER", TimeBucket.AYER.wire());
        assertEquals("ESTA SEMANA", TimeBucket.ESTA_SEMANA.wire());
        assertEquals("ANTES", TimeBucket.ANTES.wire());
        assertEquals(TimeBucket.ESTA_SEMANA, TimeBucket.fromWire("esta semana"));
    }
}
