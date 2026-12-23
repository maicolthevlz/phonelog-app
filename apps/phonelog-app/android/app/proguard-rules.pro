# Reglas de R8 para PHONELOG.
#
# Qué protege este fichero y por qué: R8 elimina y renombra lo que no ve usado desde el
# código. Hay tres cosas en esta app que no se alcanzan por una llamada normal de Java, y
# que por tanto R8 no puede ver:
#
#   1. El puente nativo, al que llama React Native por reflexión desde JavaScript.
#   2. El worker de WorkManager, que Android instancia por nombre de clase.
#   3. El núcleo `phonelog-core`, que viaja como fuente en el APK y se serializa al
#      cliente por nombre de método.
#
# Sin estas reglas la app compila en release y luego falla **en el dispositivo**, que es
# la peor forma de descubrirlo.

# ── Puente nativo de React Native ────────────────────────────────────────────
#
# `PhoneLogCollectorModule` solo se nombra desde JavaScript. Para R8 es código muerto:
# nada en Kotlin llama a `captureIfStale()` ni a `getTimeline()`.
-keep class com.phonelogapp.collector.PhoneLogCollectorModule { *; }
-keep class com.phonelogapp.collector.PhoneLogCollectorPackage { *; }
-keep class com.phonelogapp.expansion.ExpansionModule { *; }

# Las anotaciones son lo que RN usa para descubrir los métodos expuestos; si se borran,
# el módulo queda sin métodos aunque la clase sobreviva.
-keepclassmembers class * {
    @com.facebook.react.bridge.ReactMethod *;
}
-keep @com.facebook.react.module.annotations.ReactModule class * { *; }

# ── Núcleo canónico ──────────────────────────────────────────────────────────
#
# `phonelog-core` se compila dentro del APK (ADR-0006). Sus `record` se leen por
# accesores desde `CoreWire` y desde el almacén; renombrarlos no rompería nada hoy, pero
# conservarlos mantiene legibles los informes de fallo y protege de que una futura
# serialización por nombre deje de funcionar en silencio.
-keep class com.phonelog.core.model.** { *; }
-keep class com.phonelog.core.diff.** { *; }
-keep class com.phonelog.core.capability.** { *; }

# ── WorkManager ──────────────────────────────────────────────────────────────
#
# Android crea el worker por su nombre de clase, leído de la base de datos de WorkManager.
# Si R8 lo renombra, las capturas periódicas dejan de ejecutarse tras actualizar la app, y
# el historial se queda con huecos sin ninguna señal de error.
-keep class com.phonelogapp.collector.work.CaptureWorker { *; }
-keep class * extends androidx.work.Worker { *; }
-keep class * extends androidx.work.ListenableWorker { *; }

# WorkManager guarda su cola en una base Room y crea `WorkDatabase_Impl` por reflexión, con
# el constructor vacío. La regla que trae Room conserva la clase pero no sus miembros, y R8
# en modo completo borra ese constructor: la app se cerraba al abrirse, antes de pintar nada
# (NoSuchMethodException en androidx.startup, visto en un teléfono el 15-12-2026).
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# ── SQLite ───────────────────────────────────────────────────────────────────
#
# El almacén no usa reflexión, pero sí nombres de columna en cadenas. Se conservan las
# clases del almacén para que un stacktrace de producción siga siendo interpretable.
-keep class com.phonelogapp.collector.store.** { *; }

# ── Diagnóstico ──────────────────────────────────────────────────────────────
#
# Sin esto, un fallo en release llega sin número de línea y deja de poder investigarse.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
