package com.phonelogapp.collector

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.IOException

/**
 * Los iconos reales de las aplicaciones, en una caché de disco propia.
 *
 * El nombre del fichero lleva la versión y la fecha de actualización: cuando una app cambia, su
 * fichero antiguo deja de coincidir y se sustituye solo. No hay nada que invalidar a mano, y la
 * caché puede borrarse en cualquier momento sin perder datos.
 *
 * A JavaScript solo viaja la ruta: la imagen la decodifica y la guarda en memoria el componente
 * `Image`, fuera del hilo de la interfaz.
 */
internal class AppIcons(private val context: Context) {
    private val folder = File(context.cacheDir, "app-icons")

    /** Rutas de los paquetes instalados y visibles; los demás no aparecen en el resultado. */
    fun uris(packages: List<String>): Map<String, String> {
        val result = HashMap<String, String>()
        for (name in packages) {
            file(name)?.let { result[name] = Uri.fromFile(it).toString() }
        }
        return result
    }

    private fun file(packageName: String): File? {
        // El nombre acaba en una ruta: solo lo que puede ser un paquete.
        if (!PACKAGE.matches(packageName)) return null
        val info = try {
            context.packageManager.getPackageInfo(packageName, 0)
        } catch (missing: PackageManager.NameNotFoundException) {
            return null
        }
        val file = File(folder, "$packageName-${versionOf(info)}-${info.lastUpdateTime}.webp")
        if (file.length() > 0) return file
        return try {
            folder.mkdirs()
            folder.listFiles { old -> old.name.startsWith("$packageName-") }?.forEach { it.delete() }
            val temporary = File(folder, "${file.name}.tmp")
            val bitmap = draw(packageName)
            temporary.outputStream().use { bitmap.compress(format(), QUALITY, it) }
            bitmap.recycle()
            // Renombrar al final: un corte a mitad no deja un icono a medias con nombre de bueno.
            file.takeIf { temporary.renameTo(it) }
        } catch (error: IOException) {
            null // sin espacio en disco la interfaz usa su reserva
        }
    }

    private fun draw(packageName: String): Bitmap {
        val icon = context.packageManager.getApplicationIcon(packageName)
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, SIZE, SIZE)
        icon.draw(Canvas(bitmap))
        return bitmap
    }

    @Suppress("DEPRECATION")
    private fun format() =
        if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP

    @Suppress("DEPRECATION")
    private fun versionOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()

    private companion object {
        /** 52 dp, el mayor tamaño que se pinta, a 2,75x: nítido sin guardar el original. */
        const val SIZE = 144
        const val QUALITY = 90
        val PACKAGE = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*")
    }
}
