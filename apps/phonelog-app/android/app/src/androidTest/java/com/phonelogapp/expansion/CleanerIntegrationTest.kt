package com.phonelogapp.expansion

import android.content.ContentValues
import android.content.ContextWrapper
import android.os.Build
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CleanerIntegrationTest {
    @Test fun duplicateHashesAreVerifiedAndOnlyScannedIdsAreAccepted() {
        assumeTrue(Build.VERSION.SDK_INT >= 29)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val uris = (1..2).map { index -> requireNotNull(resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "phonelog-fixture-${System.nanoTime()}-$index.txt")
            put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download")
        })) }
        try {
            uris.forEach { resolver.openOutputStream(it)!!.use { stream -> stream.write("fixture-only".toByteArray()) } }
            val cleaner = AuthorizedCleaner(context)
            val report = cleaner.scan(uris, false) { _, _, _ -> }
            assertEquals(2, report.getJSONArray("files").length())
            assertEquals(12L, report.getLong("duplicateBytes"))
            val files = report.getJSONArray("files")
            assertEquals(files.getJSONObject(0).getInt("group"), files.getJSONObject(1).getInt("group"))
            assertEquals("solo una de las dos es la copia", 1, (0..1).count { files.getJSONObject(it).getBoolean("duplicate") })
            try { cleaner.selected(JSONArray().put("not-authorized").toString()); fail("Unknown IDs must be rejected") } catch (_: IllegalArgumentException) { }
            assertEquals(2, cleaner.selected(JSONArray().put(files.getJSONObject(0).getString("id")).put(files.getJSONObject(1).getString("id")).toString()).size)
        } finally { uris.forEach { resolver.delete(it, null, null) } }
    }
    @Test fun ownCacheCleaningPreservesFilesOutsideTheChosenCacheRoot() {
        val real = InstrumentationRegistry.getInstrumentation().targetContext
        val cache = File(real.cacheDir, "cleaner-test-${System.nanoTime()}").apply { mkdirs() }
        val historyFixture = File(real.filesDir, "cleaner-history-test-${System.nanoTime()}").apply { writeText("keep") }
        val isolatedContext = object : ContextWrapper(real) { override fun getCacheDir() = cache }
        try {
            File(cache, "temporary.txt").writeText("temporary")
            val result = AuthorizedCleaner(isolatedContext).clearCache()
            assertEquals(9L, result.getLong("bytes")); assertEquals(0, result.getInt("failures"))
            assertEquals("keep", historyFixture.readText()); assertTrue(cache.listFiles()!!.isEmpty())
        } finally { cache.deleteRecursively(); historyFixture.delete() }
    }
}
