package com.marodriguezd.auratranscribe

import java.io.File
import java.util.TreeMap
import java.util.regex.Pattern

/**
 * One prompt profile per dictation context (Personal / Work / Email / Other),
 * in the Wispr Flow Style tab sense: the user picks which style applies to
 * each kind of dictation instead of a single global profile.
 *
 * Stored as `context=profileId` lines in the `pp_style_contexts`
 * marker file, mirroring [AppProfileRules]. A context with no rule falls
 * back to the global active profile, so existing behaviour is unchanged until
 * the user picks a style for a context.
 *
 * Which context is active at dictation time is the user's explicit choice,
 * stored as a single context id in the `pp_active_style_context`
 * marker. No context active means the global profile applies (unless a
 * per-app rule wins, see `SettingsManager.resolvePromptId`).
 * Browsing the Style tabs never changes the active context: the user turns
 * a context on from the Style screen.
 *
 * The marker can instead hold [AUTO]: the Automatic mode, in
 * which no context is pinned and the effective context is classified per
 * dictation from the target app's package by
 * [AppCategoryClassifier]. [getActiveContext] keeps
 * returning null while Automatic is on — read [isAutoActive] for
 * the mode itself. A surface that cannot name its target app falls back
 * to the global profile under Automatic, exactly as with no context.
 */
class StyleContexts(private val filesDir: File?) {

    fun loadAll(): Map<String, String> {
        if (filesDir == null) return emptyMap()
        return loadAllMap()
    }

    private fun loadAllMap(): TreeMap<String, String> {
        val rules = TreeMap<String, String>()
        val raw = MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, null)
        if (raw == null || raw.isEmpty()) return rules
        for (line in Pattern.compile("\\r?\\n").split(raw)) {
            val trimmed = line.trim { it <= ' ' }
            val eq = trimmed.indexOf('=')
            if (eq <= 0 || eq >= trimmed.length - 1) continue
            val context = trimmed.substring(0, eq).trim { it <= ' ' }
            val profileId = trimmed.substring(eq + 1).trim { it <= ' ' }
            if (isValidContext(context) && AppProfileRules.isValidProfileId(profileId)) {
                rules[context] = profileId
            }
        }
        return rules
    }

    fun putRule(context: String?, profileId: String?): Boolean {
        if (filesDir == null || !isValidContext(context)
            || !AppProfileRules.isValidProfileId(profileId)
        ) return false
        val ctx = context!!
        val pid = profileId!!
        synchronized(IO_LOCK) {
            val rules = loadAllMap()
            rules[ctx] = pid
            return saveAllLocked(rules)
        }
    }

    fun removeRule(context: String?): Boolean {
        if (filesDir == null || !isValidContext(context)) return false
        val ctx = context!!
        synchronized(IO_LOCK) {
            val rules = loadAllMap()
            return rules.remove(ctx) == null || saveAllLocked(rules)
        }
    }

    fun resolveProfileId(
        context: String?,
        fallbackProfileId: String?,
        availableProfileIds: Set<String>?
    ): String? {
        return resolveProfileId(loadAll(), context, fallbackProfileId, availableProfileIds)
    }

    /** The context whose style applies while dictating, or null for none. */
    val activeContext: String?
        get() {
        if (filesDir == null) return null
        val raw = MarkerFileHelper.readStringFromFile(filesDir, ACTIVE_FILE_NAME, null)
        if (raw == null) return null
        val trimmed = raw.trim { it <= ' ' }
        return if (isValidContext(trimmed)) trimmed else null
    }

    /**
     * Makes `context` the active dictation context. Passing null or a
     * blank string clears the active context (the global profile applies
     * again). Returns false for an unknown context or an I/O failure.
     */
    fun setActiveContext(context: String?): Boolean {
        if (filesDir == null) return false
        if (context == null || context.trim { it <= ' ' }.isEmpty()) {
            return MarkerFileHelper.writeStringToFile(filesDir, ACTIVE_FILE_NAME, "")
        }
        val trimmed = context.trim { it <= ' ' }
        if (!isValidContext(trimmed)) return false
        return MarkerFileHelper.writeStringToFile(filesDir, ACTIVE_FILE_NAME, trimmed)
    }

    /** Whether the Automatic mode is the stored active selection. */
    val isAutoActive: Boolean
        get() {
        if (filesDir == null) return false
        val raw = MarkerFileHelper.readStringFromFile(filesDir, ACTIVE_FILE_NAME, null)
        return raw != null && AUTO == raw.trim { it <= ' ' }
    }

    /**
     * Turns the Automatic mode on, replacing any pinned context in the
     * same marker. Turning a context on with [setActiveContext]
     * (or clearing it) replaces Automatic in turn.
     */
    fun setActiveAuto(): Boolean {
        if (filesDir == null) return false
        return MarkerFileHelper.writeStringToFile(filesDir, ACTIVE_FILE_NAME, AUTO)
    }

    /**
     * Drops every rule whose profile no longer exists (a custom prompt the
     * user deleted), mirroring [AppProfileRules.pruneMissingProfiles].
     * The built-in default profile is never pruned. Returns how many rules
     * were removed.
     */
    fun pruneMissingProfiles(validIds: Set<String>?): Int {
        if (filesDir == null) return 0
        synchronized(IO_LOCK) {
            val rules = loadAllMap()
            var removed = 0
            val it = rules.entries.iterator()
            while (it.hasNext()) {
                val profileId = it.next().value
                if (PromptProfiles.DEFAULT_ID != profileId
                    && (validIds == null || !validIds.contains(profileId))
                ) {
                    it.remove()
                    removed++
                }
            }
            if (removed > 0) saveAllLocked(rules)
            return removed
        }
    }

    private fun saveAllLocked(rules: Map<String, String>): Boolean {
        val sb = StringBuilder()
        for (e in rules.entries) {
            if (sb.length > 0) sb.append('\n')
            sb.append(e.key).append('=').append(e.value)
        }
        return MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, sb.toString())
    }

    companion object {
        const val FILE_NAME = MarkerStore.PP_STYLE_CONTEXTS
        const val ACTIVE_FILE_NAME = MarkerStore.PP_ACTIVE_STYLE_CONTEXT

        const val PERSONAL = "personal"
        const val WORK = "work"
        const val EMAIL = "email"
        const val OTHER = "other"

        /** Marker value for the Automatic mode: the context follows the app. */
        const val AUTO = "auto"

        private val IO_LOCK = Any()

        @JvmStatic
        fun allContexts(): Array<String> {
            return arrayOf(PERSONAL, WORK, EMAIL, OTHER)
        }

        @JvmStatic
        fun isValidContext(context: String?): Boolean {
            return PERSONAL == context || WORK == context
                || EMAIL == context || OTHER == context
        }

        @JvmStatic
        fun resolveProfileId(
            rules: Map<String, String>?,
            context: String?,
            fallbackProfileId: String?,
            availableProfileIds: Set<String>?
        ): String? {
            if (rules == null || rules.isEmpty() || context == null) return fallbackProfileId
            val mapped = rules[context.trim { it <= ' ' }] ?: return fallbackProfileId
            return if (PromptProfiles.DEFAULT_ID == mapped
                || (availableProfileIds != null && availableProfileIds.contains(mapped))
            ) {
                mapped
            } else {
                fallbackProfileId
            }
        }
    }
}
