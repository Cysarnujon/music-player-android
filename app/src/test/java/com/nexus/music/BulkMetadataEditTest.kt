package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BulkMetadataEditTest {
    private data class FakeTrack(val id: Long, val title: String)

    @Test
    fun defaultPlanDoesNotChangeAnyField() {
        val changes = BulkMetadataChanges()

        assertTrue(changes.isEmpty)
        assertTrue(changes.summaryLines().isEmpty())
        assertTrue(changes.fieldsToWrite().isEmpty())
        assertEquals("Álbum atual", changes.album.applyTo("Álbum atual"))
        assertEquals("Compositor atual", changes.composer.applyTo("Compositor atual"))
    }

    @Test
    fun bulkSelectionContainsOnlySelectedAvailableTracksInLibraryOrder() {
        val available = listOf(FakeTrack(11, "A"), FakeTrack(22, "B"), FakeTrack(33, "C"))

        assertEquals(
            listOf(11L, 33L),
            selectBulkItems(available, setOf(33L, 11L, 99L)) { it.id }.map { it.id }
        )
    }

    @Test
    fun settingOneFieldLeavesEveryUnselectedFieldUnchanged() {
        val changes = BulkMetadataChanges(album = BulkTextEdit(BulkEditMode.SET, "Novo álbum"))

        assertEquals("Novo álbum", changes.album.applyTo("Álbum antigo"))
        assertEquals("Artista do álbum", changes.albumArtist.applyTo("Artista do álbum"))
        assertEquals("Rock", changes.genre.applyTo("Rock"))
        assertEquals("2024", changes.year.applyTo("2024"))
        assertEquals("Compositor", changes.composer.applyTo("Compositor"))
        assertEquals(listOf("Álbum"), changes.fieldsToWrite().map { it.first })
        assertEquals(listOf("Álbum: definir para todas — “Novo álbum”"), changes.summaryLines())
    }

    @Test
    fun clearingIsAnExplicitOperationAndMatchesBlankReadback() {
        val clear = BulkTextEdit(BulkEditMode.CLEAR)

        assertEquals("", clear.applyTo("Gênero anterior"))
        assertTrue(clear.matches(""))
        assertTrue(clear.matches("   "))
        assertFalse(clear.matches("Gênero anterior"))
        assertEquals(listOf("Gênero: limpar em todas"), BulkMetadataChanges(genre = clear).summaryLines())
    }

    @Test
    fun setRequiresAValueAndVerifiesTheRequestedValue() {
        assertFalse(BulkTextEdit(BulkEditMode.SET, "  ").hasValidValue())
        assertTrue(BulkTextEdit(BulkEditMode.SET, "  Jazz ").hasValidValue())
        assertTrue(BulkTextEdit(BulkEditMode.SET, "Jazz").matches(" Jazz "))
        assertFalse(BulkTextEdit(BulkEditMode.SET, "Jazz").matches("Rock"))
    }

    @Test
    fun readbackChecksOnlySelectedFieldsAndExplicitCoverOperation() {
        val changes = BulkMetadataChanges(
            album = BulkTextEdit(BulkEditMode.SET, "Novo álbum"),
            genre = BulkTextEdit(BulkEditMode.CLEAR),
            cover = BulkCoverMode.REPLACE
        )
        val matching = BulkMetadataReadback(
            album = "Novo álbum",
            albumArtist = "Artista original",
            genre = "",
            year = "2022",
            composer = "Compositor original",
            hasCover = true
        )

        assertEquals(null, changes.readbackMismatch(matching))
        assertEquals("Álbum", changes.readbackMismatch(matching.copy(album = "Álbum antigo")))
        assertEquals("Gênero", changes.readbackMismatch(matching.copy(genre = "Rock")))
        assertEquals("Capa", changes.readbackMismatch(matching.copy(hasCover = false)))
        assertEquals(null, BulkMetadataChanges().readbackMismatch(matching.copy(album = "Qualquer valor", hasCover = false)))
    }

    @Test
    fun coverOperationsAreSummarizedOnlyWhenExplicitlySelected() {
        assertEquals(emptyList<String>(), BulkMetadataChanges().summaryLines())
        assertEquals(listOf("Capa: substituir em todas"), BulkMetadataChanges(cover = BulkCoverMode.REPLACE).summaryLines())
        assertEquals(listOf("Capa: limpar em todas"), BulkMetadataChanges(cover = BulkCoverMode.CLEAR).summaryLines())
    }

    @Test
    fun sourceEligibilityKeepsMediaStoreOnConsentPathAndExposesSafLimitations() {
        assertNull(bulkSourceNotEditableReason(true, false, false, null))
        assertEquals(
            "Permissão de gravação SAF ausente; item incluído no resultado como não editável.",
            bulkSourceNotEditableReason(false, true, false, null)
        )
        assertEquals(
            "O provedor SAF informa que este arquivo é somente leitura.",
            bulkSourceNotEditableReason(false, true, true, false)
        )
        assertEquals(
            "O provedor SAF não confirmou suporte de gravação; item não editável no lote.",
            bulkSourceNotEditableReason(false, true, true, null)
        )
        assertNull(bulkSourceNotEditableReason(false, true, true, true))
    }

    @Test
    fun mediaScannerCallbacksRefreshLibraryOnceAfterAllFilesComplete() {
        var refreshCount = 0
        val barrier = BulkScanCompletionBarrier(expectedCallbacks = 3) { refreshCount += 1 }

        barrier.onScanComplete()
        assertEquals(0, refreshCount)
        barrier.onScanComplete()
        assertEquals(0, refreshCount)
        barrier.onScanComplete()
        assertEquals(1, refreshCount)
        barrier.onScanComplete()
        assertEquals(1, refreshCount)
    }

    @Test
    fun retryTargetsOnlyFailedOrPermissionDeniedTracks() {
        val statuses = listOf(
            BulkTrackWriteStatus.SUCCESS,
            BulkTrackWriteStatus.FAILED,
            BulkTrackWriteStatus.PERMISSION_DENIED,
            BulkTrackWriteStatus.NOT_EDITABLE,
            BulkTrackWriteStatus.NOT_PROCESSED
        )

        assertEquals(listOf(1, 2), bulkTargetIndicesForRetry(statuses))
        assertEquals(listOf(4), bulkTargetIndicesNotProcessed(statuses))
    }

    @Test
    fun cancellationLeavesOnlyUnfinishedTargetsForContinuation() {
        assertEquals(
            listOf(4, 8),
            bulkRemainingIndexesAfterCancel(targets = listOf(2, 4, 6, 8), completed = setOf(2, 6))
        )
    }

    @Test
    fun api29GrantResumesCurrentAndFollowingTargetsButRefusalDoesNotCountAsSuccess() {
        val granted = resolveBulkConsent(
            MediaWriteConsentPath.RECOVERABLE_API_29,
            retryIndexes = listOf(5, 6, 7),
            granted = true,
            cancelRequested = false
        )
        val denied = resolveBulkConsent(
            MediaWriteConsentPath.RECOVERABLE_API_29,
            retryIndexes = listOf(5, 6, 7),
            granted = false,
            cancelRequested = false
        )

        assertEquals(listOf(5, 6, 7), granted.retryIndexes)
        assertTrue(granted.deniedIndexes.isEmpty())
        assertEquals(listOf(5), denied.deniedIndexes)
        assertEquals(listOf(6, 7), denied.notProcessedIndexes)
    }

    @Test
    fun api30GrantRetriesOnlyPermissionBlockedTracksAndDenialMarksThoseTracksFailed() {
        val blocked = listOf(1, 4)
        val granted = resolveBulkConsent(
            MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS,
            retryIndexes = blocked,
            granted = true,
            cancelRequested = false
        )
        val denied = resolveBulkConsent(
            MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS,
            retryIndexes = blocked,
            granted = false,
            cancelRequested = false
        )

        assertEquals(blocked, granted.retryIndexes)
        assertEquals(blocked, denied.deniedIndexes)
        assertTrue(denied.notProcessedIndexes.isEmpty())
    }

    @Test
    fun cancellationAfterGrantDoesNotWriteTheAuthorizedPendingTargets() {
        val resolution = resolveBulkConsent(
            MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS,
            retryIndexes = listOf(3, 9),
            granted = true,
            cancelRequested = true
        )

        assertTrue(resolution.retryIndexes.isEmpty())
        assertEquals(listOf(3, 9), resolution.notProcessedIndexes)
        assertTrue(resolution.cancelled)
    }

    @Test
    fun partialRunIsNeverSummarizedAsFullSuccess() {
        val outcome = summarizeBulkOutcomes(
            listOf(BulkTrackWriteStatus.SUCCESS, BulkTrackWriteStatus.FAILED, BulkTrackWriteStatus.NOT_EDITABLE)
        )

        assertEquals(1, outcome.succeeded)
        assertEquals(1, outcome.failed)
        assertEquals(1, outcome.notEditable)
        assertFalse(outcome.allSuccessful)
        assertTrue(summarizeBulkOutcomes(listOf(BulkTrackWriteStatus.SUCCESS, BulkTrackWriteStatus.SUCCESS)).allSuccessful)
        assertFalse(summarizeBulkOutcomes(emptyList()).allSuccessful)
    }
}
