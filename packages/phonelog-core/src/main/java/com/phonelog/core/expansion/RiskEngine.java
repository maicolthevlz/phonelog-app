package com.phonelog.core.expansion;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import com.phonelog.core.util.Streams;

/**
 * Señales de revisión, nunca un veredicto de malware.
 *
 * <p>Cada regla mira un hecho comprobable (un permiso <b>concedido</b>, un acceso especial
 * <b>activo</b>, la firma), explica por qué merece una mirada y dice dónde comprobarlo. Las apps
 * preinstaladas solo se señalan por lo que el usuario activa o por un cambio de firma: los
 * permisos que les dio el fabricante no dicen nada útil.
 */
public final class RiskEngine {

    /** Qué pantalla de Android resuelve o confirma la señal. */
    public enum Action { NONE, APP, ACCESSIBILITY, NOTIFICATIONS, OVERLAY, DEVICE_ADMIN }

    public record Evidence(String rule, String detail, int weight, String recommendation, Action action) {
        public Evidence(String rule, String detail, int weight) {
            this(rule, detail, weight, "", Action.NONE);
        }
    }

    public record Assessment(String level, int score, List<Evidence> evidence, String uncertainty) {}

    /** De dónde dice Android que vino el paquete. */
    public enum Origin { STORE, FILE, OTHER, UNKNOWN }

    /**
     * Lo observado de un paquete. Lo que no se pudo leer va como ausente, y ninguna regla salta
     * por una ausencia.
     *
     * @param gained permisos sensibles que no tenía en el análisis anterior
     * @param targetSdk 0 si no se conoce
     */
    public record Facts(Set<String> granted, String installer, boolean signatureChanged, boolean system,
                        Origin origin, boolean accessibility, boolean notificationListener,
                        boolean deviceAdmin, boolean overlay, boolean debuggable, int targetSdk,
                        Set<String> gained) {
        public Facts {
            granted = Set.copyOf(granted);
            gained = gained == null ? Set.of() : Set.copyOf(gained);
            origin = origin == null ? Origin.UNKNOWN : origin;
        }

        public Facts(Set<String> granted, String installer, boolean signatureChanged) {
            this(granted, installer, signatureChanged, false, Origin.UNKNOWN, false, false, false, false, false, 0, Set.of());
        }

        boolean has(String permission) {
            return granted.contains("android.permission." + permission);
        }

        boolean outsideStore() {
            return !system && (origin == Origin.FILE
                    || (origin != Origin.STORE && installer != null && !KNOWN_STORES.contains(installer)));
        }
    }

    @FunctionalInterface public interface Rule { Optional<Evidence> evaluate(Facts facts); }

    static final Set<String> KNOWN_STORES = Set.of(
            "com.android.vending", "com.sec.android.app.samsungapps", "com.xiaomi.mipicks",
            "com.huawei.appmarket", "com.amazon.venezia", "org.fdroid.fdroid", "com.oppo.market",
            "com.heytap.market", "com.vivo.appstore");

    /** Los permisos cuya concesión merece quedar anotada cuando aparece de nuevo. */
    public static final Set<String> SENSITIVE = Set.of(
            "android.permission.READ_SMS", "android.permission.RECEIVE_SMS", "android.permission.SEND_SMS",
            "android.permission.READ_CALL_LOG", "android.permission.READ_CONTACTS",
            "android.permission.RECORD_AUDIO", "android.permission.CAMERA",
            "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION");

    private final List<Rule> rules;

    public RiskEngine() {
        this(defaultRules());
    }

    public RiskEngine(List<Rule> rules) {
        this.rules = List.copyOf(rules);
    }

    public static List<Rule> defaultRules() {
        return List.of(
            f -> signal(f.signatureChanged(), "SIGNER_CHANGED",
                "La firma actual no enlaza con la anterior mediante el historial de rotación expuesto por Android.", 4,
                "Si no reinstalaste la app desde otra fuente, desinstálala e instálala de nuevo desde la tienda.", Action.APP),
            f -> signal(!f.system() && f.accessibility(), "ACCESSIBILITY_ACTIVE",
                "Tiene activo un servicio de accesibilidad: puede leer la pantalla y pulsar por ti. Es normal en lectores de pantalla, gestores de contraseñas o automatización.", 2,
                "Si no la usas para eso, desactívala en Accesibilidad.", Action.ACCESSIBILITY),
            f -> signal(!f.system() && f.deviceAdmin(), "DEVICE_ADMIN",
                "Es administrador del dispositivo. Suele deberse a una cuenta de trabajo o a una app antirrobo.", 2,
                "Si no reconoces el motivo, retírale ese papel en los ajustes de seguridad.", Action.DEVICE_ADMIN),
            f -> signal(!f.system() && f.notificationListener(), "NOTIFICATION_ACCESS",
                "Puede leer todas tus notificaciones, incluidos códigos de verificación. Es normal en relojes y lanzadores.", 1,
                "Si no necesita leerlas, quítale el acceso a notificaciones.", Action.NOTIFICATIONS),
            f -> signal(!f.system() && f.overlay() && f.accessibility(), "OVERLAY_ACCESSIBILITY",
                "Puede mostrarse sobre otras apps y además leer la pantalla. Juntos permiten cubrir otra app con una ventana propia.", 2,
                "Deja solo el que necesite para su función.", Action.OVERLAY),
            f -> signal(!f.system() && f.has("READ_SMS") && f.has("RECEIVE_SMS"), "SMS_PAIR",
                "Puede leer y recibir SMS; verificar si corresponde a su función.", 2,
                "Normal en una app de mensajes. En cualquier otra, retira el permiso.", Action.APP),
            f -> signal(!f.system() && f.has("RECORD_AUDIO") && f.has("ACCESS_FINE_LOCATION"), "MIC_LOCATION",
                "Micrófono y ubicación precisa concedidos; revisar necesidad y uso.", 2,
                "Cámbialos a «solo mientras se usa» o «preguntar siempre».", Action.APP),
            f -> signal(!f.system() && f.has("ACCESS_BACKGROUND_LOCATION"), "BACKGROUND_LOCATION",
                "Puede conocer tu ubicación aunque no la estés usando.", 1,
                "Si no es un mapa, un reloj o el tiempo, déjala en «solo mientras se usa».", Action.APP),
            f -> signal(f.outsideStore(), "INSTALLER_OTHER",
                (f.origin() == Origin.FILE ? "Se instaló desde un archivo" : "Instalador observable: " + f.installer())
                    + ". No demuestra una instalación maliciosa ni una fuente desconocida.", 1,
                "Comprueba que la instalaste tú y de dónde la sacaste.", Action.APP),
            f -> signal(f.outsideStore() && (f.accessibility() || f.deviceAdmin() || f.has("READ_SMS")), "OUTSIDE_STORE_POWER",
                "Vino de fuera de una tienda conocida y además tiene un acceso delicado.", 2,
                "Es la combinación que más conviene confirmar: si no sabes para qué la tienes, desinstálala.", Action.APP),
            f -> signal(!f.system() && f.targetSdk() > 0 && f.targetSdk() < 23, "OLD_PERMISSIONS",
                "Está hecha para un Android anterior a 6 y recibe sus permisos en bloque, sin preguntarte uno a uno.", 2,
                "Revisa sus permisos o busca una alternativa mantenida.", Action.APP),
            f -> signal(!f.system() && f.debuggable(), "DEBUGGABLE",
                "Es una versión de desarrollo: con el teléfono conectado a un ordenador, se puede leer su contenido.", 1,
                "Normal si programas. Si no, instala la versión publicada.", Action.APP),
            f -> signal(!f.system() && !f.gained().isEmpty(), "NEW_SENSITIVE",
                "Desde el análisis anterior obtuvo: " + names(f.gained()) + ".", 1,
                "Confirma que se lo concediste tú.", Action.APP)
        );
    }

    /** {@code READ_SMS, CAMERA}: el nombre corto, en orden estable. */
    private static String names(Set<String> permissions) {
        return String.join(", ", permissions.stream()
                .map(name -> name.substring(name.lastIndexOf('.') + 1)).sorted().collect(Streams.toList()));
    }

    private static Optional<Evidence> signal(
            boolean matches, String id, String detail, int weight, String recommendation, Action action) {
        return matches ? Optional.of(new Evidence(id, detail, weight, recommendation, action)) : Optional.empty();
    }

    public Assessment assess(Set<String> granted, String installer, boolean signatureChanged) {
        return assess(new Facts(granted, installer, signatureChanged));
    }

    public Assessment assess(Facts facts) {
        var evidence = new ArrayList<Evidence>();
        rules.forEach(rule -> rule.evaluate(facts).ifPresent(evidence::add));
        int score = evidence.stream().mapToInt(Evidence::weight).sum();
        return new Assessment(level(score), score, List.copyOf(evidence),
            "Solo paquetes visibles. Sin análisis de malware. Sin señales no significa segura. Instalador ausente significa no observable."
                + (facts.system() ? " Es una app preinstalada: sus permisos de fábrica no se valoran." : ""));
    }

    public static String level(int score) {
        return score >= 4 ? "revisión prioritaria" : score > 0 ? "revisar" : "sin señales en estas reglas";
    }
}
