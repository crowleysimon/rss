package com.crowleysimon.rss.feed

import android.content.ContentResolver
import android.net.Uri
import com.crowleysimon.rss.network.BoundedText
import java.io.InputStream
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shared, bounded OPML boundary for every picker/navigation destination. */
class OpmlFileReader @Inject constructor() {
    suspend fun read(resolver: ContentResolver, uri: Uri): String = withContext(Dispatchers.IO) {
        val input = resolver.openInputStream(uri) ?: throw java.io.IOException("Could not read file")
        readText(input)
    }

    /** Visible to deterministic boundary tests; production reads use the bounded resolver path. */
    suspend fun readText(input: InputStream, maxBytes: Long = MAX_DOCUMENT_BYTES): String =
        BoundedText.read(input, maxBytes, description = "OPML document")

    companion object {
        const val MAX_DOCUMENT_BYTES: Long = 1024L * 1024
    }
}
