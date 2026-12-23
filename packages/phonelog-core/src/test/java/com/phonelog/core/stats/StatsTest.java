package com.phonelog.core.stats;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatsTest {

    @Test
    @DisplayName("la mediana no se deja arrastrar por un valor extremo")
    void medianResistsOutliers() {
        assertEquals(47.0, Stats.median(List.of(36L, 41L, 44L, 47L, 50L, 52L, 58L)));
        assertEquals(45.5, Stats.median(List.of(36L, 41L, 44L, 47L, 48L, 58L)));
        assertEquals(
                47L,
                Stats.medianMinutes(List.of(
                        36L * 60_000, 44L * 60_000, 41L * 60_000, 52L * 60_000, 47L * 60_000, 58L * 60_000,
                        50L * 60_000)),
                "la mediana en minutos redondea los milisegundos observados");
    }

    @Test
    @DisplayName("sin valores no hay mediana: es un error de programa, no un cero")
    void emptySeriesIsAnError() {
        assertThrows(IllegalArgumentException.class, () -> Stats.median(List.of()));
    }

    @Test
    @DisplayName("variación porcentual frente a una referencia")
    void percentChange() {
        assertEquals(0.7758, Stats.percentChange(103, 58), 0.0001);
        assertEquals(-0.5, Stats.percentChange(50, 100), 0.0001);
        assertEquals(0.0, Stats.percentChange(0, 0), 0.0001);
        assertTrue(Double.isInfinite(Stats.percentChange(10, 0)));
    }
}
