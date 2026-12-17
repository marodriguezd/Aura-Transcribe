package com.marodriguezd.auratranscribe

import java.io.File
import java.util.TreeMap
import java.util.regex.Pattern

class AppProfileRules(private val filesDir: File?) {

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
            val pkg = trimmed.substring(0, eq).trim { it <= ' ' }
            val profileId = trimmed.substring(eq + 1).trim { it <= ' ' }
            if (isValidPackageName(pkg) && isValidProfileId(profileId)) {
                rules[pkg] = profileId
            }
        }
        return rules
    }

    fun putRule(appPackage: String?, profileId: String?): Boolean {
        if (filesDir == null || !isValidPackageName(appPackage)
            || !isValidProfileId(profileId)
        ) return false
        val pkg = appPackage!!
        val pid = profileId!!
        synchronized(IO_LOCK) {
            val rules = loadAllMap()
            rules[pkg] = pid
            return saveAllLocked(rules)
        }
    }

    fun removeRule(appPackage: String?): Boolean {
        if (filesDir == null || !isValidPackageName(appPackage)) return false
        val pkg = appPackage!!
        synchronized(IO_LOCK) {
            val rules = loadAllMap()
            return rules.remove(pkg) == null || saveAllLocked(rules)
        }
    }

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

    fun resolveProfileId(
        appPackage: String?,
        fallbackProfileId: String?,
        availableProfileIds: Set<String>?
    ): String? {
        return resolveProfileId(loadAll(), appPackage, fallbackProfileId, availableProfileIds)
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
        const val FILE_NAME = MarkerStore.PP_APP_PROFILES
        const val MAX_PACKAGE_LENGTH = DictationContext.MAX_APP_PACKAGE_LENGTH

        private val IO_LOCK = Any()

        @JvmStatic
        fun isValidPackageName(appPackage: String?): Boolean {
            if (appPackage == null || appPackage.isEmpty()
                || appPackage.length > MAX_PACKAGE_LENGTH
                || "." == appPackage || ".." == appPackage
            ) return false
            return appPackage.matches(Regex("[A-Za-z0-9._-]+"))
        }

        @JvmStatic
        fun isValidProfileId(profileId: String?): Boolean {
            return profileId != null && PromptProfiles.isSafeId(profileId)
                && profileId == profileId.trim { it <= ' ' }
        }

        @JvmStatic
        fun resolveProfileId(
            rules: Map<String, String>?,
            appPackage: String?,
            fallbackProfileId: String?,
            availableProfileIds: Set<String>?
        ): String? {
            if (rules == null || rules.isEmpty() || appPackage == null) {
                return fallbackProfileId
            }
            val pkg = appPackage.trim { it <= ' ' }
            if (pkg.isEmpty()) return fallbackProfileId
            val mapped = rules[pkg] ?: return fallbackProfileId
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
