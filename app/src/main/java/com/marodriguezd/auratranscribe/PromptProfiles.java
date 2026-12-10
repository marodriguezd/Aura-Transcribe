package com.marodriguezd.auratranscribe;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class PromptProfiles {
    public static final String DIR_NAME = "pp_prompts";
    public static final String DEFAULT_ID = "default";
    public static final String FORMAL_ID = "formal";
    public static final String CASUAL_ID = "casual";
    public static final String VERY_CASUAL_ID = "very casual";
    static final int MAX_NAME_LENGTH = 60;

    private PromptProfiles() { }

    public static File dir(File filesDir) { return new File(filesDir, DIR_NAME); }

    public static boolean isBuiltInId(String id) {
        return id != null && (id.equals(DEFAULT_ID) || id.equals(FORMAL_ID)
                || id.equals(CASUAL_ID) || id.equals(VERY_CASUAL_ID));
    }

    public static List<String> customIds(File filesDir) {
        File[] files = dir(filesDir).listFiles();
        List<String> ids = new ArrayList<>();
        if (files == null) return ids;
        for (File file : files) {
            String name = file.getName();
            if (file.isFile() && !isBuiltInId(name)
                    && !name.contains(MarkerFileHelper.TEMP_MARKER)) {
                ids.add(name);
            }
        }
        ids.sort((a, b) -> {
            int byName = a.toLowerCase(Locale.ROOT).compareTo(b.toLowerCase(Locale.ROOT));
            return byName != 0 ? byName : a.compareTo(b);
        });
        return ids;
    }

    public static String read(File filesDir, String id) {
        if (!isSafeId(id)) return null;
        String body = MarkerFileHelper.readStringFromFile(dir(filesDir), id, null);
        return body == null || body.trim().isEmpty() ? null : body;
    }

    public static boolean write(File filesDir, String id, String body) {
        if (!isSafeId(id) || body == null || body.trim().isEmpty()) return false;
        File dir = dir(filesDir);
        if (!dir.isDirectory() && !dir.mkdirs()) return false;
        return MarkerFileHelper.writeStringToFile(dir, id, body);
    }

    public static boolean delete(File filesDir, String id) {
        if (!isSafeId(id)) return false;
        File file = new File(dir(filesDir), id);
        return !file.exists() || file.delete();
    }

    public static String sanitizeName(String raw) {
        if (raw == null) return null;
        StringBuilder out = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            out.append(c == '/' || c == '\\' || c < 0x20 || c == 0x7F ? ' ' : c);
        }
        String name = out.toString().trim().replaceAll("\\s+", " ");
        while (name.contains(MarkerFileHelper.TEMP_MARKER)) name = name.replace(MarkerFileHelper.TEMP_MARKER, "");
        name = name.trim().replaceAll("\\s+", " ");
        if (name.length() > MAX_NAME_LENGTH) name = name.substring(0, MAX_NAME_LENGTH).trim();
        return name.isEmpty() || name.equals(".") || name.equals("..") ? null : name;
    }

    public static String uniqueId(File filesDir, String name) {
        String base = sanitizeName(name);
        if (base == null) return null;
        String candidate = base;
        int suffix = 2;
        while (isBuiltInId(candidate) || new File(dir(filesDir), candidate).exists()) {
            String tag = " (" + suffix + ")";
            int keep = Math.min(base.length(), MAX_NAME_LENGTH - tag.length());
            candidate = base.substring(0, keep).trim() + tag;
            if (++suffix > 1000) return null;
        }
        return candidate;
    }

    static boolean isSafeId(String id) {
        return id != null && !id.isEmpty() && !id.equals(".") && !id.equals("..")
                && !id.contains("/") && !id.contains("\\")
                && !id.matches(".*[\\x00-\\x1F\\x7F].*");
    }
}
