package com.nexus.music

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.charset.StandardCharsets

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

        providerContext.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(SmokeAudio.wavBytes()) }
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

        val before = providerContext.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val denied = runCatching { writeSafAlbum(target, uri, "Should not be written") }.exceptionOrNull()
        assertNotNull("Writing without a SAF grant must fail", denied)
        assertTrue(
            before.contentEquals(
                providerContext.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            )
        )

        providerContext.grantUriPermission(
            target.packageName,
            uri,
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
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
            providerContext.revokeUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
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
    private val creator: Context = instrumentation.context
    private val createdMedia = mutableListOf<Uri>()

    fun grantAudioReadPermission() {
        val permission = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        instrumentation.uiAutomation.grantRuntimePermission(target.packageName, permission)
    }

    fun createAudio(name: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.wav")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/wav")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/CueSmoke/")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(
            creator.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
        )
        createdMedia += uri
        creator.contentResolver.openOutputStream(uri, "w")!!.use { it.write(SmokeAudio.wavBytes()) }
        creator.contentResolver.update(uri, ContentValues().apply {
            put(MediaStore.Audio.Media.IS_PENDING, 0)
        }, null, null)
        val owner = creator.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.OWNER_PACKAGE_NAME),
            null,
            null,
            null
        )!!.use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.OWNER_PACKAGE_NAME))
        }
        assertEquals("The fixture must be owned by the test package", creator.packageName, owner)
        assertTrue("Fixture owner must differ from the app under test", owner != target.packageName)
        return uri
    }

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
        createdMedia.forEach { uri -> runCatching { creator.contentResolver.delete(uri, null, null) } }
        createdMedia.clear()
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

private object SmokeAudio {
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
