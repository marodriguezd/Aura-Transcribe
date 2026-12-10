package com.marodriguezd.auratranscribe;

import java.io.File;
import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class AppProfileRules {
    public static final String FILE_NAME = MarkerStore.PP_APP_PROFILES;
    public static final int MAX_PACKAGE_LENGTH = DictationContext.MAX_APP_PACKAGE_LENGTH;

    private static final Object IO_LOCK = new Object();
    private final File filesDir;

    public AppProfileRules(File filesDir) { this.filesDir = filesDir; }

    public static boolean isValidPackageName(String appPackage) {
        if (appPackage == null || appPackage.isEmpty() || appPackage.length() > MAX_PACKAGE_LENGTH
                || ".".equals(appPackage) || "..".equals(appPackage)) return false;
        return appPackage.matches("[A-Za-z0-9._-]+");
    }

    public static boolean isValidProfileId(String profileId) {
        return profileId != null && PromptProfiles.isSafeId(profileId)
                && profileId.equals(profileId.trim());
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
            String pkg = trimmed.substring(0, eq).trim(), profileId = trimmed.substring(eq + 1).trim();
            if (isValidPackageName(pkg) && isValidProfileId(profileId)) rules.put(pkg, profileId);
        }
        return rules;
    }

    public boolean putRule(String appPackage, String profileId) {
        if (filesDir == null || !isValidPackageName(appPackage)
                || !isValidProfileId(profileId)) return false;
        synchronized (IO_LOCK) {
            Map<String, String> rules = loadAll();
            rules.put(appPackage, profileId);
            return saveAllLocked(rules);
        }
    }

    public boolean removeRule(String appPackage) {
        if (filesDir == null || !isValidPackageName(appPackage)) return false;
        synchronized (IO_LOCK) {
            Map<String, String> rules = loadAll();
            return rules.remove(appPackage) == null || saveAllLocked(rules);
        }
    }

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

    public String resolveProfileId(String appPackage, String fallbackProfileId,
                                   Set<String> availableProfileIds) {
        return resolveProfileId(loadAll(), appPackage, fallbackProfileId, availableProfileIds);
    }

    static String resolveProfileId(Map<String, String> rules, String appPackage,
                                   String fallbackProfileId, Set<String> availableProfileIds) {
        if (rules == null || rules.isEmpty() || appPackage == null) return fallbackProfileId;
        String pkg = appPackage.trim();
        if (pkg.isEmpty()) return fallbackProfileId;
        String mapped = rules.get(pkg);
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
