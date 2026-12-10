package com.marodriguezd.auratranscribe;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Backup of the user's dictionary and settings as one JSON document,
 * exported and imported through the Storage Access Framework (the UI
 * lives in {@code MainActivity}; this class is the pure format + store
 * logic, unit-testable on the JVM).
 *
 * <p>Format (version {@link #FORMAT_VERSION}):
 * <pre>{@code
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
 * }</pre>
 *
 * <p>Settings are the marker files of {@link MarkerStore} with three
 * deliberate exclusions, applied on export <em>and</em> on import (a
 * crafted file cannot smuggle them back):
 * <ul>
 *   <li>Credentials and credential-migration state
 *       ({@code pp_api_key*}, {@code pp_migrated}) — a backup must never
 *       carry the encrypted API key or its tombstones.</li>
 *   <li>Transient or per-device state ({@code floating_snoozed},
 *       {@code floating_bubble_pos}, {@code subtitle_overlay_y}) — a
 *       snooze deadline and on-screen geometry of another device are
 *       meaningless here.</li>
 *   <li>The content stores ({@code custom_words},
 *       {@code custom_words_candidates}, {@code dictation_history},
 *       {@code notes}) — the dictionary travels in its own section;
 *       history and notes are not settings.</li>
 * </ul>
 * Flag markers are existence-based with empty content, so a settings
 * entry with an empty value restores an empty file, and a marker absent
 * from the file is left untouched: import restores what the file
 * carries, it never wipes what it does not mention.
 *
 * <p>Import is validate-first: {@link #parse(String)} checks the whole
 * document (version present and supported, known sections well-typed)
 * and throws {@link BackupFormatException} before anything is written,
 * so a malformed file applies nothing at all. Unknown keys are ignored
 * at every level, and unknown settings markers are dropped, so a backup
 * from a newer version degrades gracefully instead of failing.
 */
public final class BackupArchive {
    public static final int FORMAT_VERSION = 1;
    static final String APP_ID = "aura-transcribe";

    /** Markers that never travel in a backup, in either direction. */
    static final String[] NEVER_EXPORTED = {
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
    };

    private BackupArchive() {
    }

    /** The backup document is not a valid Aura backup of a supported version. */
    public static final class BackupFormatException extends Exception {
        BackupFormatException(String message) {
            super(message);
        }
    }

    /** One validated backup, ready to apply. All collections are owned copies. */
    public static final class Data {
        public final List<String> words;
        public final Map<String, Integer> candidates;
        public final Map<String, String> settings;
        public final Map<String, String> prompts;
        /**
         * Whether the document carries a dictionary section at all. The
         * dictionary applies with replace semantics, so an absent section
         * must leave the current dictionary untouched instead of wiping
         * it; a present-but-empty section is an explicit empty dictionary.
         */
        public final boolean hasDictionary;

        Data(List<String> words, Map<String, Integer> candidates,
             Map<String, String> settings, Map<String, String> prompts,
             boolean hasDictionary) {
            this.words = words;
            this.candidates = candidates;
            this.settings = settings;
            this.prompts = prompts;
            this.hasDictionary = hasDictionary;
        }
    }

    static boolean isNeverExported(String markerName) {
        for (String name : NEVER_EXPORTED) {
            if (name.equals(markerName)) return true;
        }
        return false;
    }

    /** A marker may travel only if it is registered and not excluded. */
    static boolean isExportableMarker(String markerName) {
        return MarkerStore.isKnown(markerName) && !isNeverExported(markerName);
    }

    /** Reads the current dictionary, settings and prompts into a {@link Data}. */
    public static Data read(File filesDir) {
        List<String> words = new ArrayList<>();
        String rawWords = MarkerFileHelper.readStringFromFile(
                filesDir, MarkerStore.CUSTOM_WORDS, "");
        Set<String> parsed = CorrectionLearner.parseCustomWords(rawWords);
        words.addAll(parsed);

        Map<String, Integer> candidates =
                new LinkedHashMap<>(new CorrectionLearner(filesDir).loadCandidates());

        Map<String, String> settings = new LinkedHashMap<>();
        for (String name : MarkerStore.ALL) {
            if (!isExportableMarker(name)) continue;
            File file = new File(filesDir, name);
            if (!file.isFile()) continue;
            String content = MarkerFileHelper.readStringFromFile(filesDir, name, null);
            if (content != null) settings.put(name, content);
        }

        Map<String, String> prompts = new LinkedHashMap<>();
        for (String id : PromptProfiles.customIds(filesDir)) {
            String body = PromptProfiles.read(filesDir, id);
            if (body != null) prompts.put(id, body);
        }
        return new Data(words, candidates, settings, prompts, true);
    }

    /** Serializes {@link #read(File)} to the JSON document the user saves. */
    public static String exportJson(File filesDir, long exportedAtMillis) throws JSONException {
        Data data = read(filesDir);
        JSONObject root = new JSONObject();
        root.put("app", APP_ID);
        root.put("version", FORMAT_VERSION);
        root.put("exported_at", exportedAtMillis);

        JSONObject dictionary = new JSONObject();
        JSONArray words = new JSONArray();
        for (String word : data.words) words.put(word);
        dictionary.put("words", words);
        JSONObject candidates = new JSONObject();
        for (Map.Entry<String, Integer> entry : data.candidates.entrySet()) {
            candidates.put(entry.getKey(), entry.getValue().intValue());
        }
        dictionary.put("candidates", candidates);
        root.put("dictionary", dictionary);

        JSONObject settings = new JSONObject();
        for (Map.Entry<String, String> entry : data.settings.entrySet()) {
            settings.put(entry.getKey(), entry.getValue());
        }
        root.put("settings", settings);

        JSONObject prompts = new JSONObject();
        for (Map.Entry<String, String> entry : data.prompts.entrySet()) {
            prompts.put(entry.getKey(), entry.getValue());
        }
        root.put("prompts", prompts);
        return root.toString(2);
    }

    /**
     * Validates a backup document end to end. Nothing is written here;
     * any defect throws and the caller applies nothing.
     */
    public static Data parse(String json) throws BackupFormatException {
        if (json == null || json.trim().isEmpty()) {
            throw new BackupFormatException("empty document");
        }
        JSONObject root;
        try {
            root = new JSONObject(json);
        } catch (JSONException e) {
            throw new BackupFormatException("not a JSON object");
        }
        if (root.has("app") && !APP_ID.equals(root.optString("app", ""))) {
            throw new BackupFormatException("not an Aura backup");
        }
        if (!root.has("version")) {
            throw new BackupFormatException("missing version");
        }
        // The version must be a JSON number: JSONObject.getInt coerces a
        // numeric string ("1") to an int, which would let a mistyped or
        // hand-edited document through the format check.
        Object versionValue = root.opt("version");
        if (!(versionValue instanceof Number)) {
            throw new BackupFormatException("version is not a number");
        }
        int version = ((Number) versionValue).intValue();
        if (version != FORMAT_VERSION) {
            throw new BackupFormatException("unsupported version " + version);
        }

        List<String> words = new ArrayList<>();
        Map<String, Integer> candidates = new LinkedHashMap<>();
        JSONObject dictionary = optObject(root, "dictionary");
        boolean hasDictionary = dictionary != null;
        if (dictionary != null) {
            if (dictionary.has("words")) {
                JSONArray array;
                try {
                    array = dictionary.getJSONArray("words");
                } catch (JSONException e) {
                    throw new BackupFormatException("dictionary.words is not an array");
                }
                for (int i = 0; i < array.length(); i++) {
                    Object item = array.opt(i);
                    if (!(item instanceof String)) {
                        throw new BackupFormatException("dictionary.words holds a non-string");
                    }
                    String word = ((String) item).trim();
                    if (!word.isEmpty() && !word.contains("\n") && !words.contains(word)) {
                        words.add(word);
                    }
                }
            }
            JSONObject candidatesObject = optObject(dictionary, "candidates");
            if (candidatesObject != null) {
                JSONArray names = candidatesObject.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String word = names.optString(i, "");
                        Object value = candidatesObject.opt(word);
                        if (!(value instanceof Number)) {
                            throw new BackupFormatException(
                                    "dictionary.candidates holds a non-number");
                        }
                        int count = ((Number) value).intValue();
                        if (!word.trim().isEmpty() && count > 0) {
                            candidates.put(word.trim(), count);
                        }
                    }
                }
            }
        }

        Map<String, String> settings = new LinkedHashMap<>();
        JSONObject settingsObject = optObject(root, "settings");
        if (settingsObject != null) {
            JSONArray names = settingsObject.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String name = names.optString(i, "");
                    Object value = settingsObject.opt(name);
                    if (!(value instanceof String)) {
                        throw new BackupFormatException("settings holds a non-string value");
                    }
                    if (isExportableMarker(name)) {
                        settings.put(name, (String) value);
                    }
                }
            }
        }

        Map<String, String> prompts = new LinkedHashMap<>();
        JSONObject promptsObject = optObject(root, "prompts");
        if (promptsObject != null) {
            JSONArray names = promptsObject.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String id = names.optString(i, "");
                    Object value = promptsObject.opt(id);
                    if (!(value instanceof String)) {
                        throw new BackupFormatException("prompts holds a non-string value");
                    }
                    // Prompt ids are profile names (spaces and
                    // parentheses included); the store's own safety rule
                    // is the contract, plus the built-in reservation.
                    if (PromptProfiles.isSafeId(id)
                            && !PromptProfiles.isBuiltInId(id)) {
                        prompts.put(id, (String) value);
                    }
                }
            }
        }
        return new Data(words, candidates, settings, prompts, hasDictionary);
    }

    private static JSONObject optObject(JSONObject parent, String key)
            throws BackupFormatException {
        if (!parent.has(key)) return null;
        Object value = parent.opt(key);
        if (value == null || value == JSONObject.NULL) return null;
        if (!(value instanceof JSONObject)) {
            throw new BackupFormatException(key + " is not an object");
        }
        return (JSONObject) value;
    }

    /**
     * Applies a validated backup. When the file carries a dictionary
     * section, the dictionary and candidates are replaced by its
     * content; each settings marker present in
     * the file is written (an empty value restores an empty flag file);
     * markers the file does not mention are left untouched. Every write
     * goes through the same atomic writers the app itself uses.
     */
    public static void apply(File filesDir, Data data) {
        if (data.hasDictionary) {
            StringBuilder words = new StringBuilder();
            for (String word : data.words) {
                if (words.length() > 0) words.append('\n');
                words.append(word);
            }
            MarkerFileHelper.writeStringToFile(
                    filesDir, MarkerStore.CUSTOM_WORDS, words.toString());

            // The candidates file format is CorrectionLearner's own
            // ("word=count" lines); there is no public setter, so the import
            // writes it in exactly the format its loader parses.
            StringBuilder candidates = new StringBuilder();
            for (Map.Entry<String, Integer> entry : data.candidates.entrySet()) {
                if (candidates.length() > 0) candidates.append('\n');
                candidates.append(entry.getKey()).append('=')
                        .append(entry.getValue().intValue());
            }
            MarkerFileHelper.writeStringToFile(
                    filesDir, MarkerStore.CUSTOM_WORDS_CANDIDATES, candidates.toString());
        }

        for (Map.Entry<String, String> entry : data.settings.entrySet()) {
            String name = entry.getKey();
            String value = entry.getValue();
            if (value.isEmpty()) {
                // Flag marker: presence is the value. MarkerFileHelper
                // deletes on empty writes, so restore presence directly.
                File file = new File(filesDir, name);
                if (!file.exists()) {
                    try {
                        file.createNewFile();
                    } catch (IOException ignored) {
                        // Best effort like every other marker write path.
                    }
                }
            } else {
                MarkerFileHelper.writeStringToFile(filesDir, name, value);
            }
        }

        for (Map.Entry<String, String> entry : data.prompts.entrySet()) {
            PromptProfiles.write(filesDir, entry.getKey(), entry.getValue());
        }
    }
}
