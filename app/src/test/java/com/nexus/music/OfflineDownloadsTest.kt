package com.nexus.music

import androidx.media3.exoplayer.offline.Download
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineDownloadsTest {
    @Test
    fun queuedDownloadCanPauseAndRemove() {
        assertEquals(
            setOf(DownloadAction.Pause, DownloadAction.Remove),
            NexusDownloadStore.downloadActionsFor(Download.STATE_QUEUED, Download.STOP_REASON_NONE)
        )
    }

    @Test
    fun downloadingCanPauseAndRemove() {
        assertEquals(
            setOf(DownloadAction.Pause, DownloadAction.Remove),
            NexusDownloadStore.downloadActionsFor(Download.STATE_DOWNLOADING, Download.STOP_REASON_NONE)
        )
    }

    @Test
    fun completedCanPlayAndRemove() {
        assertEquals(
            setOf(DownloadAction.Play, DownloadAction.Remove),
            NexusDownloadStore.downloadActionsFor(Download.STATE_COMPLETED, Download.STOP_REASON_NONE)
        )
    }

    @Test
    fun failedCanRetryAndRemove() {
        assertEquals(
            setOf(DownloadAction.Retry, DownloadAction.Remove),
            NexusDownloadStore.downloadActionsFor(Download.STATE_FAILED, Download.STOP_REASON_NONE)
        )
    }

    @Test
    fun stoppedByUserCanResumeAndRemove() {
        assertEquals(
            setOf(DownloadAction.Resume, DownloadAction.Remove),
            NexusDownloadStore.downloadActionsFor(
                Download.STATE_STOPPED,
                NexusDownloadStore.USER_PAUSED_STOP_REASON
            )
        )
    }

    @Test
    fun stoppedByOtherReasonCannotResume() {
        assertEquals(
            setOf(DownloadAction.Remove),
            NexusDownloadStore.downloadActionsFor(Download.STATE_STOPPED, Download.STOP_REASON_NONE)
        )
        assertEquals(
            setOf(DownloadAction.Remove),
            NexusDownloadStore.downloadActionsFor(Download.STATE_STOPPED, 7)
        )
    }

    @Test
    fun removingHasNoAction() {
        assertTrue(
            NexusDownloadStore.downloadActionsFor(Download.STATE_REMOVING, Download.STOP_REASON_NONE).isEmpty()
        )
    }

    @Test
    fun restartingCanPauseAndRemove() {
        assertEquals(
            setOf(DownloadAction.Pause, DownloadAction.Remove),
            NexusDownloadStore.downloadActionsFor(Download.STATE_RESTARTING, Download.STOP_REASON_NONE)
        )
    }
}
