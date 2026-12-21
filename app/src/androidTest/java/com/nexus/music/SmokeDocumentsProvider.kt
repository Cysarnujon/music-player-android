package com.nexus.music

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsProvider
import java.io.File

/** Minimal test-only SAF provider that lazily seeds one writable WAV document. */
internal class SmokeDocumentsProvider : DocumentsProvider() {
    override fun onCreate(): Boolean = true

    override fun queryRoots(projection: Array<out String>?): Cursor {
        val columns = projection?.let { source -> Array(source.size) { source[it] } } ?: ROOT_COLUMNS
        return MatrixCursor(columns).apply {
            addRow(columns.map { column ->
                when (column) {
                    DocumentsContract.Root.COLUMN_ROOT_ID -> ROOT_ID
                    DocumentsContract.Root.COLUMN_DOCUMENT_ID -> ROOT_ID
                    DocumentsContract.Root.COLUMN_TITLE -> "Smoke test documents"
                    DocumentsContract.Root.COLUMN_FLAGS -> DocumentsContract.Root.FLAG_LOCAL_ONLY
                    DocumentsContract.Root.COLUMN_MIME_TYPES -> "audio/*"
                    DocumentsContract.Root.COLUMN_AVAILABLE_BYTES -> ensureFixture().parentFile?.usableSpace ?: 0L
                    else -> null
                }
            }.toTypedArray())
        }
    }

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor {
        val columns = projection?.let { source -> Array(source.size) { source[it] } } ?: DOCUMENT_COLUMNS
        return MatrixCursor(columns).apply { addRow(documentRow(documentId, columns)) }
    }

    override fun queryChildDocuments(
        parentDocumentId: String,
        projection: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val columns = projection?.let { source -> Array(source.size) { source[it] } } ?: DOCUMENT_COLUMNS
        return MatrixCursor(columns).apply {
            if (parentDocumentId == ROOT_ID) addRow(documentRow(DOCUMENT_ID, columns))
        }
    }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String =
        error("The smoke provider exposes only its pre-created audio document.")

    override fun deleteDocument(documentId: String) {
        require(documentId == DOCUMENT_ID)
        fixtureFile().delete()
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        require(documentId == DOCUMENT_ID)
        return ParcelFileDescriptor.open(ensureFixture(), ParcelFileDescriptor.parseMode(mode))
    }

    private fun documentRow(documentId: String, columns: Array<String>): Array<Any?> {
        val isRoot = documentId == ROOT_ID
        val file = ensureFixture()
        return columns.map { column ->
            when (column) {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID -> documentId
                DocumentsContract.Document.COLUMN_MIME_TYPE ->
                    if (isRoot) DocumentsContract.Document.MIME_TYPE_DIR else "audio/wav"
                DocumentsContract.Document.COLUMN_DISPLAY_NAME -> if (isRoot) "Smoke" else FILE_NAME
                DocumentsContract.Document.COLUMN_LAST_MODIFIED -> if (isRoot) 0L else file.lastModified()
                DocumentsContract.Document.COLUMN_FLAGS ->
                    if (isRoot) 0 else (
                        DocumentsContract.Document.FLAG_SUPPORTS_WRITE or
                            DocumentsContract.Document.FLAG_SUPPORTS_DELETE
                        )
                DocumentsContract.Document.COLUMN_SIZE -> if (isRoot) 0L else file.length()
                else -> null
            }
        }.toTypedArray()
    }

    private fun fixtureFile(): File = File(requireNotNull(context).cacheDir, FILE_NAME)

    private fun ensureFixture(): File = fixtureFile().apply {
        if (!exists()) {
            parentFile?.mkdirs()
            writeBytes(SmokeAudio.wavBytes())
        }
    }

    companion object {
        const val AUTHORITY = "com.nexus.music.smoke-test-documents"
        const val ROOT_ID = "root"
        const val DOCUMENT_ID = "writable-audio"
        const val FILE_NAME = "saf-smoke.wav"

        private val ROOT_COLUMNS = arrayOf(
            DocumentsContract.Root.COLUMN_ROOT_ID,
            DocumentsContract.Root.COLUMN_DOCUMENT_ID,
            DocumentsContract.Root.COLUMN_TITLE,
            DocumentsContract.Root.COLUMN_FLAGS,
            DocumentsContract.Root.COLUMN_MIME_TYPES,
            DocumentsContract.Root.COLUMN_AVAILABLE_BYTES
        )
        private val DOCUMENT_COLUMNS = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_FLAGS,
            DocumentsContract.Document.COLUMN_SIZE
        )
    }
}
