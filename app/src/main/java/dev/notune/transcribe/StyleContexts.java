package dev.notune.transcribe;

import java.io.File;
import java.util.Collections;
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
 * the user picks a style for a context. The runtime prompt resolution
 * ({@code SettingsManager}) does not consult this map yet; that one-line
 * wiring is the documented integration follow-up in
 * {@code docs/ui/wispr-dictionary-style.md}.
 */
public final class StyleContexts {
    public static final String FILE_NAME = "pp_style_contexts";

    public static final String PERSONAL = "personal";
    public static final String WORK = "work";
    public static final String EMAIL = "email";
    public static final String OTHER = "other";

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
