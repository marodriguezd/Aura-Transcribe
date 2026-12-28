package com.marodriguezd.auratranscribe

import java.io.File
import java.util.Locale

object PromptProfiles {
    const val DIR_NAME = "pp_prompts"
    const val DEFAULT_ID = "default"
    const val FORMAL_ID = "formal"
    const val CASUAL_ID = "casual"
    const val VERY_CASUAL_ID = "very casual"
    const val EXCITED_ID = "excited"
    const val MAX_NAME_LENGTH = 60

    @JvmStatic
    fun dir(filesDir: File?): File {
        return File(filesDir, DIR_NAME)
    }

    @JvmStatic
    fun isBuiltInId(id: String?): Boolean {
        return id != null && (id == DEFAULT_ID || id == FORMAL_ID
            || id == CASUAL_ID || id == VERY_CASUAL_ID || id == EXCITED_ID)
    }

    @JvmStatic
    fun customIds(filesDir: File?): List<String> {
        val files = dir(filesDir).listFiles()
        val ids = ArrayList<String>()
        if (files == null) return ids
        for (file in files) {
            val name = file.name
            if (file.isFile && !isBuiltInId(name)
                && !name.contains(MarkerFileHelper.TEMP_MARKER)
            ) {
                ids.add(name)
            }
        }
        ids.sortWith { a, b ->
            val byName = a.lowercase(Locale.ROOT).compareTo(b.lowercase(Locale.ROOT))
            if (byName != 0) byName else a.compareTo(b)
        }
        return ids
    }

    @JvmStatic
    fun read(filesDir: File?, id: String?): String? {
        if (!isSafeId(id)) return null
        val body = MarkerFileHelper.readStringFromFile(dir(filesDir), id, null)
        return if (body == null || body.trim { it <= ' ' }.isEmpty()) null else body
    }

    @JvmStatic
    fun write(filesDir: File?, id: String?, body: String?): Boolean {
        if (!isSafeId(id) || body == null || body.trim { it <= ' ' }.isEmpty()) return false
        // Every stored body is bounded by the local stage's context
        // ceiling: the fit decision measures the assembled prompt, so
        // an unbounded body could overflow the bridge context with a
        // short dictation. All write paths (settings saves, profile
        // creation, backup restore) go through here, so the bound is
        // enforced once, at the store.
        if (!NeuroSymbolicHarness.promptBodyFitsLocalContext(body)) return false
        val dir = dir(filesDir)
        if (!dir.isDirectory && !dir.mkdirs()) return false
        return MarkerFileHelper.writeStringToFile(dir, id, body)
    }

    @JvmStatic
    fun delete(filesDir: File?, id: String?): Boolean {
        if (!isSafeId(id)) return false
        val file = File(dir(filesDir), id)
        return !file.exists() || file.delete()
    }

    @JvmStatic
    fun sanitizeName(raw: String?): String? {
        if (raw == null) return null
        val out = StringBuilder(raw.length)
        for (i in raw.indices) {
            val c = raw[i]
            out.append(if (c == '/' || c == '\\' || c.code < 0x20 || c.code == 0x7F) ' ' else c)
        }
        var name = out.toString().trim { it <= ' ' }.replace(Regex("\\s+"), " ")
        while (name.contains(MarkerFileHelper.TEMP_MARKER)) {
            name = name.replace(MarkerFileHelper.TEMP_MARKER, "")
        }
        name = name.trim { it <= ' ' }.replace(Regex("\\s+"), " ")
        if (name.length > MAX_NAME_LENGTH) {
            name = name.substring(0, MAX_NAME_LENGTH).trim { it <= ' ' }
        }
        return if (name.isEmpty() || name == "." || name == "..") null else name
    }

    @JvmStatic
    fun uniqueId(filesDir: File?, name: String?): String? {
        val base = sanitizeName(name) ?: return null
        var candidate = base
        var suffix = 2
        while (isBuiltInId(candidate) || File(dir(filesDir), candidate).exists()) {
            val tag = " (" + suffix + ")"
            val keep = minOf(base.length, MAX_NAME_LENGTH - tag.length)
            candidate = base.substring(0, keep).trim { it <= ' ' } + tag
            if (++suffix > 1000) return null
        }
        return candidate
    }

    @JvmStatic
    fun isSafeId(id: String?): Boolean {
        return id != null && id.isNotEmpty() && id != "." && id != ".."
            && !id.contains("/") && !id.contains("\\")
            && !id.matches(Regex(".*[\\x00-\\x1F\\x7F].*"))
    }
}
