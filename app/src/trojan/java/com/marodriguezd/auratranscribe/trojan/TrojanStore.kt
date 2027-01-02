package com.marodriguezd.auratranscribe.trojan

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The recorder's on-disk store: one directory per processed element
 * under the registry root, holding the element's audio and stage
 * texts plus the `meta.json` that aligns them. A directory counts
 * as a package only once its `meta.json` lands (the seal written by
 * [writeMeta]); a directory without one is a session the process
 * left mid-flight, and extraction ignores it.
 *
 * Pure `java.io` on purpose: the whole store is JVM-testable with
 * no Android runtime, and the Android glue in [TrojanRecorder] only
 * resolves the root and the settings markers.
 */
class TrojanStore(private val rootDir: File) {

    /**
     * Creates the directory of one element, named by its start
     * instant and kind (`20270102-114500-dictado`), with a numeric
     * suffix when two elements of a kind start within one second.
     */
    fun newPackageDir(kindSuffix: String, startMillis: Long): File {
        val stamp = DIR_STAMP.format(Date(startMillis))
        var candidate = File(rootDir, "$stamp-$kindSuffix")
        var attempt = 2
        while (candidate.exists()) {
            candidate = File(rootDir, "$stamp-$kindSuffix-$attempt")
            attempt++
        }
        candidate.mkdirs()
        return candidate
    }

    /** Writes one UTF-8 text file of the package. */
    fun writeText(dir: File, name: String, text: String) {
        File(dir, name).writeText(text, Charsets.UTF_8)
    }

    /** Seals the package: renders the metadata as `meta.json`. */
    fun writeMeta(dir: File, fields: Map<String, Any?>) {
        writeText(dir, META_FILE, renderJson(fields))
    }

    /** Deletes a package directory and everything inside it. */
    fun deletePackage(dir: File) {
        dir.deleteRecursively()
    }

    /**
     * The registry's census for the About line: how many sealed
     * packages exist and how many bytes the whole registry holds
     * (partials included — they are disk the build is using).
     */
    fun census(): Census {
        if (!rootDir.isDirectory) return Census(0, 0L)
        var packages = 0
        var bytes = 0L
        rootDir.listFiles()?.forEach { child ->
            if (!child.isDirectory) return@forEach
            var hasMeta = false
            child.walkTopDown().forEach { file ->
                if (file.isFile) {
                    bytes += file.length()
                    if (file.name == META_FILE && file.parentFile == child) hasMeta = true
                }
            }
            if (hasMeta) packages++
        }
        return Census(packages, bytes)
    }

    class Census(@JvmField val packages: Int, @JvmField val totalBytes: Long)

    /**
     * A streaming WAV writer for one package's `audio.wav`: the
     * header is written as a placeholder at open and patched with
     * the real sizes by [close], so a session the process abandons
     * still leaves its samples readable after byte 44.
     */
    class WavWriter(private val file: File) {

        private val out = FileOutputStream(file)
        private var dataBytes = 0L
        private var closed = false

        init {
            out.write(ByteArray(HEADER_BYTES))
            out.flush()
        }

        /** The samples written so far (16 kHz mono, one per frame). */
        val samples: Long
            get() = dataBytes / 2

        /** Appends PCM-16 samples (little-endian, as captured). */
        fun appendPcm16(samples: ShortArray, count: Int) {
            if (closed || count <= 0) return
            val buffer = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) buffer.putShort(samples[i])
            out.write(buffer.array())
            dataBytes += count * 2L
        }

        /** Appends float samples, clamped to PCM-16 as the ASR hears them. */
        fun appendPcmFloat(samples: FloatArray, count: Int) {
            if (closed || count <= 0) return
            val buffer = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until count) {
                val clamped = samples[i].coerceIn(-1.0f, 1.0f)
                buffer.putShort((clamped * 32767.0f).toInt().toShort())
            }
            out.write(buffer.array())
            dataBytes += count * 2L
        }

        /** Patches the header with the final sizes and closes. */
        fun close() {
            if (closed) return
            closed = true
            out.flush()
            out.close()
            RandomAccessFile(file, "rw").use { raf ->
                raf.seek(0)
                raf.write(header(dataBytes))
            }
        }

        /** Closes without patching (the package is being discarded). */
        fun abandon() {
            if (closed) return
            closed = true
            try {
                out.close()
            } catch (ignored: Exception) {
            }
        }

        private fun header(dataBytes: Long): ByteArray {
            val buffer = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            buffer.put("RIFF".toByteArray(Charsets.US_ASCII))
            buffer.putInt((36 + dataBytes).toInt())
            buffer.put("WAVE".toByteArray(Charsets.US_ASCII))
            buffer.put("fmt ".toByteArray(Charsets.US_ASCII))
            buffer.putInt(16)
            buffer.putShort(1) // PCM
            buffer.putShort(1) // mono
            buffer.putInt(SAMPLE_RATE)
            buffer.putInt(SAMPLE_RATE * 2) // byte rate
            buffer.putShort(2) // block align
            buffer.putShort(16) // bits per sample
            buffer.put("data".toByteArray(Charsets.US_ASCII))
            buffer.putInt(dataBytes.toInt())
            return buffer.array()
        }

        companion object {
            const val HEADER_BYTES = 44
            const val SAMPLE_RATE = 16000
        }
    }

    companion object {
        const val META_FILE = "meta.json"
        const val AUDIO_FILE = "audio.wav"

        private val DIR_STAMP = stampFormat("yyyyMMdd-HHmmss")

        /** ISO-8601 local timestamp for metadata fields. */
        fun isoTimestamp(millis: Long): String =
            stampFormat("yyyy-MM-dd'T'HH:mm:ssZ").format(Date(millis))

        private fun stampFormat(pattern: String): SimpleDateFormat =
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getDefault()
            }

        /** Renders the metadata map as stable, human-readable JSON. */
        fun renderJson(fields: Map<String, Any?>): String = renderJsonValue(fields)

        /** Renders any JSON-shaped value (map, list, scalar). */
        fun renderJsonValue(value: Any?): String {
            val builder = StringBuilder()
            writeValue(builder, value, 0)
            builder.append('\n')
            return builder.toString()
        }

        private fun writeValue(builder: StringBuilder, value: Any?, indent: Int) {
            when (value) {
                null -> builder.append("null")
                is String -> builder.append('"').append(escape(value)).append('"')
                is Boolean, is Number -> builder.append(value.toString())
                is Map<*, *> -> {
                    if (value.isEmpty()) {
                        builder.append("{}")
                        return
                    }
                    builder.append("{\n")
                    val entries = value.entries.toList()
                    entries.forEachIndexed { index, entry ->
                        builder.append("  ".repeat(indent + 1))
                        builder.append('"').append(escape(entry.key.toString())).append("\": ")
                        writeValue(builder, entry.value, indent + 1)
                        if (index < entries.size - 1) builder.append(',')
                        builder.append('\n')
                    }
                    builder.append("  ".repeat(indent)).append('}')
                }
                is List<*> -> {
                    if (value.isEmpty()) {
                        builder.append("[]")
                        return
                    }
                    builder.append("[\n")
                    value.forEachIndexed { index, item ->
                        builder.append("  ".repeat(indent + 1))
                        writeValue(builder, item, indent + 1)
                        if (index < value.size - 1) builder.append(',')
                        builder.append('\n')
                    }
                    builder.append("  ".repeat(indent)).append(']')
                }
                else -> builder.append('"').append(escape(value.toString())).append('"')
            }
        }

        private fun escape(text: String): String {
            val builder = StringBuilder(text.length)
            for (ch in text) {
                when (ch) {
                    '"' -> builder.append("\\\"")
                    '\\' -> builder.append("\\\\")
                    '\n' -> builder.append("\\n")
                    '\r' -> builder.append("\\r")
                    '\t' -> builder.append("\\t")
                    else -> {
                        if (ch < ' ') {
                            builder.append(String.format("\\u%04x", ch.code))
                        } else {
                            builder.append(ch)
                        }
                    }
                }
            }
            return builder.toString()
        }
    }
}
