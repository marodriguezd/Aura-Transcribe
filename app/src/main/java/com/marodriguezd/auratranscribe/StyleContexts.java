package com.marodriguezd.auratranscribe;

import java.io.File;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * One prompt profile per dictation context (Personal / Work / Email / Other),
 * in the Wispr Flow Style tab sense: the user picks which style applies to
 * each kind of dictation instead of a single global profile.
 *
 * <p>Stored as {@code context=profileId} lines in the {@code pp_style_contexts}
 * marker file, mirroring {@link AppProfileRules}. A context with no rule falls
 * back to the global active profile, so existing behaviour is unchanged until
 * the user picks a style for a context.
 *
 * <p>Which context is active at dictation time is the user's explicit choice,
 * stored as a single context id in the {@code pp_active_style_context}
 * marker. No context active means the global profile applies (unless a
 * per-app rule wins, see {@code SettingsManager.resolvePromptId}).
 * Browsing the Style tabs never changes the active context: the user turns
 * a context on from the Style screen.
 *
 * <p>The marker can instead hold {@link #AUTO}: the Automatic mode, in
 * which no context is pinned and the effective context is classified per
 * dictation from the target app's package by
 * {@link AppCategoryClassifier}. {@link #getActiveContext()} keeps
 * returning null while Automatic is on — read {@link #isAutoActive()} for
 * the mode itself. A surface that cannot name its target app falls back
 * to the global profile under Automatic, exactly as with no context.
 */
public final class StyleContexts {
    public static final String FILE_NAME = MarkerStore.PP_STYLE_CONTEXTS;
    public static final String ACTIVE_FILE_NAME = MarkerStore.PP_ACTIVE_STYLE_CONTEXT;

    public static final String PERSONAL = "personal";
    public static final String WORK = "work";
    public static final String EMAIL = "email";
    public static final String OTHER = "other";

    /** Marker value for the Automatic mode: the context follows the app. */
    public static final String AUTO = "auto";

    private static final Object IO_LOCK = new Object();
    private final File filesDir;

    public StyleContexts(File filesDir) { this.filesDir = filesDir; }

    public static String[] allContexts() {
        return new String[] {PERSONAL, WORK, EMAIL, OTHER};
    }

    public static boolean isValidContext(String context) {
        return PERSONAL.equals(context) || WORK.equals(context)
                || EMAIL.equals(context) || OTHER.equals(context);
    }

    public Map<String, String> loadAll() {
        if (filesDir == null) return Collections.emptyMap();
        Map<String, String> rules = new TreeMap<>();
        String raw = MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, null);
        if (raw == null || raw.isEmpty()) return rules;
        for (String line : raw.split("\\r?\\n")) {
            String trimmed = line.trim();
            int eq = trimmed.indexOf('=');
            if (eq <= 0 || eq >= trimmed.length() - 1) continue;
            String context = trimmed.substring(0, eq).trim();
            String profileId = trimmed.substring(eq + 1).trim();
            if (isValidContext(context) && AppProfileRules.isValidProfileId(profileId)) {
                rules.put(context, profileId);
            }
        }
        return rules;
    }

    public boolean putRule(String context, String profileId) {
        if (filesDir == null || !isValidContext(context)
                || !AppProfileRules.isValidProfileId(profileId)) return false;
        synchronized (IO_LOCK) {
            Map<String, String> rules = loadAll();
            rules.put(context, profileId);
            return saveAllLocked(rules);
        }
    }

    public boolean removeRule(String context) {
        if (filesDir == null || !isValidContext(context)) return false;
        synchronized (IO_LOCK) {
            Map<String, String> rules = loadAll();
            return rules.remove(context) == null || saveAllLocked(rules);
        }
    }

    public String resolveProfileId(String context, String fallbackProfileId,
                                   Set<String> availableProfileIds) {
        return resolveProfileId(loadAll(), context, fallbackProfileId, availableProfileIds);
    }

    /** The context whose style applies while dictating, or null for none. */
    public String getActiveContext() {
        if (filesDir == null) return null;
        String raw = MarkerFileHelper.readStringFromFile(filesDir, ACTIVE_FILE_NAME, null);
        if (raw == null) return null;
        String trimmed = raw.trim();
        return isValidContext(trimmed) ? trimmed : null;
    }

    /**
     * Makes {@code context} the active dictation context. Passing null or a
     * blank string clears the active context (the global profile applies
     * again). Returns false for an unknown context or an I/O failure.
     */
    public boolean setActiveContext(String context) {
        if (filesDir == null) return false;
        if (context == null || context.trim().isEmpty()) {
            return MarkerFileHelper.writeStringToFile(filesDir, ACTIVE_FILE_NAME, "");
        }
        String trimmed = context.trim();
        if (!isValidContext(trimmed)) return false;
        return MarkerFileHelper.writeStringToFile(filesDir, ACTIVE_FILE_NAME, trimmed);
    }

    /** Whether the Automatic mode is the stored active selection. */
    public boolean isAutoActive() {
        if (filesDir == null) return false;
        String raw = MarkerFileHelper.readStringFromFile(filesDir, ACTIVE_FILE_NAME, null);
        return raw != null && AUTO.equals(raw.trim());
    }

    /**
     * Turns the Automatic mode on, replacing any pinned context in the
     * same marker. Turning a context on with {@link #setActiveContext}
     * (or clearing it) replaces Automatic in turn.
     */
    public boolean setActiveAuto() {
        if (filesDir == null) return false;
        return MarkerFileHelper.writeStringToFile(filesDir, ACTIVE_FILE_NAME, AUTO);
    }

    /**
     * Drops every rule whose profile no longer exists (a custom prompt the
     * user deleted), mirroring {@link AppProfileRules#pruneMissingProfiles}.
     * The built-in default profile is never pruned. Returns how many rules
     * were removed.
     */
    public int pruneMissingProfiles(Set<String> validIds) {
        if (filesDir == null) return 0;
        synchronized (IO_LOCK) {
            Map<String, String> rules = loadAll();
            int removed = 0;
            Iterator<Map.Entry<String, String>> it = rules.entrySet().iterator();
            while (it.hasNext()) {
                String profileId = it.next().getValue();
                if (!PromptProfiles.DEFAULT_ID.equals(profileId)
                        && (validIds == null || !validIds.contains(profileId))) {
                    it.remove();
                    removed++;
                }
            }
            if (removed > 0) saveAllLocked(rules);
            return removed;
        }
    }

    static String resolveProfileId(Map<String, String> rules, String context,
                                   String fallbackProfileId, Set<String> availableProfileIds) {
        if (rules == null || rules.isEmpty() || context == null) return fallbackProfileId;
        String mapped = rules.get(context.trim());
        if (mapped == null) return fallbackProfileId;
        return PromptProfiles.DEFAULT_ID.equals(mapped)
                || (availableProfileIds != null && availableProfileIds.contains(mapped))
                ? mapped : fallbackProfileId;
    }

    private boolean saveAllLocked(Map<String, String> rules) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : rules.entrySet()) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, sb.toString());
    }
}
