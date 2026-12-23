package com.phonelog.core.expansion;

import com.phonelog.core.compare.AppComparison;
import com.phonelog.core.compare.ComparisonEngine;
import com.phonelog.core.compare.ComparisonResult;
import com.phonelog.core.compare.UsageComparison;
import com.phonelog.core.diff.ChangeEvent;
import com.phonelog.core.diff.ChangeKind;
import com.phonelog.core.expansion.HistoryAnalysis.Row;
import com.phonelog.core.insight.InsightsEngine;
import com.phonelog.core.model.AppEntry;
import com.phonelog.core.model.BatteryInfo;
import com.phonelog.core.model.Snapshot;
import com.phonelog.core.text.Format;
import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.phonelog.core.util.Streams;

/**
 * Responde preguntas sobre el historial, en local y sin adivinar.
 *
 * <p>Reconoce temas, fechas, una aplicación y comparaciones; las cifras las pone
 * {@link ComparisonEngine}, el mismo motor que el resto de la app. La primera fila de cada
 * respuesta dice <b>qué se entendió</b>, y lo que no se entendió también se dice: una respuesta
 * correcta a otra pregunta es peor que no responder.
 */
public final class AskEngine {

    /** Acceso al historial por tramos, para no cargarlo entero por cada pregunta. */
    public interface History {
        /** Capturas del tramo, incluida la vigente en {@code from}. */
        List<Snapshot> between(Instant from, Instant to);

        List<ChangeEvent> changes(Instant from, Instant to);

        /** Primera y última captura, o {@code null} si no hay ninguna. */
        Instant first();

        Instant last();
    }

    enum Topic { SPACE, USAGE, UPDATES, INSTALLED, REMOVED, BATTERY, ANOMALIES, COVERAGE, CHANGES }

    /** Días completos: {@code to} no se incluye. */
    record Period(LocalDate from, LocalDate to, String label) {
        Period previous() {
            if (from.getDayOfMonth() == 1 && to.equals(from.plusMonths(1))) {
                return month(YearMonth.from(from).minusMonths(1));
            }
            long days = ChronoUnit.DAYS.between(from, to);
            return new Period(from.minusDays(days), from,
                    days == 1 ? "el día anterior" : "los " + days + " días anteriores");
        }

        static Period month(YearMonth month) {
            return new Period(month.atDay(1), month.plusMonths(1).atDay(1),
                    MONTHS.get(month.getMonthValue() - 1) + " de " + month.getYear());
        }
    }

    record Question(Set<Topic> topics, List<Period> periods, boolean compare,
                    String packageName, String appLabel, List<String> ignored) {}

    static final int MAX_LENGTH = 500;
    private static final int TOP = 5;
    private static final int MAX_EVENTS = 20;

    private static final List<String> MONTHS = List.of("enero", "febrero", "marzo", "abril", "mayo", "junio",
            "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre");
    private static final Map<String, Integer> NUMBERS = Map.ofEntries(
            Map.entry("un", 1), Map.entry("una", 1), Map.entry("dos", 2), Map.entry("tres", 3),
            Map.entry("cuatro", 4), Map.entry("cinco", 5), Map.entry("seis", 6), Map.entry("siete", 7),
            Map.entry("ocho", 8), Map.entry("nueve", 9), Map.entry("diez", 10), Map.entry("quince", 15),
            Map.entry("treinta", 30));

    private static final String MONTH_NAMES =
            "enero|febrero|marzo|abril|mayo|junio|julio|agosto|septiembre|setiembre|octubre|noviembre|diciembre";
    private static final String MONTH = "(" + MONTH_NAMES + ")";
    private static final String DATE = "(?:\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}/\\d{1,2}(?:/\\d{4})?"
            + "|\\d{1,2} de (?:" + MONTH_NAMES + ")(?: del? \\d{4})?)";
    private static final String COUNT =
            "(\\d{1,4}|un|una|dos|tres|cuatro|cinco|seis|siete|ocho|nueve|diez|quince|treinta)";

    private static final Pattern DATE_RANGE = Pattern.compile(
            "\\b(?:entre|desde|del?) (?:el )?(" + DATE + ") (?:y|al?|hasta) (?:el )?(" + DATE + ")");
    private static final Pattern DAY_RANGE = Pattern.compile(
            "\\b(?:entre|desde|del?) (?:el )?(\\d{1,2}) (?:y|al|hasta) (?:el )?(" + DATE + ")");
    private static final Pattern SINCE = Pattern.compile("\\bdesde (?:el )?(" + DATE + ")");
    private static final Pattern SINCE_MONTH = Pattern.compile("\\bdesde " + MONTH + "(?: del? (\\d{4}))?\\b");
    private static final Pattern SINGLE = Pattern.compile("\\b(?:el )?(" + DATE + ")");
    private static final Pattern LAST = Pattern.compile(
            "\\b(?:los |las )?(?:ultim[oa]s|pasad[oa]s) " + COUNT + " (dia|semana|mes)(?:s|es)?\\b");
    private static final Pattern AGO = Pattern.compile("\\bhace " + COUNT + " (dia|semana|mes)(?:s|es)?\\b");
    private static final Pattern MONTH_ONLY = Pattern.compile("\\b(?:en |de )?" + MONTH + "(?: del? (\\d{4}))?\\b");
    private static final Pattern YEAR = Pattern.compile("\\b(?:en|de|del) (20\\d{2})\\b");
    private static final Pattern RELATIVE = Pattern.compile(
            "\\b(?:la |el )?(hoy|anteayer|antier|ayer|esta semana|semana (?:pasada|anterior)|ultima semana"
                    + "|este mes|mes (?:pasado|anterior)|ultimo mes|este ano|ano (?:pasado|anterior)|ultimo ano)\\b");
    private static final Pattern COMPARE = Pattern.compile(
            "\\b(compar\\w*|vs|versus|frente a|respecto|diferencia\\w*|mas que|menos que)\\b");

    private static final Map<Topic, Pattern> TOPICS = topics();

    private static Map<Topic, Pattern> topics() {
        Map<Topic, Pattern> map = new LinkedHashMap<>();
        map.put(Topic.REMOVED, Pattern.compile("\\b(desinstal\\w*|elimin\\w*|borr\\w*|quit\\w*|desaparec\\w*)"));
        map.put(Topic.INSTALLED, Pattern.compile("\\b(instal\\w*|nuevas?)\\b"));
        map.put(Topic.UPDATES, Pattern.compile("\\b(actualiz\\w*|version\\w*)"));
        map.put(Topic.SPACE, Pattern.compile(
                "\\b(espacio|almacen\\w*|crec\\w*|pesan?|peso|ocup\\w*|tamano\\w*|storage|libre)\\b"));
        map.put(Topic.USAGE, Pattern.compile(
                "\\b(uso|use|usad\\w*|usar|usando|utili\\w*|habito\\w*|tiempo|pantalla|minutos|horas)\\b"));
        map.put(Topic.BATTERY, Pattern.compile("\\b(bateria|carga|ciclos)\\b"));
        map.put(Topic.ANOMALIES, Pattern.compile("\\b(rar[oa]s?|anomal\\w*|inusual\\w*|extran[oa]s?)\\b"));
        map.put(Topic.COVERAGE, Pattern.compile("\\b(primera|cobertura|capturas?|historia\\w*|biografia)\\b"));
        map.put(Topic.CHANGES, Pattern.compile("\\b(cambi\\w*|paso|ocurri\\w*|novedad\\w*|resum\\w*)\\b"));
        return map;
    }

    /** Palabras que no aportan nada y cuya presencia no hay que confesar como no entendida. */
    private static final Set<String> FILLER = Set.of(("a al algo ambos ante anterior aplicacion aplicaciones app "
            + "apps aqui asi aun bien cada casi como con cosas cual cuales cuando cuanta cuantas cuanto cuantos "
            + "cuentame da dame de del desde dia dias dice dime donde durante e el ella en entre era es esa ese eso "
            + "esta este esto estos estuvo fue fueron ha haber habia han hasta hay he hecho hice hubo la las le les "
            + "lo los mas me mes meses mi mis misma mismo movil mucho muestra muy no nos o para pero phonelog poco "
            + "por porque promedio que quiero se semana semanas ser si sido sin sobre son su sus tanto telefono "
            + "tengo tenia tenido tiene tienen toda todas todo todos total tu tuvo ultima ultimo un una unas uno "
            + "unos ver veces y ya yo").split(" "));

    private final ComparisonEngine comparisons = new ComparisonEngine();

    // ── Entender ──────────────────────────────────────────────────────────────

    /** @param apps etiqueta de cada paquete observado */
    Question parse(String question, Map<String, String> apps, ZoneId zone, Instant now) {
        if (question.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Consulta demasiado larga");
        }
        LocalDate today = now.atZone(zone).toLocalDate();
        StringBuilder text = new StringBuilder(normalize(question));

        // La aplicación primero, para que su nombre no se confunda con una fecha o un tema.
        String found = null;
        for (var app : apps.entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<String, String> e) -> e.getValue().length()).reversed())
                .collect(Streams.toList())) {
            String label = normalize(app.getValue()).trim();
            boolean generic = label.length() < 2 || FILLER.contains(label) || MONTHS.contains(label)
                    || TOPICS.values().stream().anyMatch(pattern -> pattern.matcher(label).matches());
            if ((!generic && blankWord(text, label))
                    || blankWord(text, app.getKey().toLowerCase(Locale.ROOT))) {
                found = app.getKey();
                break;
            }
        }

        List<Map.Entry<Integer, Period>> periods = new ArrayList<>();
        extract(text, DATE_RANGE, periods, m -> range(date(m.group(1), today), date(m.group(2), today)));
        extract(text, DAY_RANGE, periods, m -> {
            LocalDate end = date(m.group(2), today);
            return range(end.withDayOfMonth(Integer.parseInt(m.group(1))), end);
        });
        extract(text, SINCE, periods, m -> range(date(m.group(1), today), today));
        extract(text, SINCE_MONTH, periods, m -> range(month(m.group(1), m.group(2), today).atDay(1), today));
        extract(text, SINGLE, periods, m -> single(date(m.group(1), today)));
        extract(text, LAST, periods, m -> {
            int days = number(m.group(1)) * unit(m.group(2));
            return new Period(today.minusDays(days - 1L), today.plusDays(1), "los últimos " + days + " días");
        });
        extract(text, AGO, periods, m -> {
            int count = number(m.group(1));
            return single(m.group(2).equals("mes")
                    ? today.minusMonths(count)
                    : today.minusDays((long) count * unit(m.group(2))));
        });
        extract(text, RELATIVE, periods, m -> relative(m.group(1), today));
        extract(text, MONTH_ONLY, periods, m -> Period.month(month(m.group(1), m.group(2), today)));
        extract(text, YEAR, periods, m -> year(Integer.parseInt(m.group(1))));
        periods.sort(Map.Entry.comparingByKey());

        boolean compare = blank(text, COMPARE);
        Set<Topic> topics = EnumSet.noneOf(Topic.class);
        TOPICS.forEach((topic, pattern) -> {
            if (blank(text, pattern)) {
                topics.add(topic);
            }
        });
        List<String> ignored = new ArrayList<>();
        for (String word : text.toString().split("[^\\p{L}\\p{N}]+")) {
            if (word.length() > 1 && !FILLER.contains(word) && !ignored.contains(word)) {
                ignored.add(word);
            }
        }
        return new Question(topics, periods.stream().map(Map.Entry::getValue).collect(Streams.toList()), compare,
                found, found == null ? null : apps.get(found), ignored);
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").replaceAll("\\s+", " ");
    }

    private static void extract(StringBuilder text, Pattern pattern,
                                List<Map.Entry<Integer, Period>> into, Function<Matcher, Period> reader) {
        Matcher match = pattern.matcher(text.toString());
        while (match.find()) {
            into.add(Map.entry(match.start(), reader.apply(match)));
            erase(text, match.start(), match.end());
        }
    }

    private static boolean blank(StringBuilder text, Pattern pattern) {
        Matcher match = pattern.matcher(text.toString());
        boolean any = false;
        while (match.find()) {
            erase(text, match.start(), match.end());
            any = true;
        }
        return any;
    }

    private static boolean blankWord(StringBuilder text, String word) {
        return blank(text, Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + "(?![\\p{L}\\p{N}])"));
    }

    /** Se tapa con el mismo número de espacios para que las posiciones sigan sirviendo. */
    private static void erase(StringBuilder text, int from, int to) {
        for (int i = from; i < to; i++) {
            text.setCharAt(i, ' ');
        }
    }

    private static int number(String text) {
        Integer word = NUMBERS.get(text);
        return Math.max(1, word != null ? word : Integer.parseInt(text));
    }

    private static int unit(String name) {
        return switch (name) {
            case "semana" -> 7;
            case "mes" -> 30;
            default -> 1;
        };
    }

    private static int monthNumber(String name) {
        return name.equals("setiembre") ? 9 : MONTHS.indexOf(name) + 1;
    }

    /** Sin año, el más reciente que ya haya empezado. */
    private static YearMonth month(String name, String year, LocalDate today) {
        if (year != null) {
            return YearMonth.of(Integer.parseInt(year), monthNumber(name));
        }
        YearMonth month = YearMonth.of(today.getYear(), monthNumber(name));
        return month.atDay(1).isAfter(today) ? month.minusYears(1) : month;
    }

    private static LocalDate date(String text, LocalDate today) {
        try {
            if (text.matches("\\d{4}-.*")) {
                String[] parts = text.split("-");
                return LocalDate.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
            }
            String[] parts = text.contains("/") ? text.split("/") : text.split(" del? ");
            int day = Integer.parseInt(parts[0].trim());
            int month = text.contains("/") ? Integer.parseInt(parts[1]) : monthNumber(parts[1].trim());
            if (parts.length > 2) {
                return LocalDate.of(Integer.parseInt(parts[2].trim()), month, day);
            }
            LocalDate date = LocalDate.of(today.getYear(), month, day);
            return date.isAfter(today) ? date.minusYears(1) : date;
        } catch (DateTimeException error) {
            throw new IllegalArgumentException("«" + text + "» no es una fecha que exista.");
        }
    }

    private static Period single(LocalDate day) {
        return new Period(day, day.plusDays(1), "el " + label(day));
    }

    private static Period range(LocalDate from, LocalDate to) {
        LocalDate first = from.isAfter(to) ? to : from;
        LocalDate last = from.isAfter(to) ? from : to;
        return new Period(first, last.plusDays(1), "del " + label(first) + " al " + label(last));
    }

    private static Period year(int year) {
        return new Period(LocalDate.of(year, 1, 1), LocalDate.of(year + 1, 1, 1), "el año " + year);
    }

    private static Period relative(String text, LocalDate today) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate tomorrow = today.plusDays(1);
        return switch (text) {
            case "hoy" -> new Period(today, tomorrow, "hoy");
            case "ayer" -> new Period(today.minusDays(1), today, "ayer");
            case "anteayer", "antier" -> new Period(today.minusDays(2), today.minusDays(1), "anteayer");
            case "esta semana" -> new Period(monday, tomorrow, "esta semana");
            case "semana pasada", "semana anterior" -> new Period(monday.minusWeeks(1), monday, "la semana pasada");
            case "ultima semana" -> new Period(today.minusDays(6), tomorrow, "los últimos 7 días");
            case "este mes" -> new Period(today.withDayOfMonth(1), tomorrow, "este mes");
            case "mes pasado", "mes anterior" -> Period.month(YearMonth.from(today).minusMonths(1));
            case "ultimo mes" -> new Period(today.minusDays(29), tomorrow, "los últimos 30 días");
            case "este ano" -> new Period(today.withDayOfYear(1), tomorrow, "este año");
            case "ultimo ano" -> new Period(today.minusDays(364), tomorrow, "los últimos 365 días");
            default -> year(today.getYear() - 1);
        };
    }

    private static String label(LocalDate day) {
        return day.getDayOfMonth() + " de " + MONTHS.get(day.getMonthValue() - 1) + " de " + day.getYear();
    }

    // ── Responder ─────────────────────────────────────────────────────────────

    public List<Row> ask(String text, Map<String, String> apps, History history, ZoneId zone, Instant now) {
        Question question;
        try {
            question = parse(text, apps, zone, now);
        } catch (IllegalArgumentException error) {
            return List.of(new Row("No puedo responder a eso", error.getMessage(), null));
        } catch (DateTimeException error) {
            return List.of(new Row("No puedo responder a eso", "Hay una fecha que no existe en la pregunta.", null));
        }
        if (question.topics().isEmpty() && question.packageName() == null && question.periods().isEmpty()) {
            return List.of(new Row("Consulta no reconocida",
                    "Puedo responder sobre espacio, uso, actualizaciones, apps instaladas o desaparecidas, batería, "
                            + "valores inusuales y cambios. Añade una app y una fecha: «uso de Mapas la semana pasada», "
                            + "«qué creció en noviembre», «compara octubre con noviembre».", null));
        }
        if (history.first() == null) {
            return List.of(new Row("Sin historial", "Todavía no hay ninguna captura con la que responder.", null));
        }

        LocalDate today = now.atZone(zone).toLocalDate();
        Period main;
        Period other = null;
        if (!question.periods().isEmpty()) {
            main = question.periods().get(0);
        } else if (question.compare()) {
            main = new Period(today.minusDays(6), today.plusDays(1), "los últimos 7 días");
        } else {
            main = new Period(history.first().atZone(zone).toLocalDate(), today.plusDays(1), "todo el historial");
        }
        if (question.periods().size() > 1) {
            other = question.periods().get(1);
        } else if (question.compare()) {
            other = main.previous();
        }

        Set<Topic> topics = question.topics();
        if (topics.isEmpty()) {
            topics = question.packageName() == null
                    ? EnumSet.of(Topic.CHANGES)
                    : EnumSet.of(Topic.USAGE, Topic.SPACE, Topic.UPDATES);
        }

        List<Row> rows = new ArrayList<>();
        rows.add(understood(question, topics, main, other));
        for (Period period : other == null ? List.of(main) : List.of(main, other)) {
            if (period.from().isAfter(today)) {
                rows.add(new Row(capital(period.label()), "Ese periodo todavía no ha llegado.", null));
                return rows;
            }
        }

        List<Slice> slices = new ArrayList<>();
        slices.add(slice(main, history, zone, now));
        if (other != null) {
            slices.add(slice(other, history, zone, now));
        }
        if (topics.contains(Topic.COVERAGE)) {
            rows.add(new Row("Cobertura", "Primera captura: " + date(history.first(), zone) + ". Última: "
                    + date(history.last(), zone) + ". No es la fecha de compra ni de fabricación del teléfono.", null));
        }
        for (Slice slice : slices) {
            if (!slice.result().comparable()) {
                rows.add(new Row("Sin datos suficientes en " + slice.period().label(),
                        (String.join(" ", slice.result().limitations()) + " El historial va del "
                                + date(history.first(), zone) + " al " + date(history.last(), zone) + ".").trim(), null));
            }
        }
        for (Topic topic : topics) {
            for (Slice slice : slices) {
                rows.addAll(answer(topic, slice, question, history, zone));
            }
            if (topic == Topic.USAGE && slices.size() == 2) {
                difference(rows, question, slices.get(0), slices.get(1), zone);
            }
        }
        return rows;
    }

    private record Slice(Period period, Instant from, Instant to, List<Snapshot> inside,
                         ComparisonResult result, List<ChangeEvent> changes) {}

    private Slice slice(Period period, History history, ZoneId zone, Instant now) {
        Instant from = period.from().atStartOfDay(zone).toInstant();
        Instant end = period.to().atStartOfDay(zone).toInstant().minusMillis(1);
        Instant to = end.isAfter(now) ? now : end;
        List<Snapshot> range = history.between(from, to);
        List<Snapshot> inside = range.stream()
                .filter(s -> !s.capturedAt().isBefore(from) && !s.capturedAt().isAfter(to)).collect(Streams.toList());
        return new Slice(period, from, to, inside, comparisons.compare(range, from, to), history.changes(from, to));
    }

    private static Row understood(Question question, Set<Topic> topics, Period main, Period other) {
        String text = capital(String.join(", ", topics.stream().map(AskEngine::name).collect(Streams.toList())))
                + (question.appLabel() == null ? "" : " de " + question.appLabel())
                + " · " + main.label() + (other == null ? "" : ", comparado con " + other.label()) + ".";
        if (question.periods().size() > 2) {
            text += " Solo comparo dos periodos a la vez; he usado los dos primeros.";
        }
        if (!question.ignored().isEmpty()) {
            text += " No he tenido en cuenta: " + String.join(", ", question.ignored())
                    + ". Si es una app, escribe su nombre como aparece en tu inventario.";
        }
        return new Row("He entendido", text, question.packageName());
    }

    private static String name(Topic topic) {
        return switch (topic) {
            case SPACE -> "espacio";
            case USAGE -> "uso";
            case UPDATES -> "actualizaciones";
            case INSTALLED -> "apps instaladas";
            case REMOVED -> "apps que dejaron de verse";
            case BATTERY -> "batería";
            case ANOMALIES -> "valores inusuales";
            case COVERAGE -> "cobertura";
            case CHANGES -> "cambios";
        };
    }

    private static List<Row> answer(Topic topic, Slice slice, Question question, History history, ZoneId zone) {
        String app = question.packageName();
        return switch (topic) {
            case USAGE -> usage(slice, question, zone);
            case SPACE -> space(slice, question);
            case BATTERY -> List.of(battery(slice));
            case UPDATES -> events(slice, "Actualizaciones", app, zone, ChangeKind.APP_UPDATED);
            case INSTALLED -> events(slice, "Apps instaladas", app, zone, ChangeKind.APP_INSTALLED);
            case REMOVED -> events(slice, "Apps que dejaron de verse", app, zone, ChangeKind.APP_REMOVED);
            case CHANGES -> events(slice, "Cambios", app, zone, ChangeKind.values());
            case ANOMALIES -> anomalies(slice, app, history);
            case COVERAGE -> List.of();
        };
    }

    private static List<Row> usage(Slice slice, Question question, ZoneId zone) {
        String title = "Uso · " + slice.period().label();
        UsageComparison usage = slice.result().usage();
        if (!usage.observable()) {
            return List.of(new Row(title, usage.unavailableReason(), question.packageName()));
        }
        int days = observedDays(slice, zone);
        String basis = " · " + usage.snapshotsCounted() + (usage.snapshotsCounted() == 1 ? " ventana en " : " ventanas en ")
                + days + (days == 1 ? " día" : " días") + (usage.complete() ? "" : ", con huecos sin medir");
        if (question.packageName() != null) {
            long millis = usageOf(slice, question.packageName());
            return List.of(new Row(title, millis == 0
                    ? "No se observó uso de " + question.appLabel() + basis + "."
                    : Format.duration(millis) + " en total, " + Format.duration(millis / Math.max(1, days))
                            + " por día observado" + basis + ".",
                    question.packageName()));
        }
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(title, usage.totalLabel() + " en total" + basis + ".", null));
        usage.perApp().stream().limit(TOP)
                .forEach(app -> rows.add(new Row(app.label(), app.millisLabel(), app.packageName())));
        return rows;
    }

    private static long usageOf(Slice slice, String packageName) {
        return slice.result().usage().perApp().stream()
                .filter(app -> app.packageName().equals(packageName))
                .mapToLong(UsageComparison.AppUsage::millis).findFirst().orElse(0L);
    }

    private static int observedDays(Slice slice, ZoneId zone) {
        return (int) slice.inside().stream().filter(s -> s.foregroundTotalMillis().isPresent())
                .map(s -> s.capturedAt().atZone(zone).toLocalDate()).distinct().count();
    }

    /** Los periodos pueden durar distinto, así que se compara lo observado por día. */
    private static void difference(List<Row> rows, Question question, Slice first, Slice second, ZoneId zone) {
        int daysA = observedDays(first, zone);
        int daysB = observedDays(second, zone);
        if (!first.result().usage().observable() || !second.result().usage().observable() || daysA == 0 || daysB == 0) {
            return;
        }
        String app = question.packageName();
        long a = (app == null ? first.result().usage().totalMillis() : usageOf(first, app)) / daysA;
        long b = (app == null ? second.result().usage().totalMillis() : usageOf(second, app)) / daysB;
        String change = a == b
                ? "Igual por día observado."
                : Format.duration(Math.abs(a - b)) + (a > b ? " más" : " menos") + " por día observado en "
                        + first.period().label() + " que en " + second.period().label()
                        + (b == 0 ? "." : " (" + Format.percentDelta((a - b) / (double) b) + ").");
        rows.add(new Row("Diferencia de uso", change, app));
    }

    private static List<Row> space(Slice slice, Question question) {
        String title = "Espacio · " + slice.period().label();
        ComparisonResult result = slice.result();
        if (!result.comparable()) {
            return List.of();
        }
        if (question.packageName() != null) {
            AppEntry before = result.from().app(question.packageName()).orElse(null);
            AppEntry after = result.to().app(question.packageName()).orElse(null);
            String text;
            if (after == null && before == null) {
                text = question.appLabel() + " no estaba entre las apps observadas.";
            } else if (after == null) {
                text = "Ocupaba " + Format.bytes(before.storageBytes()) + " y dejó de verse.";
            } else if (before == null) {
                text = "Apareció en este periodo y ocupa " + Format.bytes(after.storageBytes()) + ".";
            } else if (before.storageBytes() == null || after.storageBytes() == null) {
                text = "Su tamaño no se pudo observar en las dos fechas.";
            } else {
                text = Format.bytes(before.storageBytes()) + " → " + Format.bytes(after.storageBytes()) + " ("
                        + Format.bytesDelta(after.storageBytes() - before.storageBytes()) + ").";
            }
            return List.of(new Row(title, text, question.packageName()));
        }
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(title, "Espacio libre: " + result.storage().freeDeltaLabel()
                + ". El total incluye archivos y datos que no pertenecen a ninguna app visible.", null));
        top(rows, result.apps().grew(), "Creció ");
        top(rows, result.apps().shrank(), "Se redujo ");
        if (rows.size() == 1) {
            rows.add(new Row("Aplicaciones", "Ninguna varió lo bastante como para destacarla.", null));
        }
        return rows;
    }

    private static void top(List<Row> rows, List<AppComparison.AppSizeChange> changes, String verb) {
        changes.stream().limit(TOP)
                .forEach(c -> rows.add(new Row(c.label(), verb + c.deltaLabel(), c.packageName())));
    }

    private static Row battery(Slice slice) {
        String title = "Batería · " + slice.period().label();
        List<BatteryInfo> read = slice.inside().stream()
                .filter(s -> s.device() != null && s.device().battery() != null
                        && s.device().battery().levelPercent() != null)
                .map(s -> s.device().battery()).collect(Streams.toList());
        if (read.isEmpty()) {
            return new Row(title, "No hay lecturas de batería en ese periodo.", null);
        }
        var levels = read.stream().mapToInt(BatteryInfo::levelPercent).summaryStatistics();
        Integer cycles = read.get(read.size() - 1).cycleCount();
        return new Row(title, "Entre " + levels.getMin() + " % y " + levels.getMax() + " % en " + read.size()
                + (read.size() == 1 ? " lectura" : " lecturas")
                + (cycles == null ? "" : " · " + cycles + " ciclos de carga")
                + ". Son instantes sueltos: no miden consumo.", null);
    }

    private static List<Row> events(Slice slice, String what, String app, ZoneId zone, ChangeKind... kinds) {
        Set<ChangeKind> wanted = Set.of(kinds);
        List<ChangeEvent> found = slice.changes().stream()
                .filter(event -> wanted.contains(event.kind()) && (app == null || app.equals(event.packageName())))
                .sorted(Comparator.comparing(ChangeEvent::at).reversed()).collect(Streams.toList());
        String summary = found.isEmpty()
                ? "Ninguno registrado."
                : found.size() + (found.size() == 1 ? " registrado." : " registrados.")
                        + (found.size() > MAX_EVENTS ? " Estos son los " + MAX_EVENTS + " más recientes." : "");
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(what + " · " + slice.period().label(), summary, app));
        found.stream().limit(MAX_EVENTS).forEach(event -> rows.add(new Row(event.title(),
                date(event.at(), zone) + " · " + event.delta(), event.packageName())));
        return rows;
    }

    private static List<Row> anomalies(Slice slice, String app, History history) {
        // Para decir qué es raro hace falta saber qué es normal: se mira también lo anterior.
        List<Snapshot> context = history.between(slice.from().minus(Duration.ofDays(60)), slice.to());
        List<Row> rows = new ArrayList<>(new InsightsEngine().analyze(context, slice.to()).stream()
                .filter(i -> !i.at().isBefore(slice.from()) && (app == null || app.equals(i.packageName())))
                .map(i -> new Row(i.title(), i.detail() + " · " + i.sampleCount() + " muestras · confianza "
                        + i.confidence().wire(), i.packageName()))
                .collect(Streams.toList()));
        if (rows.isEmpty()) {
            rows.add(new Row("Valores inusuales · " + slice.period().label(),
                    "Nada se apartó lo bastante de lo habitual.", app));
        }
        return rows;
    }

    private static String date(Instant at, ZoneId zone) {
        return label(at.atZone(zone).toLocalDate());
    }

    private static String capital(String text) {
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }
}
