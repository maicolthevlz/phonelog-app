package com.phonelogapp.collector.store

import android.content.Context
import com.phonelog.core.capability.Capability
import com.phonelog.core.capability.CapabilityId
import com.phonelog.core.capability.CapabilityRegistry
import com.phonelog.core.capability.CapabilityState
import com.phonelog.core.model.AppEntry
import com.phonelog.core.model.BatteryInfo
import com.phonelog.core.model.Capabilities
import com.phonelog.core.model.Confidence
import com.phonelog.core.model.DeviceState
import com.phonelog.core.model.MemoryInfo
import com.phonelog.core.model.Observation
import com.phonelog.core.model.PackageVisibility
import com.phonelog.core.model.Snapshot
import com.phonelog.core.model.StorageInfo
import java.time.Instant

/**
 * Material de apoyo para las pruebas instrumentadas del almacén.
 *
 * **Aislamiento.** Todas las pruebas abren su propia base con un nombre único
 * ([uniqueDatabaseName]) y la borran al terminar. El historial real del teléfono
 * (`phonelog.db`) no se toca nunca: ni se lee, ni se escribe, ni se borra.
 */
object StoreFixtures {

    /** Un nombre por prueba, para que dos que corran seguidas no se pisen. */
    fun uniqueDatabaseName(tag: String): String =
        "test-$tag-${System.nanoTime()}.db"

    /**
     * Identificador con **la misma forma que los de producción**.
     *
     * `CaptureService` los genera como `snp_2026-11-19T14-17-20Z`: 24 caracteres. Importa
     * para medir, porque ese texto se repite en cada enlace de `snapshot_app` —una vez por
     * aplicación y captura— y es una parte grande de lo que ocupa el historial.
     *
     * Las primeras versiones de estos benchmarks usaban `snp_123`, de 7 caracteres, y por
     * eso daban un tamaño bastante menor que el real.
     */
    fun realisticId(index: Int): String {
        val base = Instant.parse("2026-01-01T00:00:00Z").plusSeconds(index.toLong() * 21_600L)
        return "snp_" + base.toString().replace(":", "-").removeSuffix("Z") + "Z"
    }

    fun deleteDatabase(context: Context, name: String) {
        context.applicationContext.deleteDatabase(name)
    }

    /**
     * Una captura con [appCount] aplicaciones.
     *
     * @param usedApps cuántas de ellas tienen uso en primer plano. El resto queda igual
     *     entre capturas, que es justo lo que v2 deduplica: en el teléfono real solo 2 de
     *     255 aplicaciones tenían uso entre dos capturas consecutivas.
     * @param storageShift desplaza el tamaño de todas las aplicaciones, para fabricar
     *     capturas en las que **sí** cambia todo y comprobar que entonces no se deduplica.
     */
    fun snapshot(
        id: String,
        capturedAt: Instant,
        appCount: Int = 10,
        usedApps: Int = 0,
        storageShift: Long = 0L,
        freeBytes: Long = 21_000_000_000L,
    ): Snapshot = Snapshot(
        "1.0",
        id,
        capturedAt,
        DeviceState(
            "samsung",
            "SM-A145M",
            "15",
            35,
            "2026-05-05",
            StorageInfo(115_488_063_488L, freeBytes),
            MemoryInfo(3_862_319_104L, 1_290_493_952L, false),
            BatteryInfo(53, true, null),
        ),
        Capabilities(true, true, PackageVisibility.FILTERED),
        (0 until appCount).map { index ->
            AppEntry(
                "com.example.app$index",
                "App $index",
                "1.$index",
                index.toLong(),
                Instant.ofEpochMilli(1_640_995_200_000L),
                Instant.ofEpochMilli(1_700_000_000_000L + index),
                100_000_000L + index * 1_000L + storageShift,
                20_000_000L + index.toLong(),
                5_000_000L + index.toLong(),
                // Solo las primeras `usedApps` tienen uso, y depende del instante de la
                // captura para que cambie entre una y otra.
                if (index < usedApps) capturedAt.toEpochMilli() % 100_000L else null,
                if (index < usedApps) capturedAt else null,
            )
        },
        listOf(
            Observation(
                "device.storage.freeBytes",
                "StatFs",
                Confidence.ALTA,
                "Medición directa en el instante de la captura.",
            ),
        ),
    )

    /** Registro de capacidades con los seis estados resueltos a «disponible». */
    fun registry(): CapabilityRegistry = CapabilityRegistry.of(
        CapabilityId.values().map { id ->
            Capability(id, CapabilityState.AVAILABLE, "Comprobada y disponible.", 35)
        },
    )
}
