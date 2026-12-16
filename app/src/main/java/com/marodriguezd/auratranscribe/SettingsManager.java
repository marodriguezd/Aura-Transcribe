package com.marodriguezd.auratranscribe;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import android.util.Log;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
    private static final String PP_API_KEY_FILE = SecureCredentialStore.LEGACY_MARKER_FILE;
    private static final String MIGRATION_SENTINEL = MarkerStore.MIGRATION_SENTINEL;
    private static final String DEFAULT_API_URL = "https://api.openai.com/v1";
    private static final String DEFAULT_MODEL = "gpt-4o-mini";

    public static boolean isProviderAvailable(String id) {
        if (id == null) return false;
        for (Provider p : PROVIDERS) if (p.id.equals(id)) return true;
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
        new Provider("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
        new Provider("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
        new Provider("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
                "gemini-3.8-flash"),
        new Provider("anthropic", "Anthropic", "https://api.anthropic.com/v1", "claude-haiku-4-5"),
        new Provider("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
        new Provider("cerebras", "Cerebras", "https://api.cerebras.ai/v1", "llama-3.3-70b"),
        new Provider("openrouter", "OpenRouter", "https://openrouter.ai/api/v1",
                "meta-llama/llama-3.3-70b-instruct"),
        new Provider("mistral", "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest"),
        new Provider("together", "Together", "https://api.together.xyz/v1",
                "meta-llama/Llama-3.3-70B-Instruct-Turbo"),
        new Provider("ollama", "Ollama (local)", "http://localhost:11434/v1", "llama3.2"),
        new Provider("custom", "Custom", null, ""),
    };

    public static Provider providerById(String id) {
        for (Provider p : PROVIDERS) if (p.id.equals(id)) return p;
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
        boolean exists = MarkerFileHelper.exists(appContext, MarkerStore.PP_ENABLED);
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
        if (!isProviderAvailable(providerId)) return false;
        if (PROVIDER_LOCAL_LLM.equals(providerId)) return hasValidLocalModel && isLocalNativeAvailable;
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
        MarkerFileHelper.setExists(appContext, MarkerStore.PP_ENABLED, effective);
        if (!effective) unloadLocalLlmAsync();
    }

    public void setPostProcessEnabledAsync(boolean enabled) {
        final boolean effective = enabled && isProviderAvailable(getProviderId());
        sCachedMarkerEnabled = effective;
        CREDENTIAL_OPS.submit(() -> {
            MarkerFileHelper.setExists(appContext, MarkerStore.PP_ENABLED, effective);
            if (!effective) LocalLlmBridge.unloadIfLoaded();
            return true;
        }, null, null);
    }

    public void readApiKey(Executor callbackExecutor, Consumer<ApiKeyRead> callback) {
        if (callback == null) return;
        CREDENTIAL_OPS.submitValue(this::readApiKeyOnLane, callbackExecutor,
                result -> callback.accept(result != null ? result : ApiKeyRead.unreadable()));
    }

    public void readPostProcessEnabled(Executor callbackExecutor, Consumer<Boolean> callback) {
        submitResolved(callbackExecutor, callback, providerId -> {
            boolean switchedOn = isPostProcessSwitchedOn();
            if (!PROVIDER_LOCAL_LLM.equals(providerId)) {
                return resolvePostProcessEnabled(switchedOn, providerId, readApiKeyOnLane());
            }
            return resolvePostProcessEnabled(switchedOn, providerId, null,
                    getLocalLlmModelStore().hasValidActiveModel(),
                    LocalLlmBridge.isNativeAvailable());
        });
    }

    public void readPostProcessConfigured(Executor callbackExecutor, Consumer<Boolean> callback) {
        submitResolved(callbackExecutor, callback, providerId -> {
            if (!PROVIDER_LOCAL_LLM.equals(providerId)) {
                return resolvePostProcessConfigured(providerId, readApiKeyOnLane());
            }
            return resolvePostProcessConfigured(providerId, null,
                    getLocalLlmModelStore().hasValidActiveModel(),
                    LocalLlmBridge.isNativeAvailable());
        });
    }

    private void submitResolved(Executor callbackExecutor, Consumer<Boolean> callback,
                                java.util.function.Function<String, Boolean> resolve) {
        if (callback == null) return;
        CREDENTIAL_OPS.submitValue(
                () -> resolve.apply(getProviderId()),
                callbackExecutor,
                result -> callback.accept(Boolean.TRUE.equals(result)));
    }

    /**
     * The post-processing key read, with the shared-BYOK-key fallback
     * (see {@link ByokKeySharing}): when this surface stores no key
     * and the cloud ASR surface is configured for the same shareable
     * provider, that surface's key serves here too. Runs on the
     * credential lane, like every credential read.
     */
    private ApiKeyRead readApiKeyOnLane() {
        ApiKeyRead own = readOwnApiKeyOnLane();
        if (own.status() != ApiKeyRead.Status.ABSENT) return own;
        if (!ByokKeySharing.providersCoincide(getProviderId(), getCloudAsrProviderId())) {
            return own;
        }
        return ByokKeySharing.withFallback(own, readOwnCloudAsrApiKeyOnLane());
    }

    private ApiKeyRead readOwnApiKeyOnLane() {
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
        String value = readMarker(MarkerStore.PP_API_URL);
        return (value == null || value.isEmpty()) ? DEFAULT_API_URL : value;
    }

    public void setApiUrl(String url) {
        writeMarker(MarkerStore.PP_API_URL, url);
    }

    public String getProviderId() {
        String cached = sCachedProviderId;
        if (cached != null) return cached;
        String value = readMarker(MarkerStore.PP_PROVIDER);
        String resolved = (value == null || value.isEmpty()) ? "custom" : value;
        sCachedProviderId = resolved;
        return resolved;
    }

    public void setProviderId(String id) {
        String resolved = (id == null || id.isEmpty()) ? "custom" : id;
        sCachedProviderId = resolved;
        writeMarker(MarkerStore.PP_PROVIDER, id);
        if (!PROVIDER_LOCAL_LLM.equals(resolved)) unloadLocalLlmAsync();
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
        return LocalLlmBridge.clampThreads(readIntMarker(MarkerStore.PP_LOCAL_THREADS,
                DeviceMemoryPolicy.BASELINE_THREADS));
    }

    public void setLocalThreads(int threads) {
        writeMarker(MarkerStore.PP_LOCAL_THREADS, String.valueOf(LocalLlmBridge.clampThreads(threads)));
    }

    @Override
    public int getLocalContextSize() {
        return LocalLlmBridge.clampContextSize(readIntMarker(MarkerStore.PP_LOCAL_CTX,
                DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE));
    }

    public void setLocalContextSize(int contextSize) {
        writeMarker(MarkerStore.PP_LOCAL_CTX,
                String.valueOf(LocalLlmBridge.clampContextSize(contextSize)));
    }

    @Override
    public DeviceMemoryPolicy.IdleUnloadPreference getIdleUnloadPreference() {
        return DeviceMemoryPolicy.parseIdleUnloadPreference(
                readMarker(MarkerStore.PP_LOCAL_IDLE_UNLOAD));
    }

    public void setIdleUnloadPreference(DeviceMemoryPolicy.IdleUnloadPreference preference) {
        writeMarker(MarkerStore.PP_LOCAL_IDLE_UNLOAD,
                DeviceMemoryPolicy.idleUnloadPreferenceMarkerValue(preference));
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
        if (raw == null || raw.trim().isEmpty()) return defaultValue;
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

    // ------------------------------------------------------- cloud ASR
    //
    // Optional BYOK transcription layer. The on-device engine is the
    // default: the engine marker is absent (local) unless the user
    // explicitly picks cloud in Models. The API key lives in its own
    // SecureCredentialStore file (same AES-256-GCM + KeyStore machinery
    // as the post-processing key, separate store instance) and is only
    // ever read or written on the credential lane.

    public static final String CLOUD_ASR_ENGINE_CLOUD = "cloud";

    public boolean isCloudAsrEngineSelected() {
        return CLOUD_ASR_ENGINE_CLOUD.equals(readMarker(MarkerStore.CLOUD_ASR_ENGINE));
    }

    public void setCloudAsrEngine(boolean cloud) {
        writeMarker(MarkerStore.CLOUD_ASR_ENGINE, cloud ? CLOUD_ASR_ENGINE_CLOUD : "");
    }

    public String getCloudAsrProviderId() {
        String value = readMarker(MarkerStore.CLOUD_ASR_PROVIDER);
        return (value == null || value.isEmpty())
                ? CloudAsrProviders.PROVIDER_OPENAI : value.trim();
    }

    public void setCloudAsrProviderId(String id) {
        writeMarker(MarkerStore.CLOUD_ASR_PROVIDER,
                (id == null || id.isEmpty()) ? CloudAsrProviders.PROVIDER_OPENAI : id);
    }

    public String getCloudAsrApiUrl() {
        String value = readMarker(MarkerStore.CLOUD_ASR_API_URL);
        return value == null ? "" : value;
    }

    public void setCloudAsrApiUrl(String url) {
        writeMarker(MarkerStore.CLOUD_ASR_API_URL, url == null ? "" : url.trim());
    }

    /** The stored cloud model name, or the provider's default. */
    public String getCloudAsrModelName() {
        CloudAsrProviders.Provider provider =
                CloudAsrProviders.providerById(getCloudAsrProviderId());
        return CloudAsrConfig.resolveModel(provider, readMarker(MarkerStore.CLOUD_ASR_MODEL));
    }

    public void setCloudAsrModelName(String model) {
        writeMarker(MarkerStore.CLOUD_ASR_MODEL, model == null ? "" : model.trim());
    }

    private static SecureCredentialStore cloudAsrStore(File filesDir) {
        return new SecureCredentialStore(filesDir, new AndroidCredentialKeyProvider(),
                MarkerStore.CLOUD_ASR_API_KEY_ENC);
    }

    /**
     * The cloud ASR key read, with the same shared-BYOK-key fallback
     * in the other direction: no key of its own plus the same
     * shareable provider in post-processing means that key serves.
     */
    private ApiKeyRead readCloudAsrApiKeyOnLane() {
        ApiKeyRead own = readOwnCloudAsrApiKeyOnLane();
        if (own.status() != ApiKeyRead.Status.ABSENT) return own;
        if (!ByokKeySharing.providersCoincide(getProviderId(), getCloudAsrProviderId())) {
            return own;
        }
        return ByokKeySharing.withFallback(own, readOwnApiKeyOnLane());
    }

    private ApiKeyRead readOwnCloudAsrApiKeyOnLane() {
        SecureCredentialStore store = cloudAsrStore(appContext.getFilesDir());
        if (!store.exists()) return ApiKeyRead.absent();
        try {
            String key = store.read();
            return key != null ? ApiKeyRead.loaded(key) : ApiKeyRead.absent();
        } catch (SecureCredentialStore.CredentialStoreException e) {
            Log.e(TAG, "Stored cloud ASR API key could not be decrypted ("
                    + e.getClass().getSimpleName() + "); re-enter it in Models");
            return ApiKeyRead.unreadable();
        }
    }

    public void readCloudAsrApiKey(Executor callbackExecutor, Consumer<ApiKeyRead> callback) {
        if (callback == null) return;
        CREDENTIAL_OPS.submitValue(this::readCloudAsrApiKeyOnLane, callbackExecutor,
                result -> callback.accept(result != null ? result : ApiKeyRead.unreadable()));
    }

    public void setCloudAsrApiKey(String key, Executor callbackExecutor, ApiKeyCallback callback) {
        boolean delete = (key == null || key.isEmpty());
        CREDENTIAL_OPS.submit(
                () -> {
                    SecureCredentialStore store = cloudAsrStore(appContext.getFilesDir());
                    if (delete) return store.delete();
                    try {
                        store.store(key);
                        return true;
                    } catch (SecureCredentialStore.CredentialStoreException e) {
                        Log.e(TAG, "Cloud ASR API key could not be stored ("
                                + e.getClass().getSimpleName() + ")");
                        return false;
                    }
                },
                callbackExecutor,
                callback == null ? null : callback::onApiKeySaved);
    }

    /**
     * Resolves the full cloud configuration (provider, endpoint, model
     * and decrypted key) on the credential lane. The result is only
     * usable when {@link CloudAsrConfig#isConfigured()} holds.
     */
    public void readCloudAsrConfig(Executor callbackExecutor, Consumer<CloudAsrConfig> callback) {
        if (callback == null) return;
        CREDENTIAL_OPS.submitValue(this::resolveCloudAsrConfigOnLane, callbackExecutor,
                result -> callback.accept(result != null ? result
                        : new CloudAsrConfig(null, "", "", "", null)));
    }

    private CloudAsrConfig resolveCloudAsrConfigOnLane() {
        CloudAsrProviders.Provider provider =
                CloudAsrProviders.providerById(getCloudAsrProviderId());
        ApiKeyRead key = readCloudAsrApiKeyOnLane();
        return new CloudAsrConfig(provider,
                CloudAsrConfig.resolveBaseUrl(provider, getCloudAsrApiUrl()),
                CloudAsrConfig.resolveModel(provider, readMarker(MarkerStore.CLOUD_ASR_MODEL)),
                key.hasCredential() ? key.key() : "",
                readMarker(MarkerStore.MODEL_LANGUAGE));
    }

    public String getModelName() {
        String value = readMarker(MarkerStore.PP_MODEL);
        return (value == null || value.isEmpty()) ? DEFAULT_MODEL : value;
    }

    public void setModelName(String model) {
        writeMarker(MarkerStore.PP_MODEL, model);
    }

    public String getActivePromptBody() {
        return getPromptBody(getActivePromptProfileId());
    }

    public static final String PROMPT_DEFAULT_ID = PromptProfiles.DEFAULT_ID;
    public static final String PROMPT_FORMAL_ID = PromptProfiles.FORMAL_ID;
    public static final String PROMPT_CASUAL_ID = PromptProfiles.CASUAL_ID;
    public static final String PROMPT_VERY_CASUAL_ID = PromptProfiles.VERY_CASUAL_ID;

    public List<String> getPromptProfileIds() {
        List<String> ids = new ArrayList<>(Arrays.asList(
                PROMPT_DEFAULT_ID, PROMPT_FORMAL_ID, PROMPT_CASUAL_ID, PROMPT_VERY_CASUAL_ID));
        ids.addAll(PromptProfiles.customIds(appContext.getFilesDir()));
        return ids;
    }

    public String getPromptProfileLabel(String id) {
        if (PROMPT_DEFAULT_ID.equals(id)) return appContext.getString(R.string.pp_prompt_default_name);
        if (PROMPT_FORMAL_ID.equals(id)) return appContext.getString(R.string.pp_prompt_formal_name);
        if (PROMPT_CASUAL_ID.equals(id)) return appContext.getString(R.string.pp_prompt_casual_name);
        if (PROMPT_VERY_CASUAL_ID.equals(id)) return appContext.getString(R.string.pp_prompt_very_casual_name);
        return id;
    }

    public String getActivePromptProfileId() {
        String id = readMarker(MarkerStore.PP_PROMPT_PROFILE);
        return (id == null || id.trim().isEmpty()) ? PROMPT_DEFAULT_ID : id.trim();
    }

    public void setActivePromptProfileId(String id) {
        writeMarker(MarkerStore.PP_PROMPT_PROFILE,
                (id == null || id.trim().isEmpty()) ? PROMPT_DEFAULT_ID : id.trim());
    }

    public String getPromptBody(String id) {
        String stored = PromptProfiles.read(appContext.getFilesDir(), id);
        if (stored != null) return stored;
        if (PROMPT_DEFAULT_ID.equals(id)) {
            String legacy = readMarker(MarkerStore.PP_PROMPT);
            if (legacy != null && !legacy.trim().isEmpty()) return legacy;
        }
        String builtIn = builtInPromptBody(id);
        if (builtIn != null) return builtIn;

        return getDefaultPrompt();
    }

    public String builtInPromptBody(String id) {
        if (id == null) return null;
        if (PROMPT_DEFAULT_ID.equals(id)) return getDefaultPrompt();
        int styleRes = PROMPT_FORMAL_ID.equals(id) ? R.string.pp_style_formal
                : PROMPT_CASUAL_ID.equals(id) ? R.string.pp_style_casual
                : PROMPT_VERY_CASUAL_ID.equals(id) ? R.string.pp_style_very_casual : 0;
        if (styleRes == 0) return null;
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

    private boolean readFlagMarker(String fileName) {
        String value = readMarker(fileName);
        if (value == null || value.isEmpty()) return true;
        return !"0".equals(value) && !"false".equalsIgnoreCase(value);
    }

    @Override
    public boolean isVoiceEditEnabled() {
        return readFlagMarker(MarkerStore.PP_VOICE_EDIT);
    }

    public void setVoiceEditEnabled(boolean enabled) {
        writeMarker(MarkerStore.PP_VOICE_EDIT, enabled ? "1" : "0");
    }

    public AppProfileRules getAppProfileRules() {
        return new AppProfileRules(appContext.getFilesDir());
    }

    public StyleContexts getStyleContexts() {
        return new StyleContexts(appContext.getFilesDir());
    }

    /** The dictation context whose style applies, or null when none is active. */
    public String getActiveStyleContext() {
        return getStyleContexts().getActiveContext();
    }

    /** Makes {@code context} the active dictation context; null clears it. */
    public boolean setActiveStyleContext(String context) {
        return getStyleContexts().setActiveContext(context);
    }

    /** Whether the Style screen's Automatic (per-app) context mode is on. */
    public boolean isStyleContextAuto() {
        return getStyleContexts().isAutoActive();
    }

    @Override
    public String getPromptBodyForApp(String appPackage) {
        return getPromptBody(resolvePromptId(appPackage));
    }

    private String resolvePromptId(String appPackage) {
        return resolvePromptId(getAppProfileRules().loadAll(),
                getStyleContexts().loadAll(), getActiveStyleContext(),
                isStyleContextAuto(), appPackage, getActivePromptProfileId(),
                new HashSet<>(getPromptProfileIds()));
    }

    /**
     * Pure prompt resolution, most specific first: a per-app rule wins over
     * the active dictation context, which wins over the global profile.
     * With no app package and no active context the global profile applies,
     * exactly as before this wiring existed.
     */
    static String resolvePromptId(Map<String, String> appRules, Map<String, String> styleRules,
                                  String activeContext, String appPackage,
                                  String fallbackProfileId, Set<String> availableProfileIds) {
        return resolvePromptId(appRules, styleRules, activeContext, false,
                appPackage, fallbackProfileId, availableProfileIds);
    }

    /**
     * The same chain with the Style screen's Automatic mode: when
     * {@code autoContext} is on and the dictation names its target app,
     * the effective context is the app's classified category
     * ({@link AppCategoryClassifier}) instead of the pinned context. A
     * per-app rule still wins over the classified context, and with no
     * target package the pinned context (or the global profile) applies
     * unchanged — surfaces that dictate without a package are unaffected.
     */
    static String resolvePromptId(Map<String, String> appRules, Map<String, String> styleRules,
                                  String activeContext, boolean autoContext, String appPackage,
                                  String fallbackProfileId, Set<String> availableProfileIds) {
        String effectiveContext = activeContext;
        if (autoContext && appPackage != null && !appPackage.trim().isEmpty()) {
            effectiveContext = AppCategoryClassifier.classify(appPackage);
        }
        String contextResolved = StyleContexts.resolveProfileId(
                styleRules, effectiveContext, fallbackProfileId, availableProfileIds);
        if (appPackage == null || appPackage.trim().isEmpty()) return contextResolved;
        return AppProfileRules.resolveProfileId(
                appRules, appPackage, contextResolved, availableProfileIds);
    }

    @Override
    public boolean isUsingDefaultBuiltInPromptForApp(String appPackage) {
        String resolvedId = resolvePromptId(appPackage);
        if (!PROMPT_DEFAULT_ID.equals(resolvedId)) return false;
        String defaultPromptTrimmed = getDefaultPrompt().trim();
        String storedOverride = PromptProfiles.read(appContext.getFilesDir(), PROMPT_DEFAULT_ID);
        if (storedOverride != null && !storedOverride.trim().isEmpty()) {
            return storedOverride.trim().equals(defaultPromptTrimmed);
        }
        String legacy = readMarker(MarkerStore.PP_PROMPT);
        if (legacy != null && !legacy.trim().isEmpty()) return legacy.trim().equals(defaultPromptTrimmed);
        return true;
    }

    /**
     * The dictation language the local refinement stage prompts in:
     * the pinned model language when it names a concrete language,
     * otherwise the device-language prior — the same priority the
     * engine's language guard applies. {@code null} when neither names
     * one of the six shipped languages.
     */
    @Override
    public String getDictationLanguage() {
        return LocalizedRefinementPrompts.selectLanguage(
                readMarker(MarkerStore.MODEL_LANGUAGE),
                readMarker(MarkerStore.DEVICE_LANGUAGE));
    }

    /**
     * The resolved profile id when the prompt for {@code appPackage}
     * is an unmodified built-in: no saved override file under the id,
     * and for the default profile no differing legacy body either. A
     * stored override is the user's own text and always wins verbatim,
     * so it answers {@code null} here, as does any custom profile.
     */
    @Override
    public String getBuiltInProfileIdForApp(String appPackage) {
        String resolvedId = resolvePromptId(appPackage);
        if (!PromptProfiles.isBuiltInId(resolvedId)) return null;
        if (PromptProfiles.read(appContext.getFilesDir(), resolvedId) != null) return null;
        if (PROMPT_DEFAULT_ID.equals(resolvedId)) {
            String legacy = readMarker(MarkerStore.PP_PROMPT);
            if (legacy != null && !legacy.trim().isEmpty()
                    && !legacy.trim().equals(getDefaultPrompt().trim())) return null;
        }
        return resolvedId;
    }

    public boolean savePromptBody(String id, String body) {
        if (id == null || id.trim().isEmpty()) return false;
        File filesDir = appContext.getFilesDir();
        String builtIn = builtInPromptBody(id);
        if (builtIn != null) {
            String trimmed = body == null ? "" : body.trim();
            if (trimmed.isEmpty() || trimmed.equals(builtIn.trim())) {
                boolean removed = PromptProfiles.delete(filesDir, id);
                if (PROMPT_DEFAULT_ID.equals(id)) writeMarker(MarkerStore.PP_PROMPT, "");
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
            if (id.equals(getActivePromptProfileId())) setActivePromptProfileId(PROMPT_DEFAULT_ID);
            getAppProfileRules().pruneMissingProfiles(new HashSet<>(getPromptProfileIds()));
            getStyleContexts().pruneMissingProfiles(new HashSet<>(getPromptProfileIds()));
        }
        return deleted;
    }

    public String getMicMode() {
        String val = readMarker(MarkerStore.MIC_MODE);
        return val != null && !val.trim().isEmpty() ? val.trim() : AudioDeviceManager.MIC_MODE_BUILTIN_ONLY;
    }

    public void setMicMode(String mode) {
        String value = mode != null ? mode : AudioDeviceManager.MIC_MODE_BUILTIN_ONLY;
        writeMarker(MarkerStore.MIC_MODE, value);
        AudioDeviceManager.onMicModeChanged(value);
    }

    public boolean isAutoLearnWordsEnabled() {
        return readFlagMarker(MarkerStore.AUTO_LEARN_WORDS);
    }

    public void setAutoLearnWordsEnabled(boolean enabled) {
        writeMarker(MarkerStore.AUTO_LEARN_WORDS, enabled ? "1" : "0");
    }

    /**
     * Deterministic dictation cleanup (fillers, accidental repetitions,
     * punctuation spacing, sentence capitalization) runs in the Rust
     * engine on final dictation text, on by default; the engine reads this
     * same marker directly, with the same flag semantics as
     * {@link #readFlagMarker}: absent means on.
     */
    public boolean isDictationCleanupEnabled() {
        return readFlagMarker(MarkerStore.DICTATION_CLEANUP);
    }

    public void setDictationCleanupEnabled(boolean enabled) {
        writeMarker(MarkerStore.DICTATION_CLEANUP, enabled ? "1" : "0");
    }

    public boolean isFloatingFieldScopeEnabled() {
        return readFlagMarker(MarkerStore.FLOATING_FIELD_SCOPE);
    }

    public void setFloatingFieldScopeEnabled(boolean enabled) {
        writeMarker(MarkerStore.FLOATING_FIELD_SCOPE, enabled ? "1" : "0");
    }

    /**
     * Whether the floating bubble's first-use tutorial (piece 4.4) has
     * been seen and dismissed. Unlike the opt-out flags above, absence
     * means NOT seen: the tutorial shows until the user dismisses it
     * (or starts a session), and never again afterwards.
     */
    public boolean isFloatingTutorialSeen() {
        String value = readMarker(MarkerStore.FLOATING_TUTORIAL_SEEN);
        return value != null && !value.isEmpty()
                && !"0".equals(value) && !"false".equalsIgnoreCase(value);
    }

    public void setFloatingTutorialSeen() {
        writeMarker(MarkerStore.FLOATING_TUTORIAL_SEEN, "1");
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

    // Runs when the startup migration completes: the caches are
    // overwritten unconditionally, because a component may already have
    // read (and cached) the pre-migration values while the migration was
    // still queued on the credential lane.
    private static void refreshSwitchCache(File filesDir) {
        if (filesDir == null) return;
        sCachedMarkerEnabled = new File(filesDir, MarkerStore.PP_ENABLED).exists();
        String value = MarkerFileHelper.readStringFromFile(filesDir, MarkerStore.PP_PROVIDER, null);
        sCachedProviderId = (value == null || value.isEmpty()) ? "custom" : value;
    }

    private static boolean runFullMigration(Context app, File filesDir) {
        File sentinel = new File(filesDir, MIGRATION_SENTINEL);
        File lockFile = new File(filesDir, MIGRATION_SENTINEL + ".lock");
        boolean migratedThisCall = false;
        FileLock lock = null;
        try (FileOutputStream fos = new FileOutputStream(lockFile, true)) {
            FileChannel channel = fos.getChannel();
            lock = channel.tryLock();
            if (lock == null) return true;
            if (sentinel.exists()) return true;
            migratedThisCall = migrateLegacySettings(app, filesDir, sentinel);
        } catch (OverlappingFileLockException e) {
            Log.d(TAG, "Migration lock held by sibling thread");
        } catch (IOException e) {
            Log.e(TAG, "Failed during migration", e);
        } finally {
            if (lock != null && lock.isValid()) {
                try { lock.release(); } catch (IOException ignored) {}
            }
            if (migratedThisCall) lockFile.delete();
        }
        return true;
    }

    private static boolean migrateLegacySettings(Context app, File filesDir, File sentinel) {
        SharedPreferences legacy = legacyPrefs(app);
        migrateEnabledMarker(legacy, filesDir);
        migrateLegacyString(legacy, filesDir, LEGACY_KEY_PROVIDER, MarkerStore.PP_PROVIDER, "custom");
        migrateLegacyString(legacy, filesDir, LEGACY_KEY_API_URL, MarkerStore.PP_API_URL, DEFAULT_API_URL);
        migrateLegacyString(legacy, filesDir, LEGACY_KEY_MODEL_NAME, MarkerStore.PP_MODEL, DEFAULT_MODEL);
        if (legacy.contains(LEGACY_KEY_SYSTEM_PROMPT)) {
            String prompt = legacy.getString(LEGACY_KEY_SYSTEM_PROMPT, "");
            if (prompt != null && !prompt.isEmpty()) writeMarkerIfAbsent(filesDir, MarkerStore.PP_PROMPT, prompt);
        }
        credentialMigration(app, legacy).migrate();
        clearLegacyPrefs(legacy);
        try {
            sentinel.createNewFile();
            return true;
        } catch (IOException e) {
            Log.e(TAG, "Failed to create migration sentinel", e);
            return false;
        }
    }

    private static void migrateEnabledMarker(SharedPreferences legacy, File filesDir) {
        if (!legacy.contains(LEGACY_KEY_POST_PROCESS_ENABLED)) return;
        if (!legacy.getBoolean(LEGACY_KEY_POST_PROCESS_ENABLED, false)) return;
        try {
            new File(filesDir, MarkerStore.PP_ENABLED).createNewFile();
        } catch (IOException e) {
            Log.e(TAG, "Failed to create pp_enabled marker during migration", e);
        }
    }

    private static void clearLegacyPrefs(SharedPreferences legacy) {
        try {
            SharedPreferences.Editor editor = legacy.edit();
            for (String key : new String[] {
                    LEGACY_KEY_POST_PROCESS_ENABLED, LEGACY_KEY_PROVIDER, LEGACY_KEY_API_URL,
                    LEGACY_KEY_MODEL_NAME, LEGACY_KEY_SYSTEM_PROMPT}) {
                editor.remove(key);
            }
            if (!editor.commit()) Log.e(TAG, "Legacy settings could not be cleared from SharedPreferences");
        } catch (Exception e) {
            Log.e(TAG, "Failed to clear legacy SharedPreferences", e);
        }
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
                @Override public void warn(String message) { Log.w(TAG, message); }
                @Override public void error(String message) { Log.e(TAG, message); }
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
            if (!legacyEncryptedFile.exists()) return new CredentialMigration.LegacyRead(true, null);
            SharedPreferences encrypted = openLegacyEncrypted();
            if (encrypted == null) return CredentialMigration.LegacyRead.unavailable();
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

    private static void migrateLegacyString(SharedPreferences legacy, File filesDir,
                                            String key, String fileName, String fallback) {
        if (legacy.contains(key)) writeMarkerIfAbsent(filesDir, fileName, legacy.getString(key, fallback));
    }
}
