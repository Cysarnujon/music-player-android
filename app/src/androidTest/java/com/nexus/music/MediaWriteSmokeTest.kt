package com.nexus.music

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.Process
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Base64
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
    private val creator: Context = instrumentation.context
    private val createdMediaNames = mutableListOf<String>()
    private val shellPackage = "com.android.shell"
    private val audioCollection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    private val filesCollection = MediaStore.Files.getContentUri("external")
    private val smokeDirectory = "/sdcard/${Environment.DIRECTORY_MUSIC}/CueSmoke"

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
        val displayName = "$name.wav"
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}='$displayName'"
        val filePath = "$smokeDirectory/$displayName"
        createdMediaNames += displayName
        val encodedAudio = Base64.encodeToString(SmokeAudio.wavBytes(), Base64.NO_WRAP)
        val shellOutput = runShellCommand(
            """
            exec 2>&1
            set -e
            content delete --uri '$audioCollection' --where "$selection"
            mkdir -p '$smokeDirectory'
            content insert --uri '$audioCollection' --bind _display_name:s:$displayName --bind mime_type:s:audio/wav --bind relative_path:s:${Environment.DIRECTORY_MUSIC}/CueSmoke/ --bind owner_package_name:s:$shellPackage --bind is_pending:i:1
            printf '%s' '$encodedAudio' | base64 -d > '$filePath'
            printf '%s' '__FIXTURE_BYTES_WRITTEN__'
            """.trimIndent()
        )
        val targetBeforePublish = queryTargetFixtureRowsByName(displayName)
        val shellBeforePublish = queryShellFixtureRowsByName(displayName)
        val targetFilesBeforePublish = queryTargetFixtureRowsByName(displayName, filesCollection)
        val shellFilesBeforePublish = queryShellFixtureRowsByName(displayName, filesCollection)
        val publishOutput = runShellCommand(
            """
            exec 2>&1
            set -e
            content update --uri '$audioCollection' --bind is_pending:i:0 --where "$selection"
            printf '%s' '__FIXTURE_PUBLISHED__'
            """.trimIndent()
        )
        val targetAfterPublish = queryTargetFixtureRowsByName(displayName)
        val shellAfterPublish = queryShellFixtureRowsByName(displayName)
        val targetFilesAfterPublish = queryTargetFixtureRowsByName(displayName, filesCollection)
        val shellFilesAfterPublish = queryShellFixtureRowsByName(displayName, filesCollection)
        val insertUri = Regex("content://\\S+").find(shellOutput)?.value ?: "<URI not present in insert output>"
        val fixtureDiagnostics = """
            shellInsertAndWriteOutput=$shellOutput
            reportedInsertUri=$insertUri
            targetQueryByNameBeforePublish=$targetBeforePublish
            shellQueryByNameBeforePublish=$shellBeforePublish
            targetFilesQueryByNameBeforePublish=$targetFilesBeforePublish
            shellFilesQueryByNameBeforePublish=$shellFilesBeforePublish
            shellPublishOutput=$publishOutput
            targetQueryByNameAfterPublish=$targetAfterPublish
            shellQueryByNameAfterPublish=$shellAfterPublish
            targetFilesQueryByNameAfterPublish=$targetFilesAfterPublish
            shellFilesQueryByNameAfterPublish=$shellFilesAfterPublish
        """.trimIndent()
        assertTrue(
            "Shell did not finish inserting and writing the MediaStore fixture. $fixtureDiagnostics",
            shellOutput.contains("__FIXTURE_BYTES_WRITTEN__")
        )
        assertTrue(
            "Shell did not finish publishing the MediaStore fixture. $fixtureDiagnostics",
            publishOutput.contains("__FIXTURE_PUBLISHED__")
        )

        val fixtureSelection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?" +
            " AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ?" +
            " AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?" +
            " AND ${MediaStore.MediaColumns.IS_PENDING} = 0"
        val (id, owner) = target.contentResolver.query(
            audioCollection,
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.MediaColumns.OWNER_PACKAGE_NAME),
            fixtureSelection,
            arrayOf(displayName, "${Environment.DIRECTORY_MUSIC}/CueSmoke/", shellPackage),
            null
        )!!.use { cursor ->
            assertEquals(
                "Expected exactly one published shell-created MediaStore fixture. $fixtureDiagnostics",
                1,
                cursor.count
            )
            assertTrue(cursor.moveToFirst())
            cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)) to
                cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.OWNER_PACKAGE_NAME))
        }
        assertEquals("The fixture must be owned by the external shell package", shellPackage, owner)
        assertTrue("Fixture owner must differ from the app under test", owner != target.packageName)
        val uri = ContentUris.withAppendedId(audioCollection, id)
        val hasAudioBytes = target.contentResolver.openInputStream(uri)?.use { stream ->
            stream.readBytes().contentEquals(SmokeAudio.wavBytes())
        } ?: false
        assertTrue("MediaStore fixture must be created before write-permission checks", hasAudioBytes)
        return uri
    }

    private fun runShellCommand(command: String): String {
        // API 29 UiAutomationConnection uses Runtime.exec(command), not a shell.
        // Keep the `sh -c` script as one whitespace-free argument by encoding it.
        val encodedCommand = Base64.encodeToString(command.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)
        val shellCommand = "/system/bin/sh -c printf\${IFS}%s\${IFS}$encodedCommand|base64\${IFS}-d|sh"
        return ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(shellCommand)
        ).bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    }

    private fun queryTargetFixtureRowsByName(displayName: String, collection: Uri = audioCollection): String {
        val projection = buildList {
            addAll(
                listOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.MIME_TYPE
                )
            )
            if (collection == filesCollection) add(MediaStore.Files.FileColumns.MEDIA_TYPE)
            addAll(
                listOf(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.OWNER_PACKAGE_NAME,
                    MediaStore.MediaColumns.IS_PENDING
                )
            )
        }.toTypedArray()
        return runCatching {
            target.contentResolver.query(
                collection,
                projection,
                "${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf(displayName),
                null
            )?.use { cursor ->
                val rows = buildList {
                    while (cursor.moveToNext()) {
                        add(projection.joinToString(prefix = "{", postfix = "}") { column ->
                            val index = cursor.getColumnIndexOrThrow(column)
                            "$column=${cursor.getString(index)}"
                        })
                    }
                }
                "count=${rows.size}; rows=$rows"
            } ?: "query returned null cursor"
        }.getOrElse { error ->
            "query failed: ${error.javaClass.simpleName}: ${error.message}"
        }
    }

    private fun queryShellFixtureRowsByName(
        displayName: String,
        collection: Uri = audioCollection
    ): String {
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}='$displayName'"
        val projection = buildList {
            add("_id")
            add("_display_name")
            add("mime_type")
            if (collection == filesCollection) add("media_type")
            add("relative_path")
            add("owner_package_name")
            add("is_pending")
        }.joinToString(":")
        return runShellCommand(
            """
            exec 2>&1
            content query --uri '$collection' \
                --projection $projection \
                --where "$selection"
            """.trimIndent()
        )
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
        createdMediaNames.forEach { displayName ->
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}='$displayName'"
            runCatching {
                runShellCommand(
                    """
                    set -e
                    content delete --uri '$audioCollection' --where "$selection"
                    rm -f '$smokeDirectory/$displayName'
                    """.trimIndent()
                )
            }
        }
        createdMediaNames.clear()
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
