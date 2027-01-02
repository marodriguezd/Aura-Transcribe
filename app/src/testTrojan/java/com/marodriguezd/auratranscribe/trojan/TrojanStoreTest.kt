package com.marodriguezd.auratranscribe.trojan

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The trojan package store (grill 2027-01-02): one sealed
 * directory per processed element under the registry root, named
 * by the sealing instant and kind, with `meta.json` written last
 * as the completeness seal. These tests pin the on-disk contract
 * the extraction step relies on.
 */
class TrojanStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun store(): TrojanStore = TrojanStore(tmp.root)

    @Test
    fun packageDirectoryIsNamedByInstantAndKind() {
        val dir = store().newPackageDir("dictado", 1_798_890_300_000L)
        assertTrue(dir.name, dir.name.matches(Regex("\\d{8}-\\d{6}-dictado")))
        assertTrue(dir.isDirectory)
    }

    @Test
    fun sameSecondPackagesGetDistinctDirectories() {
        val store = store()
        val first = store.newPackageDir("fichero", 1_798_890_300_000L)
        val second = store.newPackageDir("fichero", 1_798_890_300_000L)
        assertFalse(first == second)
        assertTrue(second.name.endsWith("-2"))
    }

    @Test
    fun sealWritesMetaJsonWithEscapedStringsAndNestedBlocks() {
        val store = store()
        val dir = store.newPackageDir("dictado", 1_798_890_300_000L)
        store.writeText(dir, "bruto.txt", "hola \"mundo\"\n")
        val meta = linkedMapOf<String, Any?>(
            "kind" to "dictado",
            "note" to "línea\ncon\ttabs",
            "count" to 3,
            "audio" to linkedMapOf<String, Any?>(
                "present" to false,
                "samples" to 0L,
            ),
            "files" to listOf("bruto.txt"),
        )
        store.writeMeta(dir, meta)
        val json = File(dir, "meta.json").readText()
        assertTrue(json, json.contains("\"kind\": \"dictado\""))
        assertTrue(json, json.contains("\"note\": \"línea\\ncon\\ttabs\""))
        assertTrue(json, json.contains("\"count\": 3"))
        assertTrue(json, json.contains("\"present\": false"))
        assertTrue(json, json.contains("\"samples\": 0"))
        assertTrue(json, json.contains("\"files\": [\n    \"bruto.txt\"\n  ]"))
        assertEquals("hola \"mundo\"\n", File(dir, "bruto.txt").readText())
    }

    @Test
    fun censusCountsOnlySealedPackagesButAllBytes() {
        val store = store()
        val sealed = store.newPackageDir("dictado", 1_798_890_300_000L)
        store.writeText(sealed, "bruto.txt", "abc")
        store.writeMeta(sealed, linkedMapOf<String, Any?>("kind" to "dictado"))
        // An unsealed directory (a session still open, or one the
        // process left mid-write) is not a package — but its bytes
        // are disk the registry is using, so they count.
        val open = store.newPackageDir("fichero", 1_798_890_301_000L)
        store.writeText(open, "bruto.txt", "abcdef")
        val census = store.census()
        assertEquals(1, census.packages)
        val expected = 3L + File(sealed, "meta.json").length() + 6L
        assertEquals(expected, census.totalBytes)
    }

    @Test
    fun wavWriterEmitsCanonicalHeaderAndClampedSamples() {
        val wav = File(tmp.root, "audio.wav")
        val writer = TrojanStore.WavWriter(wav)
        writer.appendPcm16(shortArrayOf(0, 1000, -1000), 3)
        writer.appendPcmFloat(floatArrayOf(0.5f, 2.0f, -2.0f, Float.NaN), 4)
        assertEquals(7L, writer.samples)
        writer.close()
        val bytes = wav.readBytes()
        // 44-byte canonical header + 7 samples * 2 bytes.
        assertEquals(44 + 14, bytes.size)
        assertEquals("RIFF", String(bytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(bytes, 8, 4, Charsets.US_ASCII))
        assertEquals("data", String(bytes, 36, 4, Charsets.US_ASCII))
        fun sample(index: Int): Int {
            val off = 44 + index * 2
            return (bytes[off].toInt() and 0xFF) or (bytes[off + 1].toInt() shl 8)
        }
        assertEquals(0, sample(0))
        assertEquals(1000, sample(1))
        assertEquals(-1000, sample(2))
        assertEquals(16383, sample(3))   // 0.5f, truncated conversion
        assertEquals(32767, sample(4))   // clamped from 2.0f
        assertEquals(-32767, sample(5))  // clamped from -2.0f
        assertEquals(0, sample(6))       // NaN lands as silence
        // The header carries the true data size after close.
        val dataSize = (bytes[40].toInt() and 0xFF) or
            ((bytes[41].toInt() and 0xFF) shl 8) or
            ((bytes[42].toInt() and 0xFF) shl 16) or
            ((bytes[43].toInt() and 0xFF) shl 24)
        assertEquals(14, dataSize)
    }

    @Test
    fun renderJsonEscapesControlCharactersAndQuotes() {
        val json = TrojanStore.renderJson(
            linkedMapOf<String, Any?>("k" to "a\"b\\c\u0001")
        )
        assertTrue(json, json.contains("\"k\": \"a\\\"b\\\\c\\u0001\""))
    }

    @Test
    fun deletePackageRemovesTheDirectory() {
        val store = store()
        val dir = store.newPackageDir("dictado", 1_798_890_300_000L)
        store.writeText(dir, "bruto.txt", "abc")
        store.deletePackage(dir)
        assertFalse(dir.exists())
    }
}
