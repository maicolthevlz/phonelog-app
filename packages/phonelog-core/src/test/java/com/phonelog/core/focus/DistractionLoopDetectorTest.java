package com.phonelog.core.focus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DistractionLoopDetectorTest {

    private static final Instant T0 = Instant.parse("2026-12-16T20:00:00Z");
    private static final String IG = "com.instagram.android";
    private static final String TT = "com.zhiliaoapp.musically";
    private static final String WA = "com.whatsapp";
    private static final String MAPS = "com.google.android.apps.maps";
    private static final String HOME = "com.sec.android.app.launcher";

    /** Construye visitas encadenadas: cada una empieza {@code gapSeconds} después de la anterior. */
    private static final class Script {
        private final List<ForegroundSession> sessions = new ArrayList<>();
        private Instant cursor = T0;

        Script visit(String pkg, long seconds) {
            sessions.add(new ForegroundSession(pkg, cursor, cursor.plusSeconds(seconds)));
            cursor = cursor.plusSeconds(seconds);
            return this;
        }

        Script pause(long seconds) {
            cursor = cursor.plusSeconds(seconds);
            return this;
        }

        List<ForegroundSession> build() {
            return sessions;
        }
    }

    private final DistractionLoopDetector detector = new DistractionLoopDetector();

    @Test
    void saltosCortosQueVuelvenALasMismasAppsSonUnBucle() {
        List<ForegroundSession> s = new Script()
                .visit(IG, 40).visit(TT, 30).visit(WA, 15).visit(IG, 25)
                .visit(TT, 50).visit(IG, 20).visit(WA, 10).visit(TT, 35)
                .build();

        List<DistractionLoop> loops = detector.detect(s);

        assertEquals(1, loops.size());
        DistractionLoop loop = loops.get(0);
        assertEquals(8, loop.hops());
        assertEquals(5, loop.returns());
        assertEquals(T0, loop.start());
        assertEquals(T0.plusSeconds(225), loop.end());
        assertEquals(IG, loop.apps().get(0).packageName());
        assertEquals(3, loop.apps().get(0).visits());
        assertEquals(85_000L, loop.apps().get(0).foregroundMillis());
        assertEquals(3, loop.apps().size());
    }

    @Test
    void usarVariasAppsSinVolverANingunaNoEsUnBucle() {
        List<ForegroundSession> s = new Script()
                .visit(IG, 30).visit(TT, 30).visit(WA, 30).visit(MAPS, 30)
                .visit("a", 30).visit("b", 30).visit("c", 30)
                .build();

        assertTrue(detector.detect(s).isEmpty());
    }

    @Test
    void unaVisitaLargaCortaLaRacha() {
        // Cuatro saltos, cinco minutos leyendo en WhatsApp, cuatro saltos: ninguna mitad llega.
        List<ForegroundSession> s = new Script()
                .visit(IG, 20).visit(TT, 20).visit(IG, 20).visit(TT, 20)
                .visit(WA, 300)
                .visit(IG, 20).visit(TT, 20).visit(IG, 20).visit(TT, 20)
                .build();

        assertTrue(detector.detect(s).isEmpty());
    }

    @Test
    void unHuecoLargoCortaLaRacha() {
        List<ForegroundSession> s = new Script()
                .visit(IG, 20).visit(TT, 20).visit(IG, 20).visit(TT, 20)
                .pause(600)
                .visit(IG, 20).visit(TT, 20).visit(IG, 20).visit(TT, 20)
                .build();

        assertTrue(detector.detect(s).isEmpty());
    }

    @Test
    void elLanzadorNoCuentaNiCortaSiSeIgnora() {
        List<ForegroundSession> s = new Script()
                .visit(IG, 20).visit(HOME, 3).visit(TT, 20).visit(HOME, 3)
                .visit(IG, 20).visit(HOME, 3).visit(TT, 20).visit(HOME, 3)
                .visit(IG, 20).visit(HOME, 3).visit(TT, 20)
                .build();

        DistractionLoopDetector ignoring =
                new DistractionLoopDetector(LoopThresholds.defaults().ignoring(Set.of(HOME)));
        List<DistractionLoop> loops = ignoring.detect(s);
        assertEquals(1, loops.size());
        assertEquals(6, loops.get(0).hops());
        assertEquals(2, loops.get(0).apps().size());
    }

    @Test
    void cambiarDePantallaDentroDeUnaAppNoEsUnSalto() {
        // Instagram aparece como tres visitas seguidas (tres actividades): es una sola.
        List<ForegroundSession> s = new Script()
                .visit(IG, 10).visit(IG, 10).visit(IG, 10)
                .visit(TT, 20).visit(IG, 20).visit(TT, 20).visit(IG, 20).visit(TT, 20)
                .build();

        List<DistractionLoop> loops = detector.detect(s);
        assertEquals(1, loops.size());
        assertEquals(6, loops.get(0).hops());
    }

    @Test
    void lasVisitasDesordenadasSeOrdenanAntesDeAnalizar() {
        List<ForegroundSession> s = new ArrayList<>(new Script()
                .visit(IG, 40).visit(TT, 30).visit(WA, 15).visit(IG, 25)
                .visit(TT, 50).visit(IG, 20).visit(WA, 10).visit(TT, 35)
                .build());
        java.util.Collections.reverse(s);

        assertEquals(1, detector.detect(s).size());
    }

    @Test
    void elBucleSigueAbiertoSiAcabaDeTerminar() {
        List<ForegroundSession> s = new Script()
                .visit(IG, 20).visit(TT, 20).visit(IG, 20).visit(TT, 20)
                .visit(WA, 20).visit(IG, 20).visit(TT, 20)
                .build();
        Instant end = T0.plusSeconds(140);

        assertTrue(detector.ongoing(s, end.plusSeconds(10)).isPresent());
        assertTrue(detector.ongoing(s, end.plusSeconds(120)).isEmpty());
    }

    @Test
    void dosBuclesSeparadosSeDevuelvenEnOrden() {
        List<ForegroundSession> s = new Script()
                .visit(IG, 20).visit(TT, 20).visit(IG, 20).visit(TT, 20).visit(IG, 20).visit(TT, 20)
                .visit(MAPS, 900)
                .visit(WA, 20).visit(IG, 20).visit(WA, 20).visit(IG, 20).visit(WA, 20).visit(IG, 20)
                .build();

        List<DistractionLoop> loops = detector.detect(s);
        assertEquals(2, loops.size());
        assertTrue(loops.get(0).end().isBefore(loops.get(1).start()));
        assertEquals(TT, loops.get(0).apps().get(1).packageName());
        assertEquals(WA, loops.get(1).apps().get(0).packageName());
    }

    @Test
    void sinVisitasNoHayBucles() {
        assertTrue(detector.detect(List.of()).isEmpty());
        assertTrue(detector.ongoing(List.of(), T0).isEmpty());
    }

    @Test
    void losUmbralesIncoherentesSeRechazan() {
        assertThrows(IllegalArgumentException.class, () -> new LoopThresholds(1000, 0, 6, 1, 3, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new LoopThresholds(1000, 0, 4, 2, 3, Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new LoopThresholds(0, 0, 6, 2, 3, Set.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new ForegroundSession(IG, T0, T0.minusSeconds(1)));
    }
}
