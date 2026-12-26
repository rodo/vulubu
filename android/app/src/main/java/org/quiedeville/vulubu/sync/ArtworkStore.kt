package org.quiedeville.vulubu.sync

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.quiedeville.vulubu.data.local.WorkDao

/**
 * Copies the artwork of my entries into the app's internal storage, so that
 * it stays available offline even after Coil's cache is purged (§ 6.3).
 * Artwork URLs are immutable (content hash), so the copy never goes stale.
 */
class ArtworkStore(
    private val dir: File,
    private val works: WorkDao,
    private val http: OkHttpClient
) {
    suspend fun copyMissing() = withContext(Dispatchers.IO) {
        dir.mkdirs()
        for (work in works.missingLocalArtwork()) {
            val url = work.artworkUrl ?: continue
            val file = File(dir, sha1(url) + ".webp")
            if (!file.exists()) {
                val ok = runCatching {
                    http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                        if (!response.isSuccessful) return@use false
                        val tmp = File(dir, file.name + ".tmp")
                        tmp.outputStream().use { response.body.byteStream().copyTo(it) }
                        tmp.renameTo(file)
                    }
                }.getOrDefault(false)
                if (!ok) continue
            }
            works.setLocalArtwork(work.id, file.absolutePath)
        }
    }

    private fun sha1(text: String) = MessageDigest.getInstance("SHA-1").digest(text.toByteArray())
        .joinToString("") { "%02x".format(it) }
}
