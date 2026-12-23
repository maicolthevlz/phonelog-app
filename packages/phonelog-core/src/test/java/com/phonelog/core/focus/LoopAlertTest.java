package com.phonelog.core.focus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class LoopAlertTest {

    private static final Instant NOW = Instant.parse("2026-12-16T22:00:00Z");
    private static final LoopAlertPolicy POLICY = new LoopAlertPolicy();

    private static DistractionLoop loopEndingMinutesAgo(long minutesAgo, long lengthMinutes) {
        Instant end = NOW.minus(Duration.ofMinutes(minutesAgo));
        return new DistractionLoop(
                end.minus(Duration.ofMinutes(lengthMinutes)),
                end,
                9,
                List.of(
                        new DistractionLoop.AppVisits("com.instagram.android", 5, 60_000),
                        new DistractionLoop.AppVisits("com.zhiliaoapp.musically", 4, 50_000)));
    }

    @Test
    void avisaDelBucleRecienteSiNuncaSeAviso() {
        DistractionLoop loop = loopEndingMinutesAgo(3, 5);
        assertEquals(loop, POLICY.pick(List.of(loop), NOW, null, null).orElseThrow());
    }

    @Test
    void eligeElBucleMasReciente() {
        DistractionLoop older = loopEndingMinutesAgo(15, 4);
        DistractionLoop newer = loopEndingMinutesAgo(2, 4);
        assertEquals(newer, POLICY.pick(List.of(newer, older), NOW, null, null).orElseThrow());
    }

    @Test
    void noAvisaDeUnBucleViejo() {
        assertTrue(POLICY.pick(List.of(loopEndingMinutesAgo(25, 5)), NOW, null, null).isEmpty());
    }

    @Test
    void noRepiteElMismoBucle() {
        DistractionLoop loop = loopEndingMinutesAgo(3, 5);
        Instant alertedAt = NOW.minus(Duration.ofHours(2));
        assertTrue(POLICY.pick(List.of(loop), NOW, loop.end(), alertedAt).isEmpty());
    }

    @Test
    void respetaLaPausaEntreAvisos() {
        DistractionLoop loop = loopEndingMinutesAgo(3, 5);
        Instant previousEnd = NOW.minus(Duration.ofMinutes(40));
        assertTrue(POLICY.pick(List.of(loop), NOW, previousEnd, NOW.minus(Duration.ofMinutes(30))).isEmpty());
        assertEquals(
                loop,
                POLICY.pick(List.of(loop), NOW, previousEnd, NOW.minus(Duration.ofMinutes(50))).orElseThrow());
    }

    @Test
    void sinBuclesNoAvisa() {
        assertTrue(POLICY.pick(List.of(), NOW, null, null).isEmpty());
    }

    @Test
    void rechazaVentanasInvalidas() {
        assertThrows(IllegalArgumentException.class, () -> new LoopAlertPolicy(Duration.ZERO, Duration.ZERO));
        assertThrows(
                IllegalArgumentException.class,
                () -> new LoopAlertPolicy(Duration.ofMinutes(1), Duration.ofMinutes(-1)));
    }

    @Test
    void textoNombraLasAppsYElTiempo() {
        Map<String, String> labels = Map.of("com.instagram.android", "Instagram", "com.zhiliaoapp.musically", "TikTok");
        String body = LoopAlertText.body(loopEndingMinutesAgo(1, 5), labels::get);
        assertEquals("9 saltos entre Instagram y TikTok en 5 min", body);
    }

    @Test
    void textoUsaElPaqueteSiNoHayNombre() {
        String body = LoopAlertText.body(loopEndingMinutesAgo(1, 5), pkg -> null);
        assertEquals("9 saltos entre com.instagram.android y com.zhiliaoapp.musically en 5 min", body);
    }

    @Test
    void unirResumeLasAppsDeMas() {
        assertEquals("A, B y C", LoopAlertText.join(List.of("A", "B", "C")));
        assertEquals("A, B, C y 2 más", LoopAlertText.join(List.of("A", "B", "C", "D", "E")));
        assertEquals("A", LoopAlertText.join(List.of("A")));
    }

    @Test
    void minutosNuncaBajaDeUno() {
        assertEquals("1 min", LoopAlertText.minutes(10_000));
        assertEquals("6 min", LoopAlertText.minutes(Duration.ofSeconds(330).toMillis()));
    }
}
