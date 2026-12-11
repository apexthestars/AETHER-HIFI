package com.aether.hifi.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class ScannedFile(val uri: Uri, val name: String, val sizeBytes: Long, val lastModified: Long)

/** Audio container kinds AETHER reads in Phase 2. DSD (dsf/dff) is not handled yet. */
internal enum class AudioKind(val extensions: Set<String>) {
    Flac(setOf("flac")),
    Wav(setOf("wav", "wave")),
    Aiff(setOf("aif", "aiff")),
    Mp3(setOf("mp3")),
    AacAdts(setOf("aac")),
    Mp4Audio(setOf("m4a", "mp4", "m4b")),
    Ogg(setOf("ogg", "oga")),
    Opus(setOf("opus"));

    companion object {
        fun fromFileName(name: String): AudioKind? {
            val ext = name.substringAfterLast('.', "").lowercase()
            return entries.firstOrNull { ext in it.extensions }
        }
    }
}

/** Walks a Storage Access Framework tree and reports every supported audio file. */
internal class FolderScanner(private val resolver: ContentResolver) {

    suspend fun scan(treeUri: Uri, onFile: suspend (ScannedFile) -> Unit) {
        val pending = ArrayDeque<String>()
        pending.addLast(DocumentsContract.getTreeDocumentId(treeUri))

        while (pending.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val parentId = pending.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
            val files = mutableListOf<ScannedFile>()

            resolver.query(
                childrenUri,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE,
                    DocumentsContract.Document.COLUMN_LAST_MODIFIED,
                ),
                null, null, null,
            )?.use { c ->
                val idCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                while (c.moveToNext()) {
                    val docId = c.getString(idCol) ?: continue
                    val name = c.getString(nameCol) ?: continue
                    if (c.getString(mimeCol) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        pending.addLast(docId)
                    } else if (AudioKind.fromFileName(name) != null) {
                        files += ScannedFile(
                            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                            name = name,
                            sizeBytes = if (c.isNull(sizeCol)) 0L else c.getLong(sizeCol),
                            lastModified = if (c.isNull(modCol)) 0L else c.getLong(modCol),
                        )
                    }
                }
            }
            // Cursor is closed before the slow per-file probing starts.
            for (f in files) onFile(f)
        }
    }
}
