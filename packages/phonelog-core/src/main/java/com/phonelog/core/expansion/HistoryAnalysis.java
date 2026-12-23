package com.phonelog.core.expansion;

import com.phonelog.core.compare.ComparisonEngine;
import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.insight.InsightsEngine;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.text.Format;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.WeekFields;
import java.util.*;
import com.phonelog.core.util.Streams;

/** Pure projections over the canonical history. No collector, persistence or second diff. */
public final class HistoryAnalysis {
    public record Row(String title, String detail, String packageName) {}
    public record Report(List<Row> storage, List<Row> habits, List<Row> updates,
                         List<Row> radar, List<Row> weekly, List<Row> monthly,
                         List<Row> chronicle, int snapshots, int observedDays,
                         String from, String to) {}

    /** Techo de filas por sección: un informe es para leerlo, y cruza un puente. */
    static final int MAX_ROWS = 200;

    public Report analyze(List<Snapshot> input, List<ChangeEvent> events, ZoneId zone, Instant now) {
        return analyze(input, events, events.stream().mapToLong(e -> e.at().toEpochMilli()).toArray(), zone, now);
    }

    /**
     * @param events los cambios que se van a enseñar; con historiales largos, solo los recientes
     * @param changeTimes el instante de <b>todos</b> los cambios, para que los recuentos por
     *     semana y mes sigan siendo completos sin cargar cada evento
     */
    public Report analyze(List<Snapshot> input, List<ChangeEvent> events, long[] changeTimes, ZoneId zone, Instant now) {
        var history = input.stream().sorted(Comparator.comparing(Snapshot::capturedAt)).collect(Streams.toList());
        var storage = new ArrayList<Row>();
        var updates = new ArrayList<Row>();
        var habits = new ArrayList<Row>();
        var chronicle = new ArrayList<Row>();
        var radar = new ArrayList<Row>();
        if (history.isEmpty()) return new Report(storage, habits, updates, radar, List.of(), List.of(), chronicle, 0, 0, null, null);
        var first = history.get(0);
        var last = history.get(history.size() - 1);
        var engine = new ComparisonEngine();
        var apps = engine.compareApps(first, last);
        storage.add(new Row("Espacio libre", history.size() < 2 ? "Hace falta más de una captura para comparar." : engine.compareStorage(first, last).freeDeltaLabel(), null));
        apps.grew().stream().sorted(Comparator.comparingLong(com.phonelog.core.compare.AppComparison.AppSizeChange::deltaBytes).reversed())
            .forEach(a -> storage.add(new Row(a.label(), a.deltaLabel() + " entre las capturas extremas", a.packageName())));
        apps.shrank().forEach(a -> storage.add(new Row(a.label(), a.deltaLabel(), a.packageName())));
        storage.add(new Row("Límite de atribución", "La variación total del dispositivo no se atribuye automáticamente a las apps visibles; también incluye archivos y datos no observables.", null));
        for (int i = 1; i < history.size(); i++) {
            var before = history.get(i - 1);
            var after = history.get(i);
            if (before.device() != null && after.device() != null) {
                if (!Objects.equals(before.device().androidRelease(), after.device().androidRelease()))
                    chronicle.add(new Row("Versión de Android observada", before.device().androidRelease() + " → " + after.device().androidRelease() + " entre " + at(before, zone) + " y " + at(after, zone), null));
                if (!Objects.equals(before.device().securityPatch(), after.device().securityPatch()))
                    chronicle.add(new Row("Parche de seguridad observado", before.device().securityPatch() + " → " + after.device().securityPatch() + " entre " + at(before, zone) + " y " + at(after, zone), null));
            }
            for (var update : engine.compareApps(before, after).updated()) {
                Long a = update.before().storageBytes(), b = update.after().storageBytes();
                String size = a == null || b == null ? "tamaño no comparable" : Format.bytesDelta(b - a);
                updates.add(new Row(update.label() + " · " + update.versionTransition(),
                    at(before, zone) + " → " + at(after, zone) + " · " + size + ". Coincidencia temporal, no evidencia causal. El uso puede abarcar ventanas distintas.", update.packageName()));
            }
        }
        keepLatest(updates, "actualizaciones");
        var days = daily(history, zone);
        var appDays = new HashMap<String, long[]>();
        var labels = new HashMap<String, String>();
        var usageDays = new TreeMap<LocalDate, long[]>();
        for (var snapshot : history) {
            if (snapshot.capabilities() == null || !snapshot.capabilities().usageAccess()) continue;
            // Cada captura trae el uso desde la anterior: el de un día es la suma, igual que en
            // ComparisonEngine. Quedarse con la última ventana contaba una cuarta parte.
            snapshot.foregroundTotalMillis().ifPresent(total -> {
                var values = usageDays.computeIfAbsent(snapshot.capturedAt().atZone(zone).toLocalDate(), k -> new long[2]);
                values[0] += total; values[1]++;
            });
            for (var app : snapshot.apps()) {
                if (app.foregroundMillis() == null) continue;
                appDays.computeIfAbsent(app.packageName(), k -> new long[1])[0] += app.foregroundMillis();
                labels.put(app.packageName(), app.label());
            }
        }
        appDays.entrySet().stream().sorted((a,b) -> Long.compare(b.getValue()[0], a.getValue()[0])).limit(30).forEach(e -> {
            long total = e.getValue()[0];
            habits.add(new Row(labels.get(e.getKey()), Format.duration(total) + " observados; media " + Format.duration(total / usageDays.size())
                + "/día en " + usageDays.size() + (usageDays.size() == 1 ? " día" : " días") + " con medición. Suma de ventanas observadas; no equivale a días completos.", e.getKey()));
        });
        var recentDays = new ArrayList<>(usageDays.entrySet());
        for (var entry : recentDays.subList(Math.max(0, recentDays.size() - 90), recentDays.size()))
            habits.add(new Row("Evolución · " + entry.getKey(), Format.duration(entry.getValue()[0]) + " en " + entry.getValue()[1]
                + (entry.getValue()[1] == 1 ? " ventana observada" : " ventanas observadas") + ". Puede haber tramos del día sin medir.", null));
        new InsightsEngine().analyze(history, now).forEach(i -> radar.add(new Row(i.title(), i.detail() + " · " + i.sampleCount() + " muestras · confianza " + i.confidence().wire(), i.packageName())));
        chronicle.add(new Row("Primera observación", at(first, zone) + ". No es la fecha de compra o fabricación.", null));
        chronicle.add(new Row("Cobertura", captures(history.size()) + " en " + observedDays(days.size()) + ", hasta " + at(last, zone), null));
        if (changeTimes.length > Math.min(events.size(), MAX_ROWS))
            chronicle.add(new Row("Cambios anteriores", "Se muestran los más recientes de " + changeTimes.length + ". El resto sigue guardado y está en Historial.", null));
        var shown = events.stream().sorted(Comparator.comparing(ChangeEvent::at)).collect(Streams.toList());
        shown.subList(Math.max(0, shown.size() - MAX_ROWS), shown.size()).forEach(e -> chronicle.add(new Row(e.title(), at(e.at(), zone) + " · " + e.delta() + " · " + e.source(), e.packageName())));
        return new Report(storage, habits, updates, radar, journal(history, changeTimes, zone, false), journal(history, changeTimes, zone, true), chronicle, history.size(), days.size(), first.capturedAt().toString(), last.capturedAt().toString());
    }

    private static Map<LocalDate, Snapshot> daily(List<Snapshot> history, ZoneId zone) {
        var days = new TreeMap<LocalDate, Snapshot>();
        history.stream().sorted(Comparator.comparing(Snapshot::capturedAt)).forEach(s -> days.put(s.capturedAt().atZone(zone).toLocalDate(), s));
        return days;
    }

    /** Conserva las filas más recientes y dice cuántas quedaron fuera, en vez de callarlo. */
    private static void keepLatest(List<Row> rows, String what) {
        int hidden = rows.size() - MAX_ROWS;
        if (hidden <= 0) return;
        rows.subList(0, hidden).clear();
        rows.add(0, new Row("Más antiguas", hidden + " " + what + " anteriores no se listan aquí.", null));
    }

    private List<Row> journal(List<Snapshot> history, long[] changeTimes, ZoneId zone, boolean monthly) {
        var changesByPeriod = new HashMap<String, Integer>();
        for (long at : changeTimes) changesByPeriod.merge(period(Instant.ofEpochMilli(at), zone, monthly), 1, Integer::sum);
        var groups = new TreeMap<String, List<Snapshot>>(Comparator.reverseOrder());
        for (var s : history) groups.computeIfAbsent(period(s.capturedAt(), zone, monthly), k -> new ArrayList<>()).add(s);
        var rows = new ArrayList<Row>();
        groups.forEach((key, list) -> {
            int changes = changesByPeriod.getOrDefault(key, 0);
            rows.add(new Row(title(list.get(0), zone, monthly), captures(list.size()) + " · " + observedDays(daily(list, zone).size()) + " · " + changes + (changes == 1 ? " cambio registrado" : " cambios registrados") + ". Cobertura parcial; no se completan huecos.", null));
        });
        return rows;
    }

    private static String captures(int count) {
        return count + (count == 1 ? " captura" : " capturas");
    }

    private static String observedDays(int count) {
        return count + (count == 1 ? " día observado" : " días observados");
    }

    private static String at(Snapshot snapshot, ZoneId zone) {
        return at(snapshot.capturedAt(), zone);
    }

    /** Con año: la crónica abarca varios. */
    private static String at(Instant instant, ZoneId zone) {
        return Format.longDate(instant, zone) + " de " + instant.atZone(zone).getYear() + ", " + Format.clock(instant, zone);
    }

    /** «Semana del 14 de diciembre de 2026» o «Diciembre de 2026». */
    private static String title(Snapshot any, ZoneId zone, boolean monthly) {
        var day = any.capturedAt().atZone(zone).toLocalDate();
        if (!monthly) day = day.with(WeekFields.ISO.dayOfWeek(), 1);
        String date = Format.longDate(day.atStartOfDay(zone).toInstant(), zone) + " de " + day.getYear();
        if (!monthly) return "Semana del " + date;
        String month = date.substring(date.indexOf(" de ") + 4);
        return month.substring(0, 1).toUpperCase(Locale.ROOT) + month.substring(1);
    }

    private String period(Instant at, ZoneId zone, boolean monthly) {
        var d = at.atZone(zone).toLocalDate();
        return monthly ? d.toString().substring(0, 7) : String.format(Locale.ROOT, "%d-W%02d", d.get(WeekFields.ISO.weekBasedYear()), d.get(WeekFields.ISO.weekOfWeekBasedYear()));
    }
}
