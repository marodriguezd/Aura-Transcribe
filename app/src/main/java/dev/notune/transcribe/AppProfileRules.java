package dev.notune.transcribe;

import java.io.File;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Storage and resolution for per-app post-processing prompt profile rules.
 *
 * <p>Backed by a single marker file ({@code filesDir()/pp_app_profiles}) with
 * one {@code packageName=profileId} mapping per UTF-8 line, written atomically
 * via {@link MarkerFileHelper#writeStringToFile}.</p>
 *
 * <p>Deliberately free of {@code android.*} imports so every validation,
 * serialization, pruning, and resolution rule is directly unit-testable on the
 * JVM.</p>
 */
public final class AppProfileRules {

    /** Marker file name under {@code filesDir()}. */
    public static final String FILE_NAME = "pp_app_profiles";

    /** Maximum allowed app package name length. */
    public static final int MAX_PACKAGE_LENGTH = DictationContext.MAX_APP_PACKAGE_LENGTH;

    private static final Object IO_LOCK = new Object();

    private final File filesDir;

    public AppProfileRules(File filesDir) {
        this.filesDir = filesDir;
    }

    /**
     * Validates an Android package name for rule storage: non-empty, at most
     * {@value #MAX_PACKAGE_LENGTH} characters, containing only
     * {@code [a-zA-Z0-9._-]} (rejecting whitespace, {@code =}, line breaks, and
     * path traversal segments).
     */
    public static boolean isValidPackageName(String appPackage) {
        if (appPackage == null || appPackage.isEmpty()) return false;
        if (appPackage.length() > MAX_PACKAGE_LENGTH) return false;
        if (".".equals(appPackage) || "..".equals(appPackage)) return false;
        for (int i = 0; i < appPackage.length(); i++) {
            char c = appPackage.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-';
            if (!allowed) return false;
        }
        return true;
    }

    /**
     * Validates a target profile id using {@link PromptProfiles#isSafeId},
     * additionally requiring no leading or trailing whitespace.
     */
    public static boolean isValidProfileId(String profileId) {
        if (profileId == null || !PromptProfiles.isSafeId(profileId)) return false;
        return profileId.equals(profileId.trim());
    }

    /**
     * Loads all valid {@code packageName -> profileId} rules sorted by package
     * name. Blank and malformed lines are ignored.
     */
    public Map<String, String> loadAll() {
        if (filesDir == null) return Collections.emptyMap();
        String raw = MarkerFileHelper.readStringFromFile(filesDir, FILE_NAME, null);
        if (raw == null || raw.isEmpty()) {
            return new TreeMap<>();
        }
        Map<String, String> rules = new TreeMap<>();
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            if (line == null) continue;
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            int eq = trimmed.indexOf('=');
            if (eq <= 0 || eq >= trimmed.length() - 1) continue;
            String pkg = trimmed.substring(0, eq).trim();
            String profileId = trimmed.substring(eq + 1).trim();
            if (!isValidPackageName(pkg) || !isValidProfileId(profileId)) continue;
            rules.put(pkg, profileId);
        }
        return rules;
    }

    /**
     * Adds or updates a rule mapping {@code appPackage} to {@code profileId}.
     *
     * @return {@code true} if the rule was valid and durably written
     */
    public boolean putRule(String appPackage, String profileId) {
        if (filesDir == null) return false;
        if (!isValidPackageName(appPackage) || !isValidProfileId(profileId)) {
            return false;
        }
        synchronized (IO_LOCK) {
            Map<String, String> rules = loadAll();
            rules.put(appPackage, profileId);
            return saveAllLocked(rules);
        }
    }

    /**
     * Removes any rule for {@code appPackage}.
     *
     * @return {@code true} if the package name was valid and the store is now
     *         free of that rule
     */
    public boolean removeRule(String appPackage) {
        if (filesDir == null || !isValidPackageName(appPackage)) return false;
        synchronized (IO_LOCK) {
            Map<String, String> rules = loadAll();
            if (rules.remove(appPackage) == null) {
                return true;
            }
            return saveAllLocked(rules);
        }
    }

    /**
     * Removes any rule whose target profile id is neither
     * {@link PromptProfiles#DEFAULT_ID} nor present in {@code validIds}.
     *
     * @return the number of dangling rules removed
     */
    public int pruneMissingProfiles(Set<String> validIds) {
        if (filesDir == null) return 0;
        synchronized (IO_LOCK) {
            Map<String, String> rules = loadAll();
            int removed = 0;
            Iterator<Map.Entry<String, String>> it = rules.entrySet().iterator();
            while (it.hasNext()) {
                String profileId = it.next().getValue();
                boolean exists = PromptProfiles.DEFAULT_ID.equals(profileId)
                        || (validIds != null && validIds.contains(profileId));
                if (!exists) {
                    it.remove();
                    removed++;
                }
            }
            if (removed > 0) {
                saveAllLocked(rules);
            }
            return removed;
        }
    }

    /**
     * Resolves the effective prompt profile id for {@code appPackage}.
     *
     * <p>Returns the mapped profile id when a rule exists for
     * {@code appPackage} and that profile is either
     * {@link PromptProfiles#DEFAULT_ID} or present in
     * {@code availableProfileIds}; otherwise returns {@code fallbackProfileId}.</p>
     */
    public String resolveProfileId(String appPackage, String fallbackProfileId,
                                   Set<String> availableProfileIds) {
        return resolveProfileId(loadAll(), appPackage, fallbackProfileId, availableProfileIds);
    }

    /** Pure resolution helper over an in-memory rule map. */
    static String resolveProfileId(Map<String, String> rules, String appPackage,
                                   String fallbackProfileId, Set<String> availableProfileIds) {
        if (rules == null || rules.isEmpty() || appPackage == null) {
            return fallbackProfileId;
        }
        String pkg = appPackage.trim();
        if (pkg.isEmpty()) {
            return fallbackProfileId;
        }
        String mapped = rules.get(pkg);
        if (mapped == null) {
            return fallbackProfileId;
        }
        if (PromptProfiles.DEFAULT_ID.equals(mapped)
                || (availableProfileIds != null && availableProfileIds.contains(mapped))) {
            return mapped;
        }
        return fallbackProfileId;
    }

    private boolean saveAllLocked(Map<String, String> rules) {
        if (rules.isEmpty()) {
            return MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, "");
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : rules.entrySet()) {
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return MarkerFileHelper.writeStringToFile(filesDir, FILE_NAME, sb.toString());
    }
}
