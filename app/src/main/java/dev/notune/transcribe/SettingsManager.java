package dev.notune.transcribe;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public class SettingsManager implements PostProcessor.PostProcessorSettings {
    private static final String TAG = "SettingsManager";
    private static final String PREFS_NAME = "transcribe_settings";
    private static final String LEGACY_KEY_POST_PROCESS_ENABLED = "post_process_enabled";
    private static final String LEGACY_KEY_PROVIDER = "pp_provider";
    private static final String LEGACY_KEY_API_URL = "api_url";
    private static final String LEGACY_KEY_MODEL_NAME = "model_name";
    private static final String LEGACY_KEY_SYSTEM_PROMPT = "system_prompt";
    private static final String LEGACY_KEY_API_KEY = "api_key";
    private static final String LEGACY_ENCRYPTED_PREFS_NAME = PREFS_NAME + "_encrypted";
    private static final String PP_ENABLED_FILE = MarkerStore.PP_ENABLED;
    private static final String PP_PROVIDER_FILE = MarkerStore.PP_PROVIDER;
    private static final String PP_API_URL_FILE = MarkerStore.PP_API_URL;
    private static final String PP_MODEL_FILE = MarkerStore.PP_MODEL;
    private static final String PP_PROMPT_FILE = MarkerStore.PP_PROMPT;
    private static final String PP_PROMPT_PROFILE_FILE = MarkerStore.PP_PROMPT_PROFILE;
    private static final String PP_VOICE_EDIT_FILE = MarkerStore.PP_VOICE_EDIT;
    private static final String PP_LOCAL_THREADS_FILE = MarkerStore.PP_LOCAL_THREADS;
    private static final String PP_LOCAL_CTX_FILE = MarkerStore.PP_LOCAL_CTX;
    private static final String PP_API_KEY_FILE = SecureCredentialStore.LEGACY_MARKER_FILE;
    private static final String MIC_MODE_FILE = MarkerStore.MIC_MODE;
    private static final String AUTO_LEARN_WORDS_FILE = MarkerStore.AUTO_LEARN_WORDS;
    private static final String FLOATING_FIELD_SCOPE_FILE = MarkerStore.FLOATING_FIELD_SCOPE;
    private static final String MIGRATION_SENTINEL = MarkerStore.MIGRATION_SENTINEL;
    private static final String DEFAULT_API_URL = "https://api.openai.com/v1";
    private static final String DEFAULT_MODEL = "gpt-4o-mini";

    public static boolean isProviderAvailable(String id) {
        if (id == null) return false;
        for (Provider p : PROVIDERS) {
            if (p.id.equals(id)) return true;
        }
        return false;
    }

    public static boolean resolveEnabledOnSave(String providerId, boolean requested) {
        return requested && isProviderAvailable(providerId);
    }

    public static final class Provider {
        public final String id;
        public final String label;
        public final String baseUrl;
        public final String defaultModel;

        Provider(String id, String label, String baseUrl, String defaultModel) {
            this.id = id;
            this.label = label;
            this.baseUrl = baseUrl;
            this.defaultModel = defaultModel;
        }
    }

    public static final String PROVIDER_LOCAL_LLM = "local_llm";

    public static final Provider[] PROVIDERS = new Provider[] {
        new Provider(PROVIDER_LOCAL_LLM, "On-Device GGUF (Local)", null, ""),
        new Provider("groq",      "Groq",       "https://api.groq.com/openai/v1",       "llama-3.3-70b-versatile"),
        new Provider("openai",    "OpenAI",     "https://api.openai.com/v1",            "gpt-4o-mini"),
        new Provider("cerebras",  "Cerebras",   "https://api.cerebras.ai/v1",           "llama-3.3-70b"),
        new Provider("openrouter","OpenRouter", "https://openrouter.ai/api/v1",         "meta-llama/llama-3.3-70b-instruct"),
        new Provider("mistral",   "Mistral",    "https://api.mistral.ai/v1",            "mistral-small-latest"),
        new Provider("together",  "Together",   "https://api.together.xyz/v1",          "meta-llama/Llama-3.3-70B-Instruct-Turbo"),
        new Provider("ollama",    "Ollama (local)", "http://localhost:11434/v1",        "llama3.2"),
        new Provider("custom",    "Custom",     null,                                    ""),
    };

    public static Provider providerById(String id) {
        for (Provider p : PROVIDERS) {
            if (p.id.equals(id)) return p;
        }
        return PROVIDERS[PROVIDERS.length - 1];
    }

    private static final CredentialOperations CREDENTIAL_OPS = new CredentialOperations(
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "credential-ops");

                thread.setDaemon(true);
                return thread;
            }),
            message -> Log.e(TAG, message));
    private static volatile Boolean sCachedMarkerEnabled = null;
    private static volatile String sCachedProviderId = null;
    private final Context appContext;

    public SettingsManager(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public boolean isPostProcessSwitchedOn() {
        return isPostProcessMarkerSet()
                && isProviderAvailable(getProviderId());
    }

    public boolean isPostProcessMarkerSet() {
        Boolean cached = sCachedMarkerEnabled;
        if (cached != null) return cached;
        boolean exists = MarkerFileHelper.exists(appContext, PP_ENABLED_FILE);
        sCachedMarkerEnabled = exists;
        return exists;
    }

    public static boolean resolvePostProcessConfigured(String providerId,
                                                      ApiKeyRead credential) {
        return resolvePostProcessConfigured(providerId, credential, false, false);
    }

    public static boolean resolvePostProcessConfigured(String providerId,
                                                      ApiKeyRead credential,
                                                      boolean hasValidLocalModel,
                                                      boolean isLocalNativeAvailable) {
        if (!isProviderAvailable(providerId)) {
            return false;
        }
        if (PROVIDER_LOCAL_LLM.equals(providerId)) {
            return hasValidLocalModel && isLocalNativeAvailable;
        }
        return credential != null && credential.hasCredential();
    }

    public static boolean resolvePostProcessEnabled(boolean switchedOn, String providerId,
                                                   ApiKeyRead credential) {
        return resolvePostProcessEnabled(switchedOn, providerId, credential, false, false);
    }

    public static boolean resolvePostProcessEnabled(boolean switchedOn, String providerId,
                                                   ApiKeyRead credential,
                                                   boolean hasValidLocalModel,
                                                   boolean isLocalNativeAvailable) {
        return switchedOn && resolvePostProcessConfigured(
                providerId, credential, hasValidLocalModel, isLocalNativeAvailable);
    }

    public void setPostProcessEnabled(boolean enabled) {
        boolean effective = enabled && isProviderAvailable(getProviderId());
        sCachedMarkerEnabled = effective;
        MarkerFileHelper.setExists(appContext, PP_ENABLED_FILE, effective);
        if (!effective) {
            unloadLocalLlmAsync();
        }
    }

    public void setPostProcessEnabledAsync(boolean enabled) {
        final boolean effective = enabled && isProviderAvailable(getProviderId());
        sCachedMarkerEnabled = effective;
        CREDENTIAL_OPS.submit(() -> {
            MarkerFileHelper.setExists(appContext, PP_ENABLED_FILE, effective);
            if (!effective) {
                LocalLlmBridge.unloadIfLoaded();
            }
            return true;
        }, null, null);
    }

    public void readApiKey(Executor callbackExecutor, Consumer<ApiKeyRead> callback) {
        if (callback == null) return;
        CREDENTIAL_OPS.submitValue(this::readApiKeyOnLane, callbackExecutor,
                result -> callback.accept(result != null ? result : ApiKeyRead.unreadable()));
    }

    public void readPostProcessEnabled(Executor callbackExecutor, Consumer<Boolean> callback) {
        if (callback == null) return;
        CREDENTIAL_OPS.submitValue(
                () -> {
                    String providerId = getProviderId();
                    boolean switchedOn = isPostProcessSwitchedOn();
                    if (PROVIDER_LOCAL_LLM.equals(providerId)) {
                        return resolvePostProcessEnabled(
                                switchedOn,
                                providerId,
                                null,
                                getLocalLlmModelStore().hasValidActiveModel(),
                                LocalLlmBridge.isNativeAvailable());
                    }
                    return resolvePostProcessEnabled(switchedOn, providerId, readApiKeyOnLane());
                },
                callbackExecutor,
                enabled -> callback.accept(Boolean.TRUE.equals(enabled)));
    }

    public void readPostProcessConfigured(Executor callbackExecutor, Consumer<Boolean> callback) {
        if (callback == null) return;
        CREDENTIAL_OPS.submitValue(
                () -> {
                    String providerId = getProviderId();
                    if (PROVIDER_LOCAL_LLM.equals(providerId)) {
                        return resolvePostProcessConfigured(
                                providerId,
                                null,
                                getLocalLlmModelStore().hasValidActiveModel(),
                                LocalLlmBridge.isNativeAvailable());
                    }
                    return resolvePostProcessConfigured(providerId, readApiKeyOnLane());
                },
                callbackExecutor,
                configured -> callback.accept(Boolean.TRUE.equals(configured)));
    }

    private ApiKeyRead readApiKeyOnLane() {
        File filesDir = appContext.getFilesDir();
        return CredentialRead.gather(
                filesDir,
                secureStore(filesDir),
                () -> readMarker(PP_API_KEY_FILE),
                encoded -> {
                    try {
                        return new String(
                                Base64.decode(encoded, Base64.NO_WRAP), StandardCharsets.UTF_8);
                    } catch (Exception e) {
                        Log.e(TAG, "Failed to decode API key from marker: "
                                + e.getClass().getSimpleName());
                        return null;
                    }
                },
                message -> Log.e(TAG, message));
    }

    public String getApiUrl() {
        String value = readMarker(PP_API_URL_FILE);
        return (value == null || value.isEmpty()) ? DEFAULT_API_URL : value;
    }

    public void setApiUrl(String url) {
        writeMarker(PP_API_URL_FILE, url);
    }

    public String getProviderId() {
        String cached = sCachedProviderId;
        if (cached != null) return cached;
        String value = readMarker(PP_PROVIDER_FILE);
        String resolved = (value == null || value.isEmpty()) ? "custom" : value;
        sCachedProviderId = resolved;
        return resolved;
    }

    public void setProviderId(String id) {
        String resolved = (id == null || id.isEmpty()) ? "custom" : id;
        sCachedProviderId = resolved;
        writeMarker(PP_PROVIDER_FILE, id);
        if (!PROVIDER_LOCAL_LLM.equals(resolved)) {
            unloadLocalLlmAsync();
        }
    }

    public LocalLlmModelStore getLocalLlmModelStore() {
        return new LocalLlmModelStore(appContext.getFilesDir());
    }

    @Override
    public String getLocalModelPath() {
        File active = getLocalLlmModelStore().resolveActiveModelFile();
        return active != null ? active.getAbsolutePath() : "";
    }

    @Override
    public int getLocalThreads() {
        return LocalLlmBridge.clampThreads(readIntMarker(PP_LOCAL_THREADS_FILE,
                DeviceMemoryPolicy.BASELINE_THREADS));
    }

    public void setLocalThreads(int threads) {
        writeMarker(PP_LOCAL_THREADS_FILE, String.valueOf(LocalLlmBridge.clampThreads(threads)));
    }

    @Override
    public int getLocalContextSize() {
        return LocalLlmBridge.clampContextSize(readIntMarker(PP_LOCAL_CTX_FILE,
                DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE));
    }

    public void setLocalContextSize(int contextSize) {
        writeMarker(PP_LOCAL_CTX_FILE,
                String.valueOf(LocalLlmBridge.clampContextSize(contextSize)));
    }

    @Override
    public DeviceMemoryPolicy.RamTier getDeviceRamTier() {
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) appContext.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                return DeviceMemoryPolicy.classifyTier(mi.totalMem, am.isLowRamDevice());
            }
        } catch (Exception ignored) {
        }
        return DeviceMemoryPolicy.RamTier.BASELINE_4GB;
    }

    private int readIntMarker(String fileName, int defaultValue) {
        String raw = readMarker(fileName);
        if (raw == null || raw.trim().isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private static void unloadLocalLlmAsync() {
        CREDENTIAL_OPS.submit(() -> {
            LocalLlmBridge.unloadIfLoaded();
            return true;
        }, null, null);
    }

    public String getEffectiveApiUrl() {
        Provider p = providerById(getProviderId());
        if (p.baseUrl != null) return p.baseUrl;
        return getApiUrl();
    }

    public interface ApiKeyCallback {
        void onApiKeySaved(boolean saved);
    }

    public void setApiKey(String key, Executor callbackExecutor, ApiKeyCallback callback) {
        boolean delete = (key == null || key.isEmpty());
        CREDENTIAL_OPS.submit(
                () -> delete ? deleteCredential() : storeCredential(key),
                callbackExecutor,
                callback == null ? null : callback::onApiKeySaved);
    }

    private boolean storeCredential(String key) {
        return credentialMigration(appContext, legacyPrefs(appContext)).store(key);
    }

    private boolean deleteCredential() {
        return credentialMigration(appContext, legacyPrefs(appContext)).forget();
    }

    public String getModelName() {
        String value = readMarker(PP_MODEL_FILE);
        return (value == null || value.isEmpty()) ? DEFAULT_MODEL : value;
    }

    public void setModelName(String model) {
        writeMarker(PP_MODEL_FILE, model);
    }

    public String getActivePromptBody() {
        return getPromptBody(getActivePromptProfileId());
    }

    public static final String PROMPT_DEFAULT_ID = PromptProfiles.DEFAULT_ID;
    public static final String PROMPT_FORMAL_ID = PromptProfiles.FORMAL_ID;
    public static final String PROMPT_CASUAL_ID = PromptProfiles.CASUAL_ID;
    public static final String PROMPT_VERY_CASUAL_ID = PromptProfiles.VERY_CASUAL_ID;

    public List<String> getPromptProfileIds() {
        List<String> ids = new ArrayList<>();
        ids.add(PROMPT_DEFAULT_ID);
        ids.add(PROMPT_FORMAL_ID);
        ids.add(PROMPT_CASUAL_ID);
        ids.add(PROMPT_VERY_CASUAL_ID);
        ids.addAll(PromptProfiles.customIds(appContext.getFilesDir()));
        return ids;
    }

    public String getPromptProfileLabel(String id) {
        if (PROMPT_DEFAULT_ID.equals(id)) {
            return appContext.getString(R.string.pp_prompt_default_name);
        }
        if (PROMPT_FORMAL_ID.equals(id)) {
            return appContext.getString(R.string.pp_prompt_formal_name);
        }
        if (PROMPT_CASUAL_ID.equals(id)) {
            return appContext.getString(R.string.pp_prompt_casual_name);
        }
        if (PROMPT_VERY_CASUAL_ID.equals(id)) {
            return appContext.getString(R.string.pp_prompt_very_casual_name);
        }
        return id;
    }

    public String getActivePromptProfileId() {
        String id = readMarker(PP_PROMPT_PROFILE_FILE);
        return (id == null || id.trim().isEmpty()) ? PROMPT_DEFAULT_ID : id.trim();
    }

    public void setActivePromptProfileId(String id) {
        writeMarker(PP_PROMPT_PROFILE_FILE,
                (id == null || id.trim().isEmpty()) ? PROMPT_DEFAULT_ID : id.trim());
    }

    public String getPromptBody(String id) {
        String stored = PromptProfiles.read(appContext.getFilesDir(), id);
        if (stored != null) return stored;
        if (PROMPT_DEFAULT_ID.equals(id)) {
            String legacy = readMarker(PP_PROMPT_FILE);
            if (legacy != null && !legacy.trim().isEmpty()) return legacy;
        }
        String builtIn = builtInPromptBody(id);
        if (builtIn != null) return builtIn;

        return getDefaultPrompt();
    }

    public String builtInPromptBody(String id) {
        if (id == null) return null;
        if (PROMPT_DEFAULT_ID.equals(id)) return getDefaultPrompt();
        int styleRes;
        if (PROMPT_FORMAL_ID.equals(id)) {
            styleRes = R.string.pp_style_formal;
        } else if (PROMPT_CASUAL_ID.equals(id)) {
            styleRes = R.string.pp_style_casual;
        } else if (PROMPT_VERY_CASUAL_ID.equals(id)) {
            styleRes = R.string.pp_style_very_casual;
        } else {
            return null;
        }
        return appContext.getString(R.string.pp_default_prompt)
                + "\n\n" + appContext.getString(styleRes);
    }

    public String getDefaultPrompt() {
        return appContext.getString(R.string.pp_default_prompt);
    }

    @Override
    public String getVoiceEditPrompt() {
        return appContext.getString(R.string.pp_voice_edit_prompt);
    }

    @Override
    public boolean isVoiceEditEnabled() {
        String value = readMarker(PP_VOICE_EDIT_FILE);
        if (value == null || value.isEmpty()) return true;
        return !"0".equals(value) && !"false".equalsIgnoreCase(value);
    }

    public void setVoiceEditEnabled(boolean enabled) {
        writeMarker(PP_VOICE_EDIT_FILE, enabled ? "1" : "0");
    }

    public AppProfileRules getAppProfileRules() {
        return new AppProfileRules(appContext.getFilesDir());
    }

    @Override
    public String getPromptBodyForApp(String appPackage) {
        if (appPackage == null || appPackage.trim().isEmpty()) {
            return getActivePromptBody();
        }
        String fallbackId = getActivePromptProfileId();
        String resolvedId = getAppProfileRules().resolveProfileId(
                appPackage, fallbackId, new HashSet<>(getPromptProfileIds()));
        return getPromptBody(resolvedId);
    }

    @Override
    public boolean isUsingDefaultBuiltInPromptForApp(String appPackage) {
        String resolvedId;
        if (appPackage == null || appPackage.trim().isEmpty()) {
            resolvedId = getActivePromptProfileId();
        } else {
            String fallbackId = getActivePromptProfileId();
            resolvedId = getAppProfileRules().resolveProfileId(
                    appPackage, fallbackId, new HashSet<>(getPromptProfileIds()));
        }
        if (!PROMPT_DEFAULT_ID.equals(resolvedId)) {
            return false;
        }
        String defaultPromptTrimmed = getDefaultPrompt().trim();
        String storedOverride = PromptProfiles.read(appContext.getFilesDir(), PROMPT_DEFAULT_ID);
        if (storedOverride != null && !storedOverride.trim().isEmpty()) {
            return storedOverride.trim().equals(defaultPromptTrimmed);
        }
        String legacy = readMarker(PP_PROMPT_FILE);
        if (legacy != null && !legacy.trim().isEmpty()) {
            return legacy.trim().equals(defaultPromptTrimmed);
        }
        return true;
    }

    public boolean savePromptBody(String id, String body) {
        if (id == null || id.trim().isEmpty()) return false;
        File filesDir = appContext.getFilesDir();
        String builtIn = builtInPromptBody(id);
        if (builtIn != null) {
            String trimmed = body == null ? "" : body.trim();
            if (trimmed.isEmpty() || trimmed.equals(builtIn.trim())) {
                boolean removed = PromptProfiles.delete(filesDir, id);
                if (PROMPT_DEFAULT_ID.equals(id)) {
                    writeMarker(PP_PROMPT_FILE, "");
                }
                return removed;
            }
        }
        return PromptProfiles.write(filesDir, id, body);
    }

    public String createPromptProfile(String name, String body) {
        File filesDir = appContext.getFilesDir();
        String id = PromptProfiles.uniqueId(filesDir, name);
        if (id == null) return null;
        return PromptProfiles.write(filesDir, id, body) ? id : null;
    }

    public boolean deletePromptProfile(String id) {
        if (id == null || PromptProfiles.isBuiltInId(id)) return false;
        boolean deleted = PromptProfiles.delete(appContext.getFilesDir(), id);
        if (deleted) {
            if (id.equals(getActivePromptProfileId())) {
                setActivePromptProfileId(PROMPT_DEFAULT_ID);
            }
            getAppProfileRules().pruneMissingProfiles(new HashSet<>(getPromptProfileIds()));
        }
        return deleted;
    }

    public String getMicMode() {
        String val = readMarker(MIC_MODE_FILE);
        return val != null && !val.trim().isEmpty() ? val.trim() : AudioDeviceManager.MIC_MODE_BUILTIN_ONLY;
    }

    public void setMicMode(String mode) {
        writeMarker(MIC_MODE_FILE, mode != null ? mode : AudioDeviceManager.MIC_MODE_BUILTIN_ONLY);
    }

    public boolean isAutoLearnWordsEnabled() {
        String value = readMarker(AUTO_LEARN_WORDS_FILE);
        if (value == null || value.isEmpty()) return true;
        return !"0".equals(value) && !"false".equalsIgnoreCase(value);
    }

    public void setAutoLearnWordsEnabled(boolean enabled) {
        writeMarker(AUTO_LEARN_WORDS_FILE, enabled ? "1" : "0");
    }

    public boolean isFloatingFieldScopeEnabled() {
        String value = readMarker(FLOATING_FIELD_SCOPE_FILE);
        if (value == null || value.isEmpty()) return true;
        return !"0".equals(value) && !"false".equalsIgnoreCase(value);
    }

    public void setFloatingFieldScopeEnabled(boolean enabled) {
        writeMarker(FLOATING_FIELD_SCOPE_FILE, enabled ? "1" : "0");
    }

    private String readMarker(String fileName) {
        return MarkerFileHelper.readString(appContext, fileName, null);
    }

    private void writeMarker(String fileName, String value) {
        MarkerFileHelper.writeString(appContext, fileName, value);
    }

    public static void migrateIfNeeded(Context context) {
        Context app = context.getApplicationContext();
        CREDENTIAL_OPS.submit(() -> runStartupMigration(app), null, null);
    }

    private static boolean runStartupMigration(Context app) {
        File filesDir = app.getFilesDir();
        File sentinel = new File(filesDir, MIGRATION_SENTINEL);
        boolean ok;
        if (sentinel.exists()) {
            ok = runLegacyApiKeyMigrationRetry(app, filesDir);
        } else {
            ok = runFullMigration(app, filesDir);
        }
        refreshSwitchCache(filesDir);
        return ok;
    }

    private static void refreshSwitchCache(File filesDir) {
        if (filesDir == null) return;
        if (sCachedMarkerEnabled == null) {
            sCachedMarkerEnabled = new File(filesDir, PP_ENABLED_FILE).exists();
        }
        if (sCachedProviderId == null) {
            String value = MarkerFileHelper.readStringFromFile(filesDir, PP_PROVIDER_FILE, null);
            sCachedProviderId = (value == null || value.isEmpty()) ? "custom" : value;
        }
    }

    private static boolean runFullMigration(Context app, File filesDir) {
        File sentinel = new File(filesDir, MIGRATION_SENTINEL);
        File lockFile = new File(filesDir, MIGRATION_SENTINEL + ".lock");
        boolean migratedThisCall = false;
        FileLock lock = null;
        try (FileOutputStream fos = new FileOutputStream(lockFile, true)) {
            FileChannel channel = fos.getChannel();
            lock = channel.tryLock();
            if (lock == null) {
                return true;
            }

            if (sentinel.exists()) return true;

            SharedPreferences legacy = legacyPrefs(app);

            if (legacy.contains(LEGACY_KEY_POST_PROCESS_ENABLED)) {
                boolean enabled = legacy.getBoolean(LEGACY_KEY_POST_PROCESS_ENABLED, false);
                if (enabled) {
                    try {
                        new File(filesDir, PP_ENABLED_FILE).createNewFile();
                    } catch (IOException e) {
                        Log.e(TAG, "Failed to create pp_enabled marker during migration", e);
                    }
                }
            }

            if (legacy.contains(LEGACY_KEY_PROVIDER)) {
                writeMarkerIfAbsent(filesDir, PP_PROVIDER_FILE, legacy.getString(LEGACY_KEY_PROVIDER, "custom"));
            }

            if (legacy.contains(LEGACY_KEY_API_URL)) {
                writeMarkerIfAbsent(filesDir, PP_API_URL_FILE, legacy.getString(LEGACY_KEY_API_URL, DEFAULT_API_URL));
            }

            if (legacy.contains(LEGACY_KEY_MODEL_NAME)) {
                writeMarkerIfAbsent(filesDir, PP_MODEL_FILE, legacy.getString(LEGACY_KEY_MODEL_NAME, DEFAULT_MODEL));
            }

            if (legacy.contains(LEGACY_KEY_SYSTEM_PROMPT)) {
                String prompt = legacy.getString(LEGACY_KEY_SYSTEM_PROMPT, "");
                if (prompt != null && !prompt.isEmpty()) {
                    writeMarkerIfAbsent(filesDir, PP_PROMPT_FILE, prompt);
                }
            }

            credentialMigration(app, legacy).migrate();

            try {
                SharedPreferences.Editor editor = legacy.edit();
                editor.remove(LEGACY_KEY_POST_PROCESS_ENABLED);
                editor.remove(LEGACY_KEY_PROVIDER);
                editor.remove(LEGACY_KEY_API_URL);
                editor.remove(LEGACY_KEY_MODEL_NAME);
                editor.remove(LEGACY_KEY_SYSTEM_PROMPT);
                if (!editor.commit()) {
                    Log.e(TAG, "Legacy settings could not be cleared from SharedPreferences");
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to clear legacy SharedPreferences", e);
            }

            try {
                sentinel.createNewFile();
                migratedThisCall = true;
            } catch (IOException e) {
                Log.e(TAG, "Failed to create migration sentinel", e);
            }
        } catch (OverlappingFileLockException e) {
            Log.d(TAG, "Migration lock held by sibling thread");
        } catch (IOException e) {
            Log.e(TAG, "Failed during migration", e);
        } finally {
            if (lock != null && lock.isValid()) {
                try { lock.release(); } catch (IOException ignored) {}
            }

            if (migratedThisCall) {
                lockFile.delete();
            }
        }
        return true;
    }

    private static boolean runLegacyApiKeyMigrationRetry(Context app, File filesDir) {
        File lockFile = new File(filesDir, CredentialMigration.SENTINEL_NAME + ".lock");
        try (FileOutputStream fos = new FileOutputStream(lockFile, true)) {
            FileLock lock = fos.getChannel().tryLock();
            if (lock == null) return true;

            try {
                credentialMigration(app, legacyPrefs(app)).migrate();
            } finally {
                try { lock.release(); } catch (IOException ignored) { }
            }
        } catch (OverlappingFileLockException | IOException e) {
            Log.w(TAG, "Legacy API key migration deferred");
        }
        return true;
    }

    private static SharedPreferences legacyPrefs(Context app) {
        return app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    private static CredentialMigration credentialMigration(Context app, SharedPreferences legacy) {
        return new CredentialMigration(
                secureStore(app.getFilesDir()),
                new AndroidLegacySources(app, legacy),
                app.getFilesDir(),
                DIAGNOSTICS);
    }

    private static final CredentialMigration.Diagnostics DIAGNOSTICS =
            new CredentialMigration.Diagnostics() {
                @Override
                public void warn(String message) {
                    Log.w(TAG, message);
                }

                @Override
                public void error(String message) {
                    Log.e(TAG, message);
                }
            };

    private static SecureCredentialStore secureStore(File filesDir) {
        return new SecureCredentialStore(filesDir, new AndroidCredentialKeyProvider());
    }

    private static final class AndroidLegacySources implements CredentialMigration.LegacySources {
        private final Context app;
        private final SharedPreferences legacy;
        private final File legacyEncryptedFile;

        AndroidLegacySources(Context app, SharedPreferences legacy) {
            this.app = app;
            this.legacy = legacy;
            this.legacyEncryptedFile = new File(
                    new File(app.getApplicationInfo().dataDir, "shared_prefs"),
                    LEGACY_ENCRYPTED_PREFS_NAME + ".xml");
        }

        @Override
        public boolean hasMarker() {
            return MarkerFileHelper.readStringFromFile(
                    app.getFilesDir(), PP_API_KEY_FILE, null) != null;
        }

        @Override
        public boolean deleteMarker() {
            MarkerFileHelper.delete(app, PP_API_KEY_FILE);
            return !new File(app.getFilesDir(), PP_API_KEY_FILE).exists();
        }

        @Override
        public boolean hasLegacyEncrypted() {
            return legacyEncryptedFile.exists();
        }

        @Override
        public CredentialMigration.LegacyRead readLegacyEncrypted() {
            if (!legacyEncryptedFile.exists()) {
                return new CredentialMigration.LegacyRead(true, null);
            }
            SharedPreferences encrypted = openLegacyEncrypted();
            if (encrypted == null) {
                return CredentialMigration.LegacyRead.unavailable();
            }
            try {
                String key = encrypted.getString(LEGACY_KEY_API_KEY, "");
                return new CredentialMigration.LegacyRead(
                        true, (key == null || key.isEmpty()) ? null : key);
            } catch (RuntimeException e) {
                return CredentialMigration.LegacyRead.unavailable();
            }
        }

        @Override
        public boolean deleteLegacyEncrypted() {
            if (!legacyEncryptedFile.exists()) return true;
            SharedPreferences encrypted = openLegacyEncrypted();
            if (encrypted == null) return false;
            try {
                boolean committed = encrypted.edit().remove(LEGACY_KEY_API_KEY).commit();
                return committed && encrypted.getString(LEGACY_KEY_API_KEY, null) == null;
            } catch (RuntimeException e) {
                return false;
            }
        }

        @Override
        public boolean hasLegacyPlain() {
            return legacy != null && legacy.contains(LEGACY_KEY_API_KEY);
        }

        @Override
        public String legacyPlain() {
            return legacy == null ? null : legacy.getString(LEGACY_KEY_API_KEY, null);
        }

        @Override
        public boolean deleteLegacyPlain() {
            if (legacy == null || !legacy.contains(LEGACY_KEY_API_KEY)) return true;
            try {
                boolean committed = legacy.edit().remove(LEGACY_KEY_API_KEY).commit();
                return committed && !legacy.contains(LEGACY_KEY_API_KEY);
            } catch (RuntimeException e) {
                return false;
            }
        }

        private SharedPreferences openLegacyEncrypted() {
            try {
                MasterKey masterKey = new MasterKey.Builder(app)
                        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                        .build();
                return EncryptedSharedPreferences.create(
                        app,
                        LEGACY_ENCRYPTED_PREFS_NAME,
                        masterKey,
                        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM);
            } catch (Exception e) {
                return null;
            }
        }
    }

    private static void writeMarkerIfAbsent(File filesDir, String fileName, String value) {
        MarkerFileHelper.writeStringIfAbsentToFile(filesDir, fileName, value);
    }
}
