package com.nexus.music

import android.content.Context
import android.net.Uri
import org.jaudiotagger.tag.FieldKey
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.StandardCharsets

@RunWith(org.robolectric.RobolectricTestRunner::class)
@Config(sdk = [34])
class MetadataWriteRollbackTest {
    private lateinit var context: Context
    private lateinit var audioFile: File
    private var writeFailuresRemaining = 0
    private val contentUri = Uri.parse("content://com.nexus.music.rollback-test/audio/1")
    private val recoveryFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        audioFile = File.createTempFile("nexus-rollback-test", ".wav")
        createSilentWav(audioFile)
        writeFailuresRemaining = 0

        val shadowResolver = Shadows.shadowOf(context.contentResolver)
        shadowResolver.registerInputStreamSupplier(contentUri) { audioFile.inputStream() }
        shadowResolver.registerOutputStreamSupplier(contentUri) {
            val backingOutput = FileOutputStream(audioFile, false)
            if (writeFailuresRemaining > 0) {
                writeFailuresRemaining -= 1
                object : OutputStream() {
                    override fun write(value: Int) {
                        throw IOException("Injected write-back failure")
                    }

                    override fun write(bytes: ByteArray, offset: Int, length: Int) {
                        throw IOException("Injected write-back failure")
                    }

                    override fun flush() = backingOutput.flush()
                    override fun close() = backingOutput.close()
                }
            } else {
                backingOutput
            }
        }
    }

    @After
    fun tearDown() {
        recoveryFiles.forEach { it.delete() }
        audioFile.delete()
    }

    @Test
    fun failedTagVerificationRestoresOriginalBytesAndRetainsRecoveryCopy() {
        val originalBytes = audioFile.readBytes()
        var verifierSawEditedTag = false

        val failure = try {
            writeEditedTagFile(
                context = context,
                uri = contentUri,
                verify = { tag ->
                    verifierSawEditedTag = tag.getFirst(FieldKey.ALBUM) == "Temporary album"
                    throw IOException("Injected tag verification failure")
                }
            ) { tag ->
                writeField(tag, FieldKey.ALBUM, "Temporary album")
            }
            throw AssertionError("Expected the readback failure to abort the edit")
        } catch (error: RecoveryCopyAvailableException) {
            error
        }
        recoveryFiles += failure.originalFile

        assertTrue("Verifier should observe the written tag", verifierSawEditedTag)
        assertNull("Original bytes should be restored successfully", failure.restoreError)
        assertArrayEquals("The content URI must contain the exact original bytes", originalBytes, audioFile.readBytes())
        assertArrayEquals("The recovery export must retain the exact original bytes", originalBytes, failure.originalFile.readBytes())
    }

    @Test
    fun individualEditorPathStillRestoresBytesAfterWriteBackFailure() {
        val originalBytes = audioFile.readBytes()
        writeFailuresRemaining = 2

        val failure = try {
            // The individual editor calls this shared helper without a tag-level verifier.
            writeEditedTagFile(context, contentUri) { tag ->
                writeField(tag, FieldKey.ALBUM, "Individual edit")
            }
            throw AssertionError("Expected the injected write-back failure to abort the edit")
        } catch (error: RecoveryCopyAvailableException) {
            error
        }
        recoveryFiles += failure.originalFile

        assertNull("Original bytes should be restored successfully", failure.restoreError)
        assertArrayEquals("The failed individual edit must not leave partial bytes", originalBytes, audioFile.readBytes())
        assertArrayEquals("The recovery export must retain the exact original bytes", originalBytes, failure.originalFile.readBytes())
    }

    private fun createSilentWav(file: File) {
        val data = ByteArray(512) { 128.toByte() }
        file.outputStream().use { output ->
            output.writeAscii("RIFF")
            output.writeIntLittleEndian(36 + data.size)
            output.writeAscii("WAVE")
            output.writeAscii("fmt ")
            output.writeIntLittleEndian(16)
            output.writeShortLittleEndian(1) // PCM
            output.writeShortLittleEndian(1) // mono
            output.writeIntLittleEndian(8_000)
            output.writeIntLittleEndian(8_000) // byte rate
            output.writeShortLittleEndian(1) // block alignment
            output.writeShortLittleEndian(8) // bits per sample
            output.writeAscii("data")
            output.writeIntLittleEndian(data.size)
            output.write(data)
        }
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
