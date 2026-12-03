package com.crowleysimon.rss.reader

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class PinResult(val pinned: Int, val failed: Int)

@Singleton
open class PinnedImageStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {
    open suspend fun pin(articleId: String, urls: List<String>): PinResult = withContext(Dispatchers.IO) {
        cleanTempFiles(directoryFor(articleId))
        var pinned = 0
        var failed = 0
        for (url in urls.distinct()) {
            val target = fileFor(articleId, url)
            if (target.isFile) continue
            if (download(url, target)) pinned++ else failed++
        }
        PinResult(pinned, failed)
    }

    open fun localFile(articleId: String, url: String): File? =
        fileFor(articleId, url).takeIf { it.isFile }

    open suspend fun remove(articleId: String) {
        withContext(Dispatchers.IO) { directoryFor(articleId).deleteRecursively() }
    }

    open suspend fun sweep(validArticleIds: Set<String>) = withContext(Dispatchers.IO) {
        rootDir().listFiles()?.forEach { directory ->
            if (directory.isDirectory) {
                if (directory.name !in validArticleIds) {
                    directory.deleteRecursively()
                } else {
                    cleanTempFiles(directory)
                }
            }
        }
    }

    private fun cleanTempFiles(directory: File) {
        directory.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".tmp")) file.delete()
        }
    }

    private fun download(url: String, target: File): Boolean = runCatching {
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use false
            val bytes = response.body.byteStream().use { it.readNBytes((MAX_IMAGE_BYTES + 1).toInt()) }
            if (bytes.size > MAX_IMAGE_BYTES) return@use false
            target.parentFile?.mkdirs()
            val temp = File(target.parentFile, "${target.name}.${UUID.randomUUID()}.tmp")
            temp.writeBytes(bytes)
            if (!temp.renameTo(target)) {
                temp.delete()
                return@use false
            }
            true
        }
    }.getOrDefault(false)

    private fun rootDir(): File = File(context.filesDir, "pinned")

    private fun directoryFor(articleId: String): File = File(rootDir(), articleId)

    private fun fileFor(articleId: String, url: String): File =
        File(directoryFor(articleId), sha256(url))

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    companion object {
        const val MAX_IMAGE_BYTES = 5L * 1024 * 1024
    }
}
