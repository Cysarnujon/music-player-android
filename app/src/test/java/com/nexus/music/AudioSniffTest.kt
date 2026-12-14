package com.nexus.music

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Covers the container sniffing used before opening/saving tags with
 * Jaudiotagger: downloads often carry the wrong extension (Opus/M4A named
 * ".mp3"), so the first bytes decide the temp-file extension.
 */
class AudioSniffTest {

    private fun headerOf(vararg parts: Pair<Int, String>): ByteArray {
        val header = ByteArray(128)
        parts.forEach { (offset, text) ->
            val bytes = text.toByteArray(Charsets.US_ASCII)
            System.arraycopy(bytes, 0, header, offset, bytes.size)
        }
        return header
    }

    @Test
    fun id3TagIsMp3() {
        assertEquals("mp3", sniffAudioExtension(headerOf(0 to "ID3")))
    }

    @Test
    fun mp3FrameSyncIsMp3() {
        val header = ByteArray(128)
        header[0] = 0xFF.toByte()
        header[1] = 0xFB.toByte()
        assertEquals("mp3", sniffAudioExtension(header))
    }

    @Test
    fun oggWithoutOpusHeadIsOgg() {
        assertEquals("ogg", sniffAudioExtension(headerOf(0 to "OggS")))
    }

    @Test
    fun oggWithOpusHeadIsOpus() {
        assertEquals("opus", sniffAudioExtension(headerOf(0 to "OggS", 28 to "OpusHead")))
    }

    @Test
    fun flacMagicIsFlac() {
        assertEquals("flac", sniffAudioExtension(headerOf(0 to "fLaC")))
    }

    @Test
    fun ftypBoxIsM4a() {
        assertEquals("m4a", sniffAudioExtension(headerOf(4 to "ftyp")))
    }

    @Test
    fun riffIsWav() {
        assertEquals("wav", sniffAudioExtension(headerOf(0 to "RIFF")))
    }

    @Test
    fun formIsAif() {
        assertEquals("aif", sniffAudioExtension(headerOf(0 to "FORM")))
    }

    @Test
    fun unknownHeaderReturnsNull() {
        assertNull(sniffAudioExtension(headerOf(0 to "NOPE")))
    }

    @Test
    fun emptyAndShortHeadersReturnNull() {
        assertNull(sniffAudioExtension(ByteArray(0)))
        assertNull(sniffAudioExtension(byteArrayOf(0x49, 0x44))) // "ID" only
    }
}
