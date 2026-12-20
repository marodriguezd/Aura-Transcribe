package com.marodriguezd.auratranscribe

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ModelMigrationTest {

    private lateinit var filesDir: File

    @Before
    fun setUp() {
        filesDir = Files.createTempDirectory("model-migration").toFile()
        assertTrue(File(filesDir, ModelAvailability.MODELS_DIR).mkdirs())
    }

    @After
    fun tearDown() {
        filesDir.deleteRecursively()
    }

    private fun modelsDir(): File = File(filesDir, ModelAvailability.MODELS_DIR)

    private fun install(name: String) {
        assertTrue(File(modelsDir(), name).createNewFile())
    }

    private fun pointAt(name: String) {
        MarkerFileHelper.writeStringToFile(filesDir, ModelAvailability.ACTIVE_MODEL_MARKER, name)
    }

    private fun activeMarker(): String? =
        MarkerFileHelper.readStringFromFile(filesDir, ModelAvailability.ACTIVE_MODEL_MARKER, "")

    // ---- The pure decision -------------------------------------------

    @Test
    fun parakeetWithNanoInstalledResolvesToNano() {
        assertEquals(
            NANO,
            ModelMigration.migratedActiveModel(PARAKEET_V3, setOf(PARAKEET_V3, NANO)),
        )
        assertEquals(
            NANO,
            ModelMigration.migratedActiveModel(PARAKEET_110M, setOf(PARAKEET_110M, NANO)),
        )
    }

    @Test
    fun parakeetWithoutNanoStaysTheFallback() {
        assertEquals(
            PARAKEET_V3,
            ModelMigration.migratedActiveModel(PARAKEET_V3, setOf(PARAKEET_V3)),
        )
    }

    @Test
    fun otherSelectionsAreNeverTouched() {
        assertEquals(NANO, ModelMigration.migratedActiveModel(NANO, setOf(NANO)))
        assertEquals(
            NEMOTRON,
            ModelMigration.migratedActiveModel(NEMOTRON, setOf(NEMOTRON, NANO)),
        )
        assertEquals(
            "imported.gguf",
            ModelMigration.migratedActiveModel("imported.gguf", setOf("imported.gguf", NANO)),
        )
        assertEquals("", ModelMigration.migratedActiveModel("", setOf(NANO)))
        assertEquals(null, ModelMigration.migratedActiveModel(null, setOf(NANO)))
    }

    // ---- The on-disk run ----------------------------------------------

    @Test
    fun runSwitchesTheMarkerAndKeepsTheOldFile() {
        install(PARAKEET_V3)
        install(NANO)
        pointAt(PARAKEET_V3)
        ModelMigration.runIfNeeded(filesDir)
        assertEquals(NANO, activeMarker())
        assertTrue(File(modelsDir(), PARAKEET_V3).exists())
        // Idempotent: a second run changes nothing.
        ModelMigration.runIfNeeded(filesDir)
        assertEquals(NANO, activeMarker())
    }

    @Test
    fun runWithoutNanoLeavesTheMarkerAlone() {
        install(PARAKEET_V3)
        pointAt(PARAKEET_V3)
        ModelMigration.runIfNeeded(filesDir)
        assertEquals(PARAKEET_V3, activeMarker())
    }

    @Test
    fun runWithNoSelectionIsANoOp() {
        ModelMigration.runIfNeeded(filesDir)
        assertEquals("", activeMarker())
    }

    private companion object {
        const val PARAKEET_V3 = "parakeet-tdt-0.6b-v3-Q4_K_M.gguf"
        const val PARAKEET_110M = "parakeet-tdt_ctc-110m-Q8_0.gguf"
        const val NANO = "cohere-transcribe-2-nano-q8_0.gguf"
        const val NEMOTRON = "nemotron-3.5-asr-streaming-0.6b-Q4_K_M.gguf"
    }
}
