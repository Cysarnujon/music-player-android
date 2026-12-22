package com.nexus.music

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val MEDIASTORE_EVIDENCE_LOG_TAG = "MS04_MediaStore"

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29, maxSdkVersion = 29)
class MediaStoreApi29WriteSmokeTest {
    private lateinit var harness: WriteSmokeHarness

    @Before
    fun setUp() {
        harness = WriteSmokeHarness().apply { grantAudioReadPermission() }
    }

    @After
    fun tearDown() = harness.deleteCreatedMedia()

    @Test
    fun recoverableWriteCanBeAcceptedAndTagsAreReread() {
        val uri = harness.createAudio("api29-accept")
        val failure = harness.blockedWrite(uri, "API 29 accepted")
        val access = requireNotNull(findMediaWriteAccessException(failure))
        assertTrue(access.securityException is RecoverableSecurityException)
        val path = mediaWriteConsentPath(
            apiLevel = Build.VERSION.SDK_INT,
            isMediaStoreUri = true,
            isRecoverableSecurityException = Api29MediaWrite.isRecoverable(access.securityException),
            isSecurityException = true
        )
        assertEquals(MediaWriteConsentPath.RECOVERABLE_API_29, path)

        val sender = writeConsentIntentSender(harness.target, uri, failure, requireNotNull(path))
        harness.resolveSystemPrompt(sender, PromptChoice.ACCEPT)
        harness.writeAndVerifyAlbum(uri, "API 29 accepted")
    }

    @Test
    fun recoverableWriteCanBeDeclinedWithoutChangingTags() {
        val uri = harness.createAudio("api29-decline")
        val failure = harness.blockedWrite(uri, "Must remain unchanged")
        val path = requireNotNull(
            mediaWriteConsentPath(29, true, true, true)
        )
        val sender = writeConsentIntentSender(harness.target, uri, failure, path)

        harness.resolveSystemPrompt(sender, PromptChoice.DECLINE)

        assertEquals("", harness.readAlbum(uri))
        val stillBlocked = harness.blockedWrite(uri, "Must remain unchanged")
        assertNotNull(findMediaWriteAccessException(stillBlocked))
    }

    @Test
    fun recoverableWritePromptCanBeCancelledWithoutChangingTags() {
        val uri = harness.createAudio("api29-cancel")
        val failure = harness.blockedWrite(uri, "Must remain unchanged")
        val path = requireNotNull(
            mediaWriteConsentPath(29, true, true, true)
        )
        val sender = writeConsentIntentSender(harness.target, uri, failure, path)

        harness.resolveSystemPrompt(sender, PromptChoice.CANCEL)

        assertEquals("", harness.readAlbum(uri))
        val stillBlocked = harness.blockedWrite(uri, "Must remain unchanged")
        assertNotNull(findMediaWriteAccessException(stillBlocked))
    }
}

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34, maxSdkVersion = 34)
class MediaStoreApi34WriteSmokeTest {
    private lateinit var harness: WriteSmokeHarness

    @Before
    fun setUp() {
        harness = WriteSmokeHarness().apply { grantAudioReadPermission() }
    }

    @After
    fun tearDown() = harness.deleteCreatedMedia()

    @Test
    fun createWriteRequestAcceptsBatchAndEveryTagIsReread() {
        val uris = listOf(harness.createAudio("api34-batch-a"), harness.createAudio("api34-batch-b"))
        val failure = harness.blockedWrite(uris.first(), "API 34 batch")
        val access = requireNotNull(findMediaWriteAccessException(failure))
        assertTrue(access.securityException !is RecoverableSecurityException)
        assertEquals(
            MediaWriteConsentPath.MEDIASTORE_REQUEST_API_30_PLUS,
            mediaWriteConsentPath(34, true, false, true)
        )

        val sender = mediaStoreWriteIntentSender(harness.target, uris)
        harness.resolveSystemPrompt(sender, PromptChoice.ACCEPT)
        uris.forEach { harness.writeAndVerifyAlbum(it, "API 34 batch") }
    }

    @Test
    fun createWriteRequestCanBeDeclinedWithoutChangingTags() {
        val uris = listOf(harness.createAudio("api34-deny-a"), harness.createAudio("api34-deny-b"))
        val failure = harness.blockedWrite(uris.first(), "Must remain unchanged")
        assertNotNull(findMediaWriteAccessException(failure))
        val sender = mediaStoreWriteIntentSender(harness.target, uris)

        harness.resolveSystemPrompt(sender, PromptChoice.DECLINE)

        uris.forEach { uri ->
            assertEquals("", harness.readAlbum(uri))
            val stillBlocked = harness.blockedWrite(uri, "Must remain unchanged")
            assertNotNull(findMediaWriteAccessException(stillBlocked))
        }
    }
}

@RunWith(AndroidJUnit4::class)
class SafWriteSmokeTest {
    @Test
    fun testDocumentsProviderRequiresGrantThenWritesAndRereadsTags() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val providerContext = instrumentation.context
        val uri = DocumentsContract.buildDocumentUri(
            SmokeDocumentsProvider.AUTHORITY,
            SmokeDocumentsProvider.DOCUMENT_ID
        )
        val expected = "SAF smoke album"
        val readGrant = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val writeGrant = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val grantFlags = readGrant or writeGrant
        var testFailure: Throwable? = null
        try {
            providerContext.grantUriPermission(target.packageName, uri, grantFlags)
            try {
                target.contentResolver.openOutputStream(uri, "wt")!!.use { output ->
                    output.write(SmokeAudio.wavBytes())
                }
            } finally {
                providerContext.revokeUriPermission(uri, grantFlags)
            }

            providerContext.grantUriPermission(target.packageName, uri, readGrant)
            try {
                val original = target.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                assertTrue(
                    "The provider must seed its WAV fixture before permission checks",
                    SmokeAudio.wavBytes().contentEquals(original)
                )
                val denied = runCatching {
                    writeSafAlbum(target, uri, "Should not be written")
                }.exceptionOrNull()
                assertTrue("Writing without a write grant must be denied", denied is SecurityException)

                val afterDeniedWrite = target.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                assertTrue("A denied write must leave the fixture unchanged", original.contentEquals(afterDeniedWrite))

                providerContext.revokeUriPermission(uri, readGrant)
                providerContext.grantUriPermission(target.packageName, uri, grantFlags)
                val flags = target.contentResolver.query(
                    uri,
                    arrayOf(DocumentsContract.Document.COLUMN_FLAGS),
                    null,
                    null,
                    null
                )!!.use { cursor ->
                    assertTrue(cursor.moveToFirst())
                    cursor.getInt(cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_FLAGS))
                }
                assertTrue(flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0)
                val supportsWrite = flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE != 0
                assertNotNull(bulkSourceNotEditableReason(false, true, false, supportsWrite))
                assertEquals(
                    PackageManager.PERMISSION_GRANTED,
                    target.checkUriPermission(
                        uri,
                        Process.myPid(),
                        target.applicationInfo.uid,
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                )
                assertNull(bulkSourceNotEditableReason(false, true, true, supportsWrite))
                writeSafAlbum(target, uri, expected)

                val finalFile = copyToCache(target, uri)
                try {
                    assertEquals(expected, AudioFileIO.read(finalFile).tagOrCreateAndSetDefault.getFirst(FieldKey.ALBUM))
                } finally {
                    finalFile.delete()
                }
            } finally {
                providerContext.revokeUriPermission(uri, grantFlags)
            }
        } catch (failure: Throwable) {
            testFailure = failure
            throw failure
        } finally {
            try {
                providerContext.grantUriPermission(target.packageName, uri, grantFlags)
                try {
                    assertTrue(
                        "The provider fixture must be removed after the SAF smoke test",
                        DocumentsContract.deleteDocument(target.contentResolver, uri)
                    )
                } finally {
                    providerContext.revokeUriPermission(uri, grantFlags)
                }
            } catch (cleanupFailure: Throwable) {
                val originalFailure = testFailure
                if (originalFailure == null) throw cleanupFailure
                originalFailure.addSuppressed(cleanupFailure)
            }
        }
    }

    private fun writeSafAlbum(context: Context, uri: Uri, album: String) {
        writeEditedTagFile(
            context = context,
            uri = uri,
            verify = { tag -> assertEquals(album, tag.getFirst(FieldKey.ALBUM)) }
        ) { tag -> writeField(tag, FieldKey.ALBUM, album) }
    }
}

private enum class PromptChoice { ACCEPT, DECLINE, CANCEL }

private class WriteSmokeHarness {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    val target: Context = instrumentation.targetContext
    private val fixtureWriter = FixtureWriterClient(target)
    private val createdMediaUris = mutableListOf<Uri>()
    private val audioCollection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

    fun grantAudioReadPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        instrumentation.uiAutomation.grantRuntimePermission(target.packageName, permission)
    }

    fun createAudio(name: String): Uri {
        require(name.matches(Regex("[A-Za-z0-9-]+"))) { "Fixture name contains unsafe characters" }
        val displayName = "$name-${UUID.randomUUID()}.wav"
        val expectedBytes = SmokeAudio.wavBytes()
        val create = fixtureWriter.create(displayName, expectedBytes)
        val createExtrasUri = create.extras.getString(FixtureWriterProtocol.EXTRA_URI)
        val insertedUri = (create.resultData ?: createExtrasUri)
            ?.let(Uri::parse)
        insertedUri?.let(createdMediaUris::add)
        val writerPackage = create.extras.getString(FixtureWriterProtocol.EXTRA_WRITER_PACKAGE)
        val writerUid = create.extras.getInt(FixtureWriterProtocol.EXTRA_WRITER_UID, -1)
        val targetUid = target.applicationInfo.uid
        val expectedHash = sha256(expectedBytes)
        val createDiagnostics = """
            create=${create.describe()}
            writerPackage=$writerPackage writerUid=$writerUid targetPackage=${target.packageName} targetUid=$targetUid
            instrumentationUid=${Process.myUid()}
            writerIsMusic=${readWriterIsMusic(create.extras, FixtureWriterProtocol.EXTRA_IS_MUSIC)}
        """.trimIndent()

        logEvidence(
            "create",
            "uri" to insertedUri?.toString(),
            "resultData" to create.resultData,
            "writerUriFromExtras" to createExtrasUri,
            "resultCode" to create.resultCode,
            "displayName" to displayName,
            "writerPackage" to writerPackage,
            "writerUid" to writerUid,
            "targetPackage" to target.packageName,
            "targetUid" to targetUid,
            "instrumentationUid" to Process.myUid(),
            "expectedBytes" to expectedBytes.size,
            "expectedSha256" to expectedHash,
            "writerPayloadBytes" to create.extras.getInt(FixtureWriterProtocol.EXTRA_PAYLOAD_SIZE, -1),
            "writerPayloadSha256" to create.extras.getString(FixtureWriterProtocol.EXTRA_PAYLOAD_SHA256),
            "writerReadbackBytes" to create.extras.getInt(FixtureWriterProtocol.EXTRA_READBACK_SIZE, -1),
            "writerReadbackSha256" to create.extras.getString(FixtureWriterProtocol.EXTRA_READBACK_SHA256),
            "writerRowSizeBeforePublish" to create.extras.getLong(FixtureWriterProtocol.EXTRA_ROW_SIZE, -1L),
            "writerOwnerPackage" to create.extras.getString(FixtureWriterProtocol.EXTRA_OWNER_PACKAGE),
            "writerIsPendingBeforePublish" to create.extras.getInt(FixtureWriterProtocol.EXTRA_IS_PENDING, -1),
            "writerIsMusicBeforePublish" to readWriterIsMusic(
                create.extras, FixtureWriterProtocol.EXTRA_IS_MUSIC),
            "exception" to create.extras.getString(FixtureWriterProtocol.EXTRA_ERROR)
        )

        val uri = requireNotNull(insertedUri) { "Writer did not return the inserted row URI. $createDiagnostics" }

        val publish = fixtureWriter.publish(uri)
        val collectionCount = publish.extras.getInt(FixtureWriterProtocol.EXTRA_COLLECTION_UPDATE_COUNT, -1)
        val pendingAfterCollection = publish.extras.getInt(
            FixtureWriterProtocol.EXTRA_PENDING_AFTER_COLLECTION, -1)
        val itemCount = publish.extras.getInt(FixtureWriterProtocol.EXTRA_ITEM_UPDATE_COUNT, -1)
        val pendingAfterItem = publish.extras.getInt(FixtureWriterProtocol.EXTRA_PENDING_AFTER_ITEM, -1)
        val publishWriterPackage = publish.extras.getString(FixtureWriterProtocol.EXTRA_WRITER_PACKAGE)
        val publishWriterUid = publish.extras.getInt(FixtureWriterProtocol.EXTRA_WRITER_UID, -1)
        val publishExtrasUri = publish.extras.getString(FixtureWriterProtocol.EXTRA_URI)
        val writerUriMatches = create.resultData != null &&
            create.resultData == createExtrasUri &&
            create.resultData == uri.toString() &&
            publish.resultData == create.resultData &&
            publishExtrasUri == create.resultData
        val writerReadbackMatches =
            create.extras.getInt(FixtureWriterProtocol.EXTRA_PAYLOAD_SIZE, -1) == expectedBytes.size &&
                create.extras.getString(FixtureWriterProtocol.EXTRA_PAYLOAD_SHA256) == expectedHash &&
                create.extras.getInt(FixtureWriterProtocol.EXTRA_READBACK_SIZE, -1) == expectedBytes.size &&
                create.extras.getString(FixtureWriterProtocol.EXTRA_READBACK_SHA256) == expectedHash
        val isMusicAfterCollection = readWriterIsMusic(
            publish.extras, FixtureWriterProtocol.EXTRA_IS_MUSIC_AFTER_COLLECTION)
        val isMusicAfterItem = readWriterIsMusic(
            publish.extras, FixtureWriterProtocol.EXTRA_IS_MUSIC_AFTER_ITEM)
        val ownerAfterCollection = publish.extras.getString(FixtureWriterProtocol.EXTRA_OWNER_AFTER_COLLECTION)
        val ownerAfterItem = publish.extras.getString(FixtureWriterProtocol.EXTRA_OWNER_AFTER_ITEM)
        val rowSizeAfterCollection = publish.extras.getLong(
            FixtureWriterProtocol.EXTRA_ROW_SIZE_AFTER_COLLECTION, -1L)
        val rowSizeAfterItem = publish.extras.getLong(
            FixtureWriterProtocol.EXTRA_ROW_SIZE_AFTER_ITEM, -1L)
        val publishDiagnostics = """
            publish=${publish.describe()}
            collectionUpdateCount=$collectionCount pendingAfterCollection=$pendingAfterCollection
            itemUriUpdateCount=$itemCount pendingAfterItem=$pendingAfterItem
            writerIsMusicBeforePublish=${readWriterIsMusic(create.extras, FixtureWriterProtocol.EXTRA_IS_MUSIC)}
            writerIsMusicAfterCollection=$isMusicAfterCollection writerIsMusicAfterItem=$isMusicAfterItem
            writerPackage=$publishWriterPackage writerUid=$publishWriterUid targetUid=$targetUid uri=$uri
        """.trimIndent()

        logEvidence(
            "publish",
            "uri" to uri.toString(),
            "writerUriMatches" to writerUriMatches,
            "publishUriFromResultData" to publish.resultData,
            "publishUriFromExtras" to publishExtrasUri,
            "resultCode" to publish.resultCode,
            "writerPackage" to publishWriterPackage,
            "writerUid" to publishWriterUid,
            "targetPackage" to target.packageName,
            "targetUid" to targetUid,
            "expectedBytes" to expectedBytes.size,
            "expectedSha256" to expectedHash,
            "writerReadbackBytesBeforePublish" to create.extras.getInt(
                FixtureWriterProtocol.EXTRA_READBACK_SIZE, -1),
            "writerReadbackSha256BeforePublish" to create.extras.getString(
                FixtureWriterProtocol.EXTRA_READBACK_SHA256),
            "writerReadbackMatches" to writerReadbackMatches,
            "writerOwnerBeforePublish" to create.extras.getString(
                FixtureWriterProtocol.EXTRA_OWNER_PACKAGE),
            "writerIsPendingBeforePublish" to create.extras.getInt(
                FixtureWriterProtocol.EXTRA_IS_PENDING, -1),
            "writerIsMusicBeforePublish" to readWriterIsMusic(
                create.extras, FixtureWriterProtocol.EXTRA_IS_MUSIC),
            "collectionUpdateCount" to collectionCount,
            "collectionUpdateException" to publish.extras.getString(
                FixtureWriterProtocol.EXTRA_COLLECTION_UPDATE_ERROR),
            "pendingAfterCollection" to pendingAfterCollection,
            "ownerAfterCollection" to ownerAfterCollection,
            "isMusicAfterCollection" to isMusicAfterCollection,
            "rowSizeAfterCollection" to rowSizeAfterCollection,
            "itemUriUpdateCount" to itemCount,
            "pendingAfterItem" to pendingAfterItem,
            "ownerAfterItem" to ownerAfterItem,
            "isMusicAfterItem" to isMusicAfterItem,
            "rowSizeAfterItem" to rowSizeAfterItem,
            "writerIsMusicFinal" to readWriterIsMusic(
                publish.extras, FixtureWriterProtocol.EXTRA_IS_MUSIC),
            "exception" to publish.extras.getString(FixtureWriterProtocol.EXTRA_ERROR)
        )

        val targetRow = queryTargetRow(uri)
        val scannerSearch = searchWithOriginalScannerQuery(uri)
        val targetRead = runCatching {
            target.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }
        val targetBytes = targetRead.getOrNull()
        val consumerReadError = targetRead.exceptionOrNull()?.let {
            "${it.javaClass.simpleName}: ${it.message}"
        } ?: if (targetBytes == null) "openInputStream returned null" else null
        val consumerReadbackMatches = targetBytes?.let {
            it.size == expectedBytes.size && sha256(it) == expectedHash
        } == true
        val postPublishReadMatches = consumerReadError == null && consumerReadbackMatches &&
            targetRow.present && targetRow.isPending == 0 && targetRow.size == expectedBytes.size.toLong()
        val scannerEligibilityAndQueryStatus = classifyScannerEligibility(targetRow.isMusic, scannerSearch)
        val collectionRouteOutcome = classifyCollectionRoute(collectionCount, pendingAfterCollection)
        val pendingUpdateSequenceObserved = collectionCount == 0 && pendingAfterCollection == 1 &&
            itemCount == 1 && pendingAfterItem == 0
        val pendingHypothesisStatus = classifyPendingHypothesis(
            writerUriMatches = writerUriMatches,
            writerReadbackMatches = writerReadbackMatches,
            collectionCount = collectionCount,
            pendingAfterCollection = pendingAfterCollection,
            itemCount = itemCount,
            pendingAfterItem = pendingAfterItem,
            postPublishReadMatches = postPublishReadMatches
        )
        val consumerDiagnostics = """
            $publishDiagnostics
            targetRow=$targetRow
            originalScannerSearch=$scannerSearch
            scannerEligibilityAndQueryStatus=$scannerEligibilityAndQueryStatus
            collectionRouteOutcome=$collectionRouteOutcome
            pendingUpdateSequenceObserved=$pendingUpdateSequenceObserved
            pendingHypothesisStatus=$pendingHypothesisStatus
            targetByteCount=${targetBytes?.size} targetSha256=${targetBytes?.let(::sha256)}
            consumerReadError=$consumerReadError
        """.trimIndent()

        logEvidence(
            "consumer",
            "uri" to uri.toString(),
            "writerUriMatches" to writerUriMatches,
            "writerReadbackMatches" to writerReadbackMatches,
            "postPublishReadMatches" to postPublishReadMatches,
            "writerPackage" to publishWriterPackage,
            "writerUid" to publishWriterUid,
            "targetPackage" to target.packageName,
            "targetUid" to targetUid,
            "expectedBytes" to expectedBytes.size,
            "expectedSha256" to expectedHash,
            "consumerBytes" to targetBytes?.size,
            "consumerSha256" to targetBytes?.let(::sha256),
            "consumerReadbackMatches" to consumerReadbackMatches,
            "consumerReadError" to consumerReadError,
            "consumerRowPresent" to targetRow.present,
            "consumerOwnerPackage" to targetRow.ownerPackage,
            "consumerIsPending" to targetRow.isPending,
            "consumerRowSize" to targetRow.size,
            "consumerIsMusic" to targetRow.isMusic,
            "consumerQueryException" to targetRow.error,
            "writerOwnerBeforePublish" to create.extras.getString(
                FixtureWriterProtocol.EXTRA_OWNER_PACKAGE),
            "writerIsPendingBeforePublish" to create.extras.getInt(
                FixtureWriterProtocol.EXTRA_IS_PENDING, -1),
            "writerIsMusicBeforePublish" to readWriterIsMusic(
                create.extras, FixtureWriterProtocol.EXTRA_IS_MUSIC),
            "collectionUpdateCount" to collectionCount,
            "collectionUpdateException" to publish.extras.getString(
                FixtureWriterProtocol.EXTRA_COLLECTION_UPDATE_ERROR),
            "pendingAfterCollection" to pendingAfterCollection,
            "ownerAfterCollection" to ownerAfterCollection,
            "isMusicAfterCollection" to isMusicAfterCollection,
            "rowSizeAfterCollection" to rowSizeAfterCollection,
            "itemUriUpdateCount" to itemCount,
            "pendingAfterItem" to pendingAfterItem,
            "ownerAfterItem" to ownerAfterItem,
            "isMusicAfterItem" to isMusicAfterItem,
            "rowSizeAfterItem" to rowSizeAfterItem,
            "originalQueryUri" to audioCollection.toString(),
            "originalQuerySelection" to "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            "originalQuerySort" to "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
            "originalSearchFound" to scannerSearch.found,
            "originalSearchRowsScanned" to scannerSearch.rowsScanned,
            "originalSearchException" to scannerSearch.error,
            "scannerEligibilityAndQueryStatus" to scannerEligibilityAndQueryStatus,
            "collectionRouteOutcome" to collectionRouteOutcome,
            "pendingUpdateSequenceObserved" to pendingUpdateSequenceObserved,
            "pendingHypothesisStatus" to pendingHypothesisStatus,
            "publishException" to publish.extras.getString(FixtureWriterProtocol.EXTRA_ERROR)
        )

        assertEquals("Fixture writer create failed. $createDiagnostics", Activity.RESULT_OK, create.resultCode)
        assertEquals("Fixture creator package must be the independent writer APK. $createDiagnostics",
            FixtureWriterProtocol.PACKAGE_NAME, writerPackage)
        assertTrue("Fixture writer UID must be present and differ from Nexus UID. $createDiagnostics",
            writerUid >= 0 && writerUid != targetUid)
        assertEquals("MediaStore owner must match the actual writer package. $createDiagnostics",
            writerPackage, create.extras.getString(FixtureWriterProtocol.EXTRA_OWNER_PACKAGE))
        assertEquals("Writer must verify the pending row through its own item URI. $createDiagnostics",
            1, create.extras.getInt(FixtureWriterProtocol.EXTRA_IS_PENDING, -1))
        assertEquals("Writer readback size differs from fixture bytes. $createDiagnostics",
            expectedBytes.size, create.extras.getInt(FixtureWriterProtocol.EXTRA_READBACK_SIZE, -1))
        assertEquals("Writer readback hash differs from fixture bytes. $createDiagnostics",
            expectedHash, create.extras.getString(FixtureWriterProtocol.EXTRA_READBACK_SHA256))

        assertEquals("Fixture writer publish failed. $publishDiagnostics", Activity.RESULT_OK, publish.resultCode)
        assertEquals("Writer package must remain stable across actions. $publishDiagnostics",
            writerPackage, publishWriterPackage)
        assertEquals("Writer UID must remain stable across actions. $publishDiagnostics",
            writerUid, publishWriterUid)
        assertTrue("Collection update result must be recorded. $publishDiagnostics",
            collectionCount == -1 || collectionCount in 0..1)
        assertTrue("Collection update pending state must be recorded. $publishDiagnostics",
            pendingAfterCollection in 0..1)
        if (collectionCount >= 0) {
            assertTrue("Record whether collection update changed the pending state. $publishDiagnostics",
                (collectionCount == 0 && pendingAfterCollection == 1) ||
                    (collectionCount == 1 && pendingAfterCollection == 0))
        } else {
            assertNotNull("Collection update exception must be reported. $publishDiagnostics",
                publish.extras.getString(FixtureWriterProtocol.EXTRA_COLLECTION_UPDATE_ERROR))
        }
        assertEquals("Item-URI publish must affect exactly one row. $publishDiagnostics", 1, itemCount)
        assertEquals("Item-URI publish must leave the row visible (IS_PENDING=0). $publishDiagnostics",
            0, pendingAfterItem)

        assertTrue("Published row URI must be readable by Nexus. $consumerDiagnostics", targetRow.present)
        assertEquals("Nexus must observe IS_PENDING=0 after publish. $consumerDiagnostics", 0, targetRow.isPending)
        assertEquals("Consumer must observe the complete fixture size. $consumerDiagnostics",
            expectedBytes.size.toLong(), targetRow.size)
        assertEquals("Consumer readback must match fixture bytes. $consumerDiagnostics",
            expectedHash, targetBytes?.let(::sha256))
        if (targetRow.isMusic == 1) {
            assertTrue("Eligible fixture must appear in the app's original IS_MUSIC scan. $consumerDiagnostics",
                scannerSearch.error == null && scannerSearch.found)
        }
        return uri
    }

    private fun queryTargetRow(uri: Uri): TargetRowObservation = try {
        target.contentResolver.query(
            uri,
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
                MediaStore.MediaColumns.IS_PENDING,
                MediaStore.MediaColumns.SIZE,
                MediaStore.Audio.Media.IS_MUSIC
            ),
            null,
            null,
            null
        )?.use { cursor ->
            if (!cursor.moveToFirst()) {
                TargetRowObservation(false, null, null, null, null, "item URI returned no row")
            } else {
                val isMusicColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.IS_MUSIC)
                TargetRowObservation(
                    present = true,
                    ownerPackage = cursor.getString(cursor.getColumnIndexOrThrow(
                        MediaStore.MediaColumns.OWNER_PACKAGE_NAME)),
                    isPending = cursor.getInt(cursor.getColumnIndexOrThrow(
                        MediaStore.MediaColumns.IS_PENDING)),
                    size = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)),
                    isMusic = if (cursor.isNull(isMusicColumn)) null else cursor.getInt(isMusicColumn),
                    error = null
                )
            }
        } ?: TargetRowObservation(false, null, null, null, null, "item URI returned null cursor")
    } catch (error: Exception) {
        TargetRowObservation(false, null, null, null, null,
            "${error.javaClass.simpleName}: ${error.message}")
    }

    /** Mirrors loadLocalMusic's collection, projection, IS_MUSIC selection and sort. */
    private fun searchWithOriginalScannerQuery(uri: Uri): OriginalSearchObservation = try {
        val id = ContentUris.parseId(uri)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DATE_ADDED
        )
        target.contentResolver.query(
            audioCollection,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            var found = false
            while (cursor.moveToNext()) {
                if (cursor.getLong(idColumn) == id) found = true
            }
            OriginalSearchObservation(found, cursor.count, null)
        } ?: OriginalSearchObservation(false, 0, "scanner query returned null cursor")
    } catch (error: Exception) {
        OriginalSearchObservation(false, 0,
            "${error.javaClass.simpleName}: ${error.message}")
    }

    private fun logEvidence(event: String, vararg fields: Pair<String, Any?>) {
        val payload = JSONObject().put("event", event)
        fields.forEach { (key, value) -> payload.put(key, value ?: JSONObject.NULL) }
        Log.i(MEDIASTORE_EVIDENCE_LOG_TAG, payload.toString())
    }

    private fun readWriterIsMusic(extras: Bundle, key: String): Int? =
        extras.getInt(key, -1).takeUnless { it == -1 }

    private fun classifyScannerEligibility(isMusic: Int?, search: OriginalSearchObservation): String = when {
        isMusic == 0 -> "FIXTURE_INELIGIBLE_IS_MUSIC_0"
        isMusic == null -> "CLASSIFICATION_INCONCLUSIVE_IS_MUSIC_NULL"
        isMusic == 1 && search.error != null -> "ELIGIBLE_ORIGINAL_QUERY_ERROR"
        isMusic == 1 && search.found -> "ELIGIBLE_ORIGINAL_SEARCH_FOUND"
        isMusic == 1 -> "ELIGIBLE_ORIGINAL_SEARCH_NOT_FOUND"
        else -> "CLASSIFICATION_INCONCLUSIVE_NONCANONICAL_IS_MUSIC_$isMusic"
    }

    private fun classifyCollectionRoute(collectionCount: Int, pendingAfterCollection: Int): String = when {
        collectionCount == 0 && pendingAfterCollection == 1 -> "COLLECTION_LEFT_ROW_PENDING"
        collectionCount == 1 && pendingAfterCollection == 0 -> "COLLECTION_PUBLISHED_ROW"
        collectionCount == -1 -> "COLLECTION_UPDATE_EXCEPTION"
        else -> "COLLECTION_STATE_INCONSISTENT"
    }

    private fun classifyPendingHypothesis(
        writerUriMatches: Boolean,
        writerReadbackMatches: Boolean,
        collectionCount: Int,
        pendingAfterCollection: Int,
        itemCount: Int,
        pendingAfterItem: Int,
        postPublishReadMatches: Boolean
    ): String = when {
        !writerUriMatches -> "INCONCLUSIVE_WRITER_URI_MISMATCH"
        !writerReadbackMatches -> "INCONCLUSIVE_WRITER_PAYLOAD_OR_READBACK_MISMATCH"
        collectionCount == -1 -> "INCONCLUSIVE_COLLECTION_UPDATE_EXCEPTION"
        collectionCount == 1 && pendingAfterCollection == 0 ->
            "NOT_SUPPORTED_COLLECTION_UPDATE_PUBLISHED_ROW"
        collectionCount == 0 && pendingAfterCollection == 1 && itemCount == -1 ->
            "INCONCLUSIVE_ITEM_URI_UPDATE_EXCEPTION"
        collectionCount == 0 && pendingAfterCollection == 1 &&
            (itemCount != 1 || pendingAfterItem != 0) ->
            "INCONCLUSIVE_ITEM_URI_PUBLISH_SEQUENCE_NOT_OBSERVED"
        collectionCount == 0 && pendingAfterCollection == 1 && itemCount == 1 &&
            pendingAfterItem == 0 && !postPublishReadMatches ->
            "INCONCLUSIVE_DIRECT_POST_PUBLISH_READBACK"
        collectionCount == 0 && pendingAfterCollection == 1 && itemCount == 1 &&
            pendingAfterItem == 0 ->
            "SUPPORTED_PENDING_COLLECTION_LEFT_PENDING_THEN_ITEM_URI_PUBLISHED"
        !postPublishReadMatches -> "INCONCLUSIVE_DIRECT_POST_PUBLISH_READBACK"
        else -> "INCONCLUSIVE_PENDING_UPDATE_MEASUREMENTS_INCONSISTENT"
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xff) }

    private data class TargetRowObservation(
        val present: Boolean,
        val ownerPackage: String?,
        val isPending: Int?,
        val size: Long?,
        val isMusic: Int?,
        val error: String?
    )

    private data class OriginalSearchObservation(
        val found: Boolean,
        val rowsScanned: Int,
        val error: String?
    )

    fun blockedWrite(uri: Uri, album: String): Throwable {
        val failure = runCatching { writeAndVerifyAlbum(uri, album) }.exceptionOrNull()
        assertNotNull("Writing another package's media item must require consent", failure)
        if (failure is RecoveryCopyAvailableException) failure.originalFile.delete()
        assertNotNull("The failure must be classified as a media write access failure", findMediaWriteAccessException(failure!!))
        return failure
    }

    fun writeAndVerifyAlbum(uri: Uri, album: String) {
        writeEditedTagFile(
            context = target,
            uri = uri,
            verify = { tag -> assertEquals(album, tag.getFirst(FieldKey.ALBUM)) }
        ) { tag -> writeField(tag, FieldKey.ALBUM, album) }
    }

    fun readAlbum(uri: Uri): String {
        val file = copyToCache(target, uri)
        return try {
            AudioFileIO.read(file).tagOrCreateAndSetDefault.getFirst(FieldKey.ALBUM)
        } finally {
            file.delete()
        }
    }

    fun resolveSystemPrompt(sender: android.content.IntentSender, choice: PromptChoice) {
        val device = UiDevice.getInstance(instrumentation)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.startIntentSenderForResult(sender, 4137, null, 0, 0, 0)
            }
            waitForPrompt(device)
            when (choice) {
                PromptChoice.ACCEPT -> clickPromptButton(device, "Allow", "OK")
                PromptChoice.DECLINE -> clickPromptButton(device, "Cancel", "Don't allow", "Deny")
                PromptChoice.CANCEL -> assertTrue("Prompt did not close", device.pressBack())
            }
            assertTrue(
                "The consent prompt did not return to the app",
                device.wait(Until.hasObject(By.pkg(target.packageName)), 10_000)
            )
        }
    }

    fun deleteCreatedMedia() {
        createdMediaUris.forEach { uri ->
            runCatching { fixtureWriter.delete(uri) }
        }
        createdMediaUris.clear()
    }

    private fun waitForPrompt(device: UiDevice) {
        val deadline = System.currentTimeMillis() + 15_000
        val labels = listOf("Allow", "OK", "Cancel", "Don't allow", "Deny")
        while (System.currentTimeMillis() < deadline) {
            if (labels.any { device.findObject(By.text(it)) != null }) return
            device.waitForIdle()
        }
        throw AssertionError("Android consent prompt did not appear: ${dumpUiHierarchy(device)}")
    }

    private fun clickPromptButton(device: UiDevice, vararg labels: String) {
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            labels.forEach { label ->
                device.findObject(By.text(label))?.let { button ->
                    button.click()
                    return
                }
            }
            device.waitForIdle()
        }
        throw AssertionError("Expected Android consent button ${labels.toList()}: ${dumpUiHierarchy(device)}")
    }

    private fun dumpUiHierarchy(device: UiDevice): String = ByteArrayOutputStream().use { output ->
        device.dumpWindowHierarchy(output)
        output.toString(StandardCharsets.UTF_8.name())
    }
}

private object FixtureWriterProtocol {
    const val PACKAGE_NAME = "com.nexus.music.fixturewriter"
    const val RECEIVER_CLASS = "com.nexus.music.fixturewriter.FixtureWriterReceiver"
    const val ACTION_CREATE = "com.nexus.music.fixturewriter.CREATE"
    const val ACTION_PUBLISH = "com.nexus.music.fixturewriter.PUBLISH"
    const val ACTION_DELETE = "com.nexus.music.fixturewriter.DELETE"
    const val EXTRA_DISPLAY_NAME = "display_name"
    const val EXTRA_PAYLOAD = "payload"
    const val EXTRA_URI = "uri"
    const val EXTRA_WRITER_PACKAGE = "writer_package"
    const val EXTRA_WRITER_UID = "writer_uid"
    const val EXTRA_OWNER_PACKAGE = "owner_package"
    const val EXTRA_IS_PENDING = "is_pending"
    const val EXTRA_IS_MUSIC = "is_music"
    const val EXTRA_PAYLOAD_SIZE = "payload_size"
    const val EXTRA_PAYLOAD_SHA256 = "payload_sha256"
    const val EXTRA_COLLECTION_UPDATE_COUNT = "collection_update_count"
    const val EXTRA_COLLECTION_UPDATE_ERROR = "collection_update_error"
    const val EXTRA_PENDING_AFTER_COLLECTION = "pending_after_collection"
    const val EXTRA_OWNER_AFTER_COLLECTION = "owner_after_collection"
    const val EXTRA_IS_MUSIC_AFTER_COLLECTION = "is_music_after_collection"
    const val EXTRA_ROW_SIZE_AFTER_COLLECTION = "row_size_after_collection"
    const val EXTRA_ITEM_UPDATE_COUNT = "item_update_count"
    const val EXTRA_PENDING_AFTER_ITEM = "pending_after_item"
    const val EXTRA_OWNER_AFTER_ITEM = "owner_after_item"
    const val EXTRA_IS_MUSIC_AFTER_ITEM = "is_music_after_item"
    const val EXTRA_ROW_SIZE_AFTER_ITEM = "row_size_after_item"
    const val EXTRA_READBACK_SIZE = "readback_size"
    const val EXTRA_READBACK_SHA256 = "readback_sha256"
    const val EXTRA_ROW_SIZE = "row_size"
    const val EXTRA_DELETE_COUNT = "delete_count"
    const val EXTRA_ERROR = "error"
}

private data class FixtureWriterReply(
    val resultCode: Int,
    val resultData: String?,
    val extras: Bundle
) {
    fun describe(): String =
        "resultCode=$resultCode resultData=$resultData extras=$extras"
}

private class FixtureWriterClient(private val context: Context) {
    fun create(displayName: String, payload: ByteArray): FixtureWriterReply = request(
        FixtureWriterProtocol.ACTION_CREATE,
        Bundle().apply {
            putString(FixtureWriterProtocol.EXTRA_DISPLAY_NAME, displayName)
            putByteArray(FixtureWriterProtocol.EXTRA_PAYLOAD, payload)
        }
    )

    fun publish(uri: Uri): FixtureWriterReply = request(
        FixtureWriterProtocol.ACTION_PUBLISH,
        Bundle().apply { putString(FixtureWriterProtocol.EXTRA_URI, uri.toString()) }
    )

    fun delete(uri: Uri): FixtureWriterReply = request(
        FixtureWriterProtocol.ACTION_DELETE,
        Bundle().apply { putString(FixtureWriterProtocol.EXTRA_URI, uri.toString()) }
    )

    private fun request(action: String, extras: Bundle): FixtureWriterReply {
        val latch = CountDownLatch(1)
        var resultCode = Activity.RESULT_CANCELED
        var resultData: String? = null
        var resultExtras: Bundle? = null
        val intent = Intent(action)
            .setComponent(ComponentName(
                FixtureWriterProtocol.PACKAGE_NAME,
                FixtureWriterProtocol.RECEIVER_CLASS
            ))
            .addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            .putExtras(extras)

        context.sendOrderedBroadcast(
            intent,
            null,
            object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    resultCode = getResultCode()
                    resultData = getResultData()
                    resultExtras = getResultExtras(false) ?: Bundle()
                    latch.countDown()
                }
            },
            Handler(Looper.getMainLooper()),
            Activity.RESULT_CANCELED,
            null,
            null
        )

        assertTrue(
            "Timed out waiting for independent fixture writer $action (${FixtureWriterProtocol.PACKAGE_NAME})",
            latch.await(20, TimeUnit.SECONDS)
        )
        return FixtureWriterReply(resultCode, resultData, resultExtras ?: Bundle())
    }
}

internal object SmokeAudio {
    fun wavBytes(): ByteArray = ByteArrayOutputStream().use { output ->
        val pcm = ByteArray(512) { 128.toByte() }
        output.writeAscii("RIFF")
        output.writeIntLittleEndian(36 + pcm.size)
        output.writeAscii("WAVE")
        output.writeAscii("fmt ")
        output.writeIntLittleEndian(16)
        output.writeShortLittleEndian(1)
        output.writeShortLittleEndian(1)
        output.writeIntLittleEndian(8_000)
        output.writeIntLittleEndian(8_000)
        output.writeShortLittleEndian(1)
        output.writeShortLittleEndian(8)
        output.writeAscii("data")
        output.writeIntLittleEndian(pcm.size)
        output.write(pcm)
        output.toByteArray()
    }

    private fun OutputStream.writeAscii(value: String) {
        write(value.toByteArray(StandardCharsets.US_ASCII))
    }

    private fun OutputStream.writeShortLittleEndian(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
    }

    private fun OutputStream.writeIntLittleEndian(value: Int) {
        write(value and 0xff)
        write((value ushr 8) and 0xff)
        write((value ushr 16) and 0xff)
        write((value ushr 24) and 0xff)
    }
}
