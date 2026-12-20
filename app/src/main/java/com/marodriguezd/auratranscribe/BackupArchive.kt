package com.marodriguezd.auratranscribe

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Backup of the user's dictionary and settings as one JSON document,
 * exported and imported through the Storage Access Framework (the UI
 * lives in `MainActivity`; this class is the pure format + store
 * logic, unit-testable on the JVM).
 *
 * Format (version [FORMAT_VERSION]):
 * ```
 * {
 *   "app": "aura-transcribe",
 *   "version": 1,
 *   "exported_at": <epochMillis>,
 *   "dictionary": {
 *     "words": ["term", ...],
 *     "candidates": {"word": <times seen>, ...}
 *   },
 *   "settings": {"<marker name>": "<marker content>", ...},
 *   "prompts": {"<profile id>": "<prompt body>", ...}
 * }
 * ```
 *
 * Settings are the marker files of [MarkerStore] with three
 * deliberate exclusions, applied on export *and* on import (a
 * crafted file cannot smuggle them back):
 * - Credentials and credential-migration state
 *   (`pp_api_key*`, `pp_migrated`) — a backup must never
 *   carry the encrypted API key or its tombstones.
 * - Transient or per-device state (`floating_snoozed`,
 *   `floating_bubble_pos`, `subtitle_overlay_y`) — a
 *   snooze deadline and on-screen geometry of another device are
 *   meaningless here.
 * - The content stores (`custom_words`,
 *   `custom_words_candidates`, `dictation_history`,
 *   `notes`) — the dictionary travels in its own section;
 *   history and notes are not settings.
 *
 * Flag markers are existence-based with empty content, so a settings
 * entry with an empty value restores an empty file, and a marker absent
 * from the file is left untouched: import restores what the file
 * carries, it never wipes what it does not mention.
 *
 * Import is validate-first: [parse] checks the whole
 * document (version present and supported, known sections well-typed)
 * and throws [BackupFormatException] before anything is written,
 * so a malformed file applies nothing at all. Unknown keys are ignored
 * at every level, and unknown settings markers are dropped, so a backup
 * from a newer version degrades gracefully instead of failing.
 */
object BackupArchive {
    const val FORMAT_VERSION = 1
    const val APP_ID = "aura-transcribe"
    private const val MAX_WORDS = 10000
    private const val MAX_CANDIDATES = 10000
    private const val MAX_CANDIDATE_COUNT = 100000
    private const val MAX_SETTINGS = 512
    private const val MAX_PROMPTS = 256

    /** Markers that never travel in a backup, in either direction. */
    @JvmField
    val NEVER_EXPORTED: Array<String> = arrayOf(
        MarkerStore.PP_API_KEY_ENC,
        MarkerStore.PP_API_KEY_LEGACY,
        MarkerStore.PP_API_KEY_MIGRATED,
        MarkerStore.MIGRATION_SENTINEL,
        MarkerStore.FLOATING_SNOOZED,
        MarkerStore.FLOATING_BUBBLE_POS,
        MarkerStore.SUBTITLE_OVERLAY_Y,
        MarkerStore.DICTATION_HISTORY,
        MarkerStore.NOTES,
        MarkerStore.CUSTOM_WORDS,
        MarkerStore.CUSTOM_WORDS_CANDIDATES
    )

    /** The backup document is not a valid Aura backup of a supported version. */
    class BackupFormatException(message: String?) : Exception(message)

    /** One validated backup, ready to apply. All collections are owned copies. */
    class Data(
        @JvmField val words: List<String>,
        @JvmField val candidates: Map<String, Int>,
        @JvmField val settings: Map<String, String>,
        @JvmField val prompts: Map<String, String>,
        @JvmField val hasDictionary: Boolean
    )

    @JvmStatic
    fun isNeverExported(markerName: String?): Boolean {
        for (name in NEVER_EXPORTED) {
            if (name == markerName) return true
        }
        return false
    }

    /** A marker may travel only if it is registered and not excluded. */
    @JvmStatic
    fun isExportableMarker(markerName: String?): Boolean {
        return MarkerStore.isKnown(markerName) && !isNeverExported(markerName)
    }

    /** Reads the current dictionary, settings and prompts into a [Data]. */
    @JvmStatic
    fun read(filesDir: File?): Data {
        val words = ArrayList<String>()
        val rawWords = MarkerFileHelper.readStringFromFile(
            filesDir, MarkerStore.CUSTOM_WORDS, ""
        )
        val parsed = CorrectionLearner.parseCustomWords(rawWords)
        words.addAll(parsed)

        val candidates: Map<String, Int> =
            LinkedHashMap(CorrectionLearner(filesDir).loadCandidates())

        val settings = LinkedHashMap<String, String>()
        for (name in MarkerStore.ALL) {
            if (!isExportableMarker(name)) continue
            val file = File(filesDir, name)
            if (!file.isFile) continue
            val content = MarkerFileHelper.readStringFromFile(filesDir, name, null)
            if (content != null) settings[name] = content
        }

        val prompts = LinkedHashMap<String, String>()
        for (id in PromptProfiles.customIds(filesDir)) {
            val body = PromptProfiles.read(filesDir, id)
            if (body != null) prompts[id] = body
        }
        return Data(words, candidates, settings, prompts, true)
    }

    /** Serializes [read] to the JSON document the user saves. */
    @JvmStatic
    @Throws(JSONException::class)
    fun exportJson(filesDir: File?, exportedAtMillis: Long): String {
        val data = read(filesDir)
        val root = JSONObject()
        root.put("app", APP_ID)
        root.put("version", FORMAT_VERSION)
        root.put("exported_at", exportedAtMillis)

        val dictionary = JSONObject()
        val words = JSONArray()
        for (word in data.words) words.put(word)
        dictionary.put("words", words)
        val candidates = JSONObject()
        for (entry in data.candidates.entries) {
            candidates.put(entry.key, entry.value)
        }
        dictionary.put("candidates", candidates)
        root.put("dictionary", dictionary)

        val settings = JSONObject()
        for (entry in data.settings.entries) {
            settings.put(entry.key, entry.value)
        }
        root.put("settings", settings)

        val prompts = JSONObject()
        for (entry in data.prompts.entries) {
            prompts.put(entry.key, entry.value)
        }
        root.put("prompts", prompts)
        return root.toString(2)
    }

    /**
     * Validates a backup document end to end. Nothing is written here;
     * any defect throws and the caller applies nothing.
     */
    @JvmStatic
    @Throws(BackupFormatException::class)
    fun parse(json: String?): Data {
        if (json == null || json.trim { it <= ' ' }.isEmpty()) {
            throw BackupFormatException("empty document")
        }
        val root: JSONObject
        try {
            root = JSONObject(json)
        } catch (e: JSONException) {
            throw BackupFormatException("not a JSON object")
        }
        if (root.has("app") && APP_ID != root.optString("app", "")) {
            throw BackupFormatException("not an Aura backup")
        }
        if (!root.has("version")) {
            throw BackupFormatException("missing version")
        }
        // The version must be a JSON number: JSONObject.getInt coerces a
        // numeric string ("1") to an int, which would let a mistyped or
        // hand-edited document through the format check.
        val versionValue = root.opt("version")
        if (versionValue !is Number) {
            throw BackupFormatException("version is not a number")
        }
        val version = versionValue.toInt()
        if (version != FORMAT_VERSION) {
            throw BackupFormatException("unsupported version " + version)
        }

        val words = ArrayList<String>()
        // Membership set for the words dedup: `contains` on the
        // list made the parse quadratic in the backup's size (B17).
        val seenWords = HashSet<String>()
        val candidates = LinkedHashMap<String, Int>()
        val dictionary = optObject(root, "dictionary")
        val hasDictionary = dictionary != null
        if (dictionary != null) {
            if (dictionary.has("words")) {
                val array: JSONArray
                try {
                    array = dictionary.getJSONArray("words")
                } catch (e: JSONException) {
                    throw BackupFormatException("dictionary.words is not an array")
                }
                for (i in 0 until array.length()) {
                    val item = array.opt(i)
                    if (item !is String) {
                        throw BackupFormatException("dictionary.words holds a non-string")
                    }
                    val word = item.trim { it <= ' ' }
                    if (word.isNotEmpty() && !word.contains("\n") && seenWords.add(word)) {
                        words.add(word)
                    }
                }
            }
            val candidatesObject = optObject(dictionary, "candidates")
            if (candidatesObject != null) {
                val names = candidatesObject.names()
                if (names != null) {
                    for (i in 0 until names.length()) {
                        val word = names.optString(i, "")
                        val value = candidatesObject.opt(word)
                        if (value !is Number) {
                            throw BackupFormatException(
                                "dictionary.candidates holds a non-number"
                            )
                        }
                        val count = value.toInt()
                        val trimmed = word.trim { it <= ' ' }
                        if (trimmed.isNotEmpty() && count > 0) {
                            // The candidates file format is one
                            // `word=count` per line: a word carrying
                            // the separator or a line break would
                            // corrupt it at apply time, so the defect
                            // fails the import here (B17), like every
                            // other format defect in this parser.
                            if (trimmed.contains('=') || trimmed.contains('\n')
                                || trimmed.contains('\r')
                            ) {
                                throw BackupFormatException(
                                    "dictionary.candidates holds an invalid word"
                                )
                            }
                            if (count > MAX_CANDIDATE_COUNT) {
                                throw BackupFormatException(
                                    "dictionary.candidates count out of range"
                                )
                            }
                            candidates[trimmed] = count
                        }
                    }
                }
            }
        }

        val settings = LinkedHashMap<String, String>()
        val settingsObject = optObject(root, "settings")
        if (settingsObject != null) {
            val names = settingsObject.names()
            if (names != null) {
                for (i in 0 until names.length()) {
                    val name = names.optString(i, "")
                    val value = settingsObject.opt(name)
                    if (value !is String) {
                        throw BackupFormatException("settings holds a non-string value")
                    }
                    if (isExportableMarker(name)) {
                        settings[name] = value
                    }
                }
            }
        }

        val prompts = LinkedHashMap<String, String>()
        val promptsObject = optObject(root, "prompts")
        if (promptsObject != null) {
            val names = promptsObject.names()
            if (names != null) {
                for (i in 0 until names.length()) {
                    val id = names.optString(i, "")
                    val value = promptsObject.opt(id)
                    if (value !is String) {
                        throw BackupFormatException("prompts holds a non-string value")
                    }
                    // Prompt ids are profile names (spaces and
                    // parentheses included); the store's own safety rule
                    // is the contract, plus the built-in reservation.
                    if (PromptProfiles.isSafeId(id)
                        && !PromptProfiles.isBuiltInId(id)
                    ) {
                        // A body the store would refuse (over the
                        // local context bound) fails the whole import
                        // here, loudly, instead of being dropped
                        // silently at apply time.
                        if (!NeuroSymbolicHarness.promptBodyFitsLocalContext(value)) {
                            throw BackupFormatException(
                                "prompt body exceeds the size limit"
                            )
                        }
                        prompts[id] = value
                    }
                }
            }
        }
        // Size caps (B17): the import applies what parse accepted,
        // so an unbounded collection is bounded here, loudly.
        if (words.size > MAX_WORDS || candidates.size > MAX_CANDIDATES
            || settings.size > MAX_SETTINGS || prompts.size > MAX_PROMPTS
        ) {
            throw BackupFormatException("backup section exceeds the size limit")
        }
        return Data(words, candidates, settings, prompts, hasDictionary)
    }

    @Throws(BackupFormatException::class)
    private fun optObject(parent: JSONObject, key: String): JSONObject? {
        if (!parent.has(key)) return null
        val value = parent.opt(key)
        if (value == null || value === JSONObject.NULL) return null
        if (value !is JSONObject) {
            throw BackupFormatException(key + " is not an object")
        }
        return value
    }

    /**
     * Applies a validated backup. When the file carries a dictionary
     * section, the dictionary and candidates are replaced by its
     * content; each settings marker present in
     * the file is written (an empty value restores an empty flag file);
     * markers the file does not mention are left untouched. Every write
     * goes through the same atomic writers the app itself uses.
     */
    @JvmStatic
    /** Applies a parsed backup and returns whether every write
     *  landed (tanda C M21): the caller surfaces a false as an
     *  import failure instead of announcing a restore the disk
     *  only partly holds. Either way the settings caches are
     *  re-derived from disk at the end (M15), so they can only
     *  affirm what is actually there. */
    fun apply(filesDir: File?, data: Data): Boolean {
        var allWritten = true
        if (data.hasDictionary) {
            val words = StringBuilder()
            for (word in data.words) {
                if (words.length > 0) words.append('\n')
                words.append(word)
            }
            if (!MarkerFileHelper.writeStringToFile(
                    filesDir, MarkerStore.CUSTOM_WORDS, words.toString()
                )
            ) allWritten = false

            // The candidates file format is CorrectionLearner's own
            // ("word=count" lines); there is no public setter, so the import
            // writes it in exactly the format its loader parses.
            val candidates = StringBuilder()
            for (entry in data.candidates.entries) {
                if (candidates.length > 0) candidates.append('\n')
                candidates.append(entry.key).append('=')
                    .append(entry.value)
            }
            if (!MarkerFileHelper.writeStringToFile(
                    filesDir, MarkerStore.CUSTOM_WORDS_CANDIDATES, candidates.toString()
                )
            ) allWritten = false
        }

        for (entry in data.settings.entries) {
            val name = entry.key
            val value = entry.value
            if (value.isEmpty()) {
                // Flag marker: presence is the value. MarkerFileHelper
                // deletes on empty writes, so restore presence directly.
                val file = File(filesDir, name)
                if (!file.exists()) {
                    try {
                        file.createNewFile()
                    } catch (ignored: IOException) {
                        // The verification below records the failure.
                    }
                }
                if (!file.exists()) allWritten = false
            } else {
                if (!MarkerFileHelper.writeStringToFile(filesDir, name, value)) {
                    allWritten = false
                }
            }
        }

        for (entry in data.prompts.entries) {
            if (!PromptProfiles.write(filesDir, entry.key, entry.value)) {
                allWritten = false
            }
        }

        SettingsManager.refreshSwitchCache(filesDir)
        return allWritten
    }
}
