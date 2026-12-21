package com.nexus.music

import java.io.File
import java.security.MessageDigest

/** The only write-consent paths supported by the metadata editor. */
internal enum class MediaWriteConsentPath {
    RECOVERABLE_API_29,
    MEDIASTORE_REQUEST_API_30_PLUS
}

/**
 * Classifies a failed write without assuming that every MediaStore URI needs
 * consent. SAF and non-security failures are never routed to MediaStore consent.
 */
internal fun mediaWriteConsentPath(
    apiLevel: Int,
    isMediaStoreUri: Boolean,
    isRecoverableSecurityException: Boolean,
    isSecurityException: Boolean
): MediaWriteConsentPath? = when {
    !isMediaStoreUri -> null
    apiLevel == 29 && isRecoverableSecurityException -> MediaWriteConsentPath.RECOVERABLE_API_29
    apiLevel >= 30 && isSecurityException -> MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS
    else -> null
}

internal fun mediaWritePermissionGranted(resultCode: Int, resultOk: Int): Boolean =
    resultCode == resultOk

/** Compare complete file contents, not provider-reported sizes, which may be unknown. */
internal fun filesHaveSameSha256(first: File, second: File): Boolean {
    fun digest(file: File): ByteArray {
        val messageDigest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                messageDigest.update(buffer, 0, count)
            }
        }
        return messageDigest.digest()
    }
    return MessageDigest.isEqual(digest(first), digest(second))
}
