package com.phonelogapp.expansion

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.core.app.NotificationManagerCompat
import com.phonelog.core.expansion.RiskEngine
import com.phonelogapp.collector.CapturePreferences
import com.phonelogapp.collector.store.SnapshotRepository
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * Lee lo que Android deja ver de cada paquete y se lo da a [RiskEngine], que es quien opina.
 *
 * Guarda lo observado para poder decir **qué cambió** desde el análisis anterior: un permiso
 * delicado que aparece, una firma distinta, un servicio de accesibilidad recién activado. Las
 * simples actualizaciones no se anotan aquí; ya están en el historial.
 */
internal class SecurityGuardian(
    private val context: Context,
    private val repository: SnapshotRepository,
    private val preferences: CapturePreferences,
) {
    private val pm = context.packageManager
    private val engine = RiskEngine()

    /** Accesos que se activan en Ajustes y no figuran entre los permisos concedidos. */
    private class SpecialAccess(
        val accessibility: Set<String>,
        val notifications: Set<String>,
        val admins: Set<String>,
        val unreadable: List<String>,
    )

    @Synchronized
    fun scan(): JSONObject {
        val saved = JSONObject(preferences.extension("security"))
        val previous = saved.optJSONObject("packages") ?: JSONObject()
        val firstScan = previous.length() == 0
        val access = specialAccess()
        val labels = repository.knownLabels()
        val latest = JSONObject()
        val history = saved.optJSONArray("history") ?: JSONArray()
        val apps = ArrayList<JSONObject>()
        val failures = JSONArray(access.unreadable)
        val raised = JSONArray()

        for (info in installedPackages()) {
            try {
                val old = previous.optJSONObject(info.packageName)
                val observed = observe(info, old, access, labels)
                val risk = engine.assess(observed.facts)
                val rules = risk.evidence().map { it.rule() }
                latest.put(info.packageName, observed.baseline.put("score", risk.score()).put("rules", JSONArray(rules)))
                // Sin análisis anterior no hay cambio que contar, solo una referencia.
                if (!firstScan) {
                    change(observed, old, risk, rules)?.let { entry ->
                        history.put(entry)
                        if (entry.getBoolean("raised")) raised.put(entry)
                    }
                }
                apps.add(wire(observed, risk))
            } catch (error: Exception) {
                failures.put("${info.packageName}: ${error.javaClass.simpleName}")
            }
        }

        val kept = JSONArray()
        for (index in maxOf(0, history.length() - MAX_HISTORY) until history.length()) {
            // Las entradas antiguas guardaban el estado completo dos veces; basta con el texto.
            kept.put(history.getJSONObject(index).apply { remove("before"); remove("after") })
        }
        preferences.saveExtension(
            "security",
            JSONObject().put("at", Instant.now().toString()).put("packages", latest).put("history", kept).toString(),
        )
        return JSONObject()
            .put("apps", JSONArray(apps.sortedByDescending { it.getInt("score") }))
            .put("history", kept).put("failures", failures).put("raised", raised)
            .put(
                "message",
                "Evaluación de riesgos de paquetes visibles; no es un antivirus. Cada señal es un hecho " +
                    "comprobable en Ajustes, no una acusación.",
            )
    }

    /** Cuándo se hizo el último análisis, o `null`. */
    fun lastScan(): Instant? = JSONObject(preferences.extension("security")).optString("at")
        .takeIf { it.isNotEmpty() }?.let { runCatching { Instant.parse(it) }.getOrNull() }

    private class Observed(
        val info: PackageInfo,
        val label: String,
        val facts: RiskEngine.Facts,
        val declared: List<String>,
        val signers: List<String>,
        val source: String,
        val baseline: JSONObject,
    )

    private fun observe(
        info: PackageInfo,
        old: JSONObject?,
        access: SpecialAccess,
        labels: Map<String, Pair<Long?, String>>,
    ): Observed {
        val name = info.packageName
        val app = info.applicationInfo
        val flags = app?.flags ?: 0
        val declared = info.requestedPermissions?.toList() ?: emptyList()
        val granted = declared.filterIndexed { index, _ ->
            ((info.requestedPermissionsFlags?.getOrNull(index) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
        }.toSet()
        val installer = installerOf(name)
        val source = packageSource(name)
        val signers = signersOf(info)
        val version = versionOf(info)

        val oldSigners = old?.optJSONArray("signers").strings()
        val lineage = if (Build.VERSION.SDK_INT >= 28) {
            info.signingInfo?.signingCertificateHistory?.map { ArchiveCodec.digest(it.toByteArray()) } ?: emptyList()
        } else {
            emptyList()
        }
        val signatureChanged = oldSigners.isNotEmpty() && signers.isNotEmpty() &&
            oldSigners != signers && !oldSigners.all { it in lineage }
        val oldGranted = old?.optJSONArray("granted").strings().toSet()

        val facts = RiskEngine.Facts(
            granted,
            installer,
            signatureChanged,
            flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0,
            origin(source, installer),
            name in access.accessibility,
            name in access.notifications,
            name in access.admins,
            "android.permission.SYSTEM_ALERT_WINDOW" in declared && canDrawOverlays(name, app?.uid),
            flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            app?.targetSdkVersion ?: 0,
            if (old == null) emptySet() else (granted - oldGranted).filterTo(HashSet()) { it in RiskEngine.SENSITIVE },
        )
        // `loadLabel` abre el APK de cada paquete: solo si el historial no conoce ya el nombre.
        val known = labels[name]
        val label = known?.takeIf { it.first == version }?.second
            ?: app?.loadLabel(pm)?.toString() ?: known?.second ?: name
        val baseline = JSONObject().put("version", version).put("signers", JSONArray(signers))
            .put("granted", JSONArray(granted.sorted())).put("installer", installer ?: JSONObject.NULL)
        return Observed(info, label, facts, declared, signers, sourceLabel(source), baseline)
    }

    /** Qué cambió en la evaluación de una app, en frases; `null` si nada relevante. */
    private fun change(observed: Observed, old: JSONObject?, risk: RiskEngine.Assessment, rules: List<String>): JSONObject? {
        val before = old?.optInt("score", -1) ?: 0
        val oldRules = old?.optJSONArray("rules").strings()
        val details = ArrayList<String>()
        if (old == null) {
            if (risk.score() == 0) return null
            details.add("App nueva con señales: ${rules.joinToString(", ")}.")
        } else {
            val granted = observed.facts.granted()
            val oldGranted = old.optJSONArray("granted").strings().toSet()
            val lost = (oldGranted - granted).filter { it in RiskEngine.SENSITIVE }
            if (observed.facts.gained().isNotEmpty()) details.add("Obtuvo ${shortNames(observed.facts.gained())}.")
            if (lost.isNotEmpty()) details.add("Perdió ${shortNames(lost)}.")
            val oldInstaller = old.optString("installer").takeUnless { old.isNull("installer") || it.isEmpty() }
            if (oldInstaller != observed.facts.installer()) {
                details.add("Instalador: ${oldInstaller ?: "no observable"} → ${observed.facts.installer() ?: "no observable"}.")
            }
            // Los análisis de la versión anterior no guardaban las reglas: no se comparan.
            if (before >= 0) {
                val appeared = rules - oldRules.toSet() - setOf("NEW_SENSITIVE")
                val resolved = oldRules - rules.toSet() - setOf("NEW_SENSITIVE")
                if (appeared.isNotEmpty()) details.add("Señales nuevas: ${appeared.joinToString(", ")}.")
                if (resolved.isNotEmpty()) details.add("Ya no aplican: ${resolved.joinToString(", ")}.")
            }
        }
        if (details.isEmpty()) return null
        val oldLevel = if (before < 0) null else RiskEngine.level(before)
        return JSONObject().put("at", Instant.now().toString()).put("packageName", observed.info.packageName)
            .put("label", observed.label).put("detail", details.joinToString(" "))
            .put("levelBefore", oldLevel ?: JSONObject.NULL).put("levelAfter", risk.level())
            .put("raised", risk.score() >= PRIORITY && before in 0 until PRIORITY)
    }

    private fun wire(observed: Observed, risk: RiskEngine.Assessment) = JSONObject()
        .put("packageName", observed.info.packageName).put("label", observed.label)
        .put("level", risk.level()).put("score", risk.score()).put("uncertainty", risk.uncertainty())
        .put("system", observed.facts.system())
        .put("evidence", JSONArray().apply {
            risk.evidence().forEach {
                put(
                    JSONObject().put("rule", it.rule()).put("detail", it.detail())
                        .put("recommendation", it.recommendation()).put("action", it.action().name.lowercase()),
                )
            }
        })
        .put("declared", JSONArray(observed.declared)).put("granted", JSONArray(observed.facts.granted().sorted()))
        .put("installer", observed.facts.installer() ?: JSONObject.NULL).put("signers", JSONArray(observed.signers))
        .put("packageSource", observed.source).put("version", observed.info.versionName ?: JSONObject.NULL)

    // ── Lecturas de Android ───────────────────────────────────────────────────

    @Suppress("DEPRECATION")
    private fun installedPackages(): List<PackageInfo> = pm.getInstalledPackages(
        PackageManager.GET_PERMISSIONS or
            if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES,
    )

    private fun specialAccess(): SpecialAccess {
        val unreadable = ArrayList<String>()
        fun read(what: String, block: () -> Set<String>): Set<String> = try {
            block()
        } catch (error: Exception) {
            unreadable.add("$what: no observable (${error.javaClass.simpleName})")
            emptySet()
        }
        return SpecialAccess(
            read("Servicios de accesibilidad") {
                context.getSystemService(AccessibilityManager::class.java)
                    .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                    .mapNotNullTo(HashSet()) { it.resolveInfo?.serviceInfo?.packageName }
            },
            read("Acceso a notificaciones") { NotificationManagerCompat.getEnabledListenerPackages(context) },
            read("Administradores del dispositivo") {
                context.getSystemService(DevicePolicyManager::class.java).activeAdmins
                    ?.mapTo(HashSet()) { it.packageName } ?: emptySet()
            },
            unreadable,
        )
    }

    @Suppress("DEPRECATION")
    private fun canDrawOverlays(packageName: String, uid: Int?): Boolean = uid != null && try {
        context.getSystemService(AppOpsManager::class.java)
            .checkOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, uid, packageName) == AppOpsManager.MODE_ALLOWED
    } catch (error: SecurityException) {
        false
    }

    @Suppress("DEPRECATION")
    private fun installerOf(packageName: String): String? = try {
        if (Build.VERSION.SDK_INT >= 30) {
            pm.getInstallSourceInfo(packageName).installingPackageName
        } else {
            pm.getInstallerPackageName(packageName)
        }
    } catch (error: Exception) {
        null
    }

    private fun packageSource(packageName: String): Int? = if (Build.VERSION.SDK_INT >= 33) {
        runCatching { pm.getInstallSourceInfo(packageName).packageSource }.getOrNull()
    } else {
        null
    }

    private fun sourceLabel(source: Int?): String = when (source) {
        null -> "no observable en esta versión de Android"
        PackageInstaller.PACKAGE_SOURCE_STORE -> "tienda, según el instalador"
        PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE -> "archivo local, según el instalador"
        PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE -> "archivo descargado, según el instalador"
        PackageInstaller.PACKAGE_SOURCE_OTHER -> "otra fuente, según el instalador"
        else -> "no especificada"
    }

    private fun origin(source: Int?, installer: String?): RiskEngine.Origin = when {
        source == PackageInstaller.PACKAGE_SOURCE_STORE -> RiskEngine.Origin.STORE
        source == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE ||
            source == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE -> RiskEngine.Origin.FILE
        // El instalador del sistema solo aparece cuando alguien abrió un APK a mano.
        installer?.endsWith("packageinstaller") == true -> RiskEngine.Origin.FILE
        source == PackageInstaller.PACKAGE_SOURCE_OTHER -> RiskEngine.Origin.OTHER
        else -> RiskEngine.Origin.UNKNOWN
    }

    @Suppress("DEPRECATION")
    private fun signersOf(info: PackageInfo): List<String> =
        (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)
            ?.map { ArchiveCodec.digest(it.toByteArray()) }?.sorted() ?: emptyList()

    @Suppress("DEPRECATION")
    private fun versionOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private fun shortNames(permissions: Collection<String>) =
        permissions.map { it.substringAfterLast('.') }.sorted().joinToString(", ")

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else (0 until length()).map(::getString)

    private companion object {
        const val MAX_HISTORY = 100

        /** La misma frontera que `RiskEngine.level`. */
        const val PRIORITY = 4
    }
}
