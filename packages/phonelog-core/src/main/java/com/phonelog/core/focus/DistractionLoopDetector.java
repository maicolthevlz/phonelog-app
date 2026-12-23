package com.phonelog.core.focus;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Encuentra bucles de distracción en una secuencia de visitas en primer plano.
 *
 * <p>Todo ocurre en el teléfono y sobre datos que ya lee el colector: no hay red, no hay modelo
 * y no se guarda nada nuevo. El motor es puro y determinista para poder probarlo en la JVM.
 *
 * <p>Pasos:
 * <ol>
 *   <li>Ordena por inicio y descarta los paquetes ignorados (el lanzador no es una visita).
 *   <li>Funde visitas seguidas de la misma app separadas por menos de {@code maxGapMillis}:
 *       cambiar de pantalla dentro de una app no es saltar a otra.
 *   <li>Recorre las visitas formando rachas de saltos cortos y seguidos. Una visita larga o un
 *       hueco grande cierra la racha.
 *   <li>Cada racha cerrada que cumple los umbrales es un bucle.
 * </ol>
 */
public final class DistractionLoopDetector {

    private final LoopThresholds thresholds;

    public DistractionLoopDetector(LoopThresholds thresholds) {
        this.thresholds = Objects.requireNonNull(thresholds, "thresholds");
    }

    public DistractionLoopDetector() {
        this(LoopThresholds.defaults());
    }

    /** Todos los bucles de la secuencia, en orden cronológico. */
    public List<DistractionLoop> detect(List<ForegroundSession> sessions) {
        List<ForegroundSession> visits = merge(sessions);
        List<DistractionLoop> loops = new ArrayList<>();
        List<ForegroundSession> run = new ArrayList<>();
        for (ForegroundSession visit : visits) {
            boolean isHop = visit.durationMillis() <= thresholds.maxHopMillis();
            boolean continues = !run.isEmpty() && gap(run.get(run.size() - 1), visit) <= thresholds.maxGapMillis();
            if (!continues) {
                close(run, loops);
            }
            if (isHop) {
                run.add(visit);
            } else {
                // Una visita larga es alguien haciendo algo: cierra la racha y no entra en ella.
                close(run, loops);
            }
        }
        close(run, loops);
        return loops;
    }

    /**
     * El bucle que sigue abierto en {@code now}, si lo hay: la última racha cumple los umbrales y
     * terminó hace menos de {@code maxGapMillis}. Es lo que permite decirlo «en el momento».
     */
    public Optional<DistractionLoop> ongoing(List<ForegroundSession> sessions, Instant now) {
        List<DistractionLoop> loops = detect(sessions);
        if (loops.isEmpty()) {
            return Optional.empty();
        }
        DistractionLoop last = loops.get(loops.size() - 1);
        long sinceEnd = Duration.between(last.end(), now).toMillis();
        return sinceEnd >= 0 && sinceEnd <= thresholds.maxGapMillis() ? Optional.of(last) : Optional.empty();
    }

    private void close(List<ForegroundSession> run, List<DistractionLoop> loops) {
        if (run.isEmpty()) {
            return;
        }
        Map<String, long[]> perApp = new LinkedHashMap<>();
        for (ForegroundSession visit : run) {
            long[] acc = perApp.computeIfAbsent(visit.packageName(), p -> new long[2]);
            acc[0]++;
            acc[1] += visit.durationMillis();
        }
        int hops = run.size();
        int distinct = perApp.size();
        if (hops >= thresholds.minHops()
                && distinct >= thresholds.minDistinctApps()
                && hops - distinct >= thresholds.minReturns()) {
            List<DistractionLoop.AppVisits> apps = new ArrayList<>();
            perApp.forEach((pkg, acc) -> apps.add(new DistractionLoop.AppVisits(pkg, (int) acc[0], acc[1])));
            // Orden estable: LinkedHashMap conserva el de aparición para los empates.
            apps.sort(Comparator.comparingInt(DistractionLoop.AppVisits::visits).reversed());
            loops.add(new DistractionLoop(run.get(0).start(), run.get(hops - 1).end(), hops, apps));
        }
        run.clear();
    }

    private List<ForegroundSession> merge(List<ForegroundSession> sessions) {
        List<ForegroundSession> sorted = new ArrayList<>();
        for (ForegroundSession s : sessions) {
            if (!thresholds.ignoredPackages().contains(s.packageName())) {
                sorted.add(s);
            }
        }
        sorted.sort(Comparator.comparing(ForegroundSession::start).thenComparing(ForegroundSession::end));
        List<ForegroundSession> merged = new ArrayList<>();
        for (ForegroundSession s : sorted) {
            if (!merged.isEmpty()) {
                ForegroundSession last = merged.get(merged.size() - 1);
                if (last.packageName().equals(s.packageName()) && gap(last, s) <= thresholds.maxGapMillis()) {
                    Instant end = s.end().isAfter(last.end()) ? s.end() : last.end();
                    merged.set(merged.size() - 1, new ForegroundSession(last.packageName(), last.start(), end));
                    continue;
                }
            }
            merged.add(s);
        }
        return merged;
    }

    private static long gap(ForegroundSession before, ForegroundSession after) {
        return Math.max(0, Duration.between(before.end(), after.start()).toMillis());
    }
}
