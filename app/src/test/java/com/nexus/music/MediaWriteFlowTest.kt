package com.nexus.music

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaWriteFlowTest {
    @Test
    fun api29RequiresConsentOnlyForRecoverableMediaStoreFailure() {
        assertTrue(
            mediaWriteConsentPath(29, true, true, true) ==
                MediaWriteConsentPath.RECOVERABLE_API_29
        )
        assertTrue(mediaWriteConsentPath(29, true, false, true) == null)
        assertTrue(mediaWriteConsentPath(29, false, true, true) == null)
        assertTrue(mediaWriteConsentPath(28, true, true, true) == null)
    }

    @Test
    fun minSdkRangeNeverRoutesToMediaStoreConsent() {
        for (apiLevel in 24..28) {
            assertTrue(mediaWriteConsentPath(apiLevel, true, true, true) == null)
            assertTrue(mediaWriteConsentPath(apiLevel, true, false, true) == null)
        }
    }

    @Test
    fun api30AndNewerUseWriteRequestOnlyAfterMediaStoreSecurityFailure() {
        assertTrue(
            mediaWriteConsentPath(30, true, false, true) ==
                MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS
        )
        assertTrue(
            mediaWriteConsentPath(35, true, true, true) ==
                MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS
        )
        assertTrue(mediaWriteConsentPath(30, true, false, false) == null)
        assertTrue(mediaWriteConsentPath(30, false, false, true) == null)
    }

    @Test
    fun permissionResultDistinguishesGrantFromCancellation() {
        assertTrue(mediaWritePermissionGranted(resultCode = 1, resultOk = 1))
        assertFalse(mediaWritePermissionGranted(resultCode = 0, resultOk = 1))
    }

    @Test
    fun readBackVerificationComparesAllBytes() {
        val expected = File.createTempFile("media-write-expected", ".bin")
        val matching = File.createTempFile("media-write-matching", ".bin")
        val different = File.createTempFile("media-write-different", ".bin")
        try {
            expected.writeBytes(byteArrayOf(1, 2, 3, 4))
            matching.writeBytes(byteArrayOf(1, 2, 3, 4))
            different.writeBytes(byteArrayOf(1, 2, 3, 5))
            assertTrue(filesHaveSameSha256(expected, matching))
            assertFalse(filesHaveSameSha256(expected, different))
        } finally {
            expected.delete()
            matching.delete()
            different.delete()
        }
    }
}
