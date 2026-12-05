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

/**
 * Minimal settings store for the AI post-processing layer.
 *
 * Non-secret settings (enabled flag, provider, base URL, model, system prompt)
 * are stored as marker files in {@code filesDir()} so they can be read
 * consistently by the Java UI and by the native engine (which reads them
 * straight from the filesystem), without SharedPreferences.
 *
 * The API key is the deliberate exception: it is encrypted at rest with
 * AES-256-GCM under an AndroidKeyStore-held key via
 * {@link SecureCredentialStore} (marker {@code pp_api_key_enc}, versioned
 * {@code v1:} format). Base64 is an encoding, not a protection — the legacy
 * {@code pp_api_key} Base64 marker and the older SharedPreferences/
 * EncryptedSharedPreferences copies are migrated into the encrypted store at
 * startup, verifying the encrypted write before the legacy copy is removed.
 *
 * Only the Java layer reads the key (OkHttp builds the Authorization header);
 * the Rust engine has no reference to it, so no JNI surface carries it.
 *
 * Threat model: encryption at rest protects the stored credential from
 * offline extraction of app data without the Keystore key. It does NOT
 * protect it on a rooted or otherwise compromised device while the app is
 * using it — see {@link SecureCredentialStore}'s class documentation.
 *
 * Credential mutations — the start-up legacy import, a save from the settings
 * screen and an explicit deletion — are serialized on one background lane
 * ({@link CredentialOperations}, {@link #CREDENTIAL_OPS}), in submission order.
 * See {@link #setApiKey} for the contract that callers see.
 *
 * Reads ({@link #readApiKey}, ordered on the same lane) observe the state left by
 * the last <em>completed</em> mutation and are decided by {@link CredentialRead}: a
 * completed save is visible to every later read, and a deletion is visible
 * immediately — including when a copy could not physically be removed, and without
 * reporting it as a read failure. A read is queued behind a pending start-up
 * import, so a migration that has not finished is never mistaken for a missing
 * credential. A caller that must observe its own mutation waits for the completion
 * callback ({@link #setApiKey}) instead of re-reading; every such caller here does
 * (the settings screen's save, model list and connection test all run only after
 * that callback).
 *
 * The synchronous accessors that used to read the credential ({@code getApiKey},
 * {@code isPostProcessEnabled}, {@code isPostProcessConfigured}) are deliberately
 * gone: {@link #isPostProcessSwitchedOn} answers the cheap switch question with no
 * credential I/O at all, and anything that needs the credential itself goes through
 * {@link #readApiKey} / {@link #readPostProcessEnabled} on the lane.
 */
public class SettingsManager implements PostProcessor.PostProcessorSettings {
    private static final String TAG = "SettingsManager";

    // SharedPreferences file used only for the one-time legacy migration.
    private static final String PREFS_NAME = "transcribe_settings";

    // Legacy keys, kept only for the one-time migration to marker files.
    private static final String LEGACY_KEY_POST_PROCESS_ENABLED = "post_process_enabled";
    private static final String LEGACY_KEY_PROVIDER = "pp_provider";
    private static final String LEGACY_KEY_API_URL = "api_url";
    private static final String LEGACY_KEY_MODEL_NAME = "model_name";
    private static final String LEGACY_KEY_SYSTEM_PROMPT = "system_prompt";
    private static final String LEGACY_KEY_API_KEY = "api_key";
    private static final String LEGACY_ENCRYPTED_PREFS_NAME = PREFS_NAME + "_encrypted";

    // Marker file names in filesDir(). Presence of pp_enabled means ON.
    private static final String PP_ENABLED_FILE = "pp_enabled";
    private static final String PP_PROVIDER_FILE = "pp_provider";
    private static final String PP_API_URL_FILE = "pp_api_url";
    private static final String PP_MODEL_FILE = "pp_model";
    // Legacy single-prompt marker (and the target of the SharedPreferences
    // migration). Still read as the default prompt body when no override exists,
    // so a prompt saved by an older build keeps applying after the upgrade.
    private static final String PP_PROMPT_FILE = "pp_prompt";
    private static final String PP_PROMPT_PROFILE_FILE = "pp_prompt_profile";
    private static final String PP_VOICE_EDIT_FILE = "pp_voice_edit";
    private static final String PP_LOCAL_THREADS_FILE = "pp_local_threads";
    private static final String PP_LOCAL_CTX_FILE = "pp_local_ctx";
    // Same file the credential store reads and removes (single source of truth).
    private static final String PP_API_KEY_FILE = SecureCredentialStore.LEGACY_MARKER_FILE;
    private static final String MIC_MODE_FILE = "mic_mode";
    private static final String AUTO_LEARN_WORDS_FILE = "auto_learn_words";
    private static final String FLOATING_FIELD_SCOPE_FILE = "floating_text_field_scope";

    // Sentinel that guarantees the legacy -> marker migration runs at most once.
    private static final String MIGRATION_SENTINEL = "pp_migrated";
    // The API-key migration sentinel is owned by CredentialMigration.SENTINEL_NAME.

    private static final String DEFAULT_API_URL = "https://api.openai.com/v1";
    private static final String DEFAULT_MODEL = "gpt-4o-mini";

    /**
     * Whether [id] matches a configured provider preset in {@link #PROVIDERS}.
     * Unknown or legacy removed IDs (e.g. {@code local_s1}) return {@code false}
     * so stale markers cannot silently enable post-processing.
     */
    public static boolean isProviderAvailable(String id) {
        if (id == null) return false;
        for (Provider p : PROVIDERS) {
            if (p.id.equals(id)) return true;
        }
        return false;
    }

    /**
     * The "enabled" value that may actually be persisted for [providerId].
     *
     * @param providerId the provider the user selected
     * @param requested  the switch state the UI wants to persist
     * @return [requested] when [providerId] is available, otherwise {@code false}
     */
    public static boolean resolveEnabledOnSave(String providerId, boolean requested) {
        return requested && isProviderAvailable(providerId);
    }

    /**
     * Provider presets: known OpenAI-compatible endpoints. The user picks a
     * provider and only fills in the API key; "custom" exposes a free-form
     * base-URL field.
     */
    public static final class Provider {
        public final String id;
        public final String label;
        public final String baseUrl;      // null for custom (user-supplied)
        public final String defaultModel;

        Provider(String id, String label, String baseUrl, String defaultModel) {
            this.id = id;
            this.label = label;
            this.baseUrl = baseUrl;
            this.defaultModel = defaultModel;
        }
    }

    /** Provider ID for the isolated on-device llama.cpp GGUF backend ({@code libaura_llm.so}). */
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
        return PROVIDERS[PROVIDERS.length - 1]; // custom
    }

    /**
     * The one lane every credential mutation runs on: the start-up legacy import,
     * a save from the settings screen, and an explicit deletion. Serialization is
     * what makes the outcome deterministic — without it a migration could read a
     * legacy key, the user could delete the key, and the migration could then
     * write the deleted credential back. See {@link CredentialOperations} for why
     * this is a lane rather than a lock, and why nothing here runs on the Android
     * main thread.
     */
    private static final CredentialOperations CREDENTIAL_OPS = new CredentialOperations(
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "credential-ops");
                // Daemon: a queued mutation must never keep the process alive.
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

    // Toggle (marker file)

    /**
     * Cheap, main-thread-safe view of the AI-fix switch: the marker is on and the
     * selected provider can run at all in this build.
     *
     * <p>Deliberately does <b>no</b> credential I/O — no file content read, no
     * tombstone read, no Keystore decrypt — so a UI surface may ask it while
     * laying out or handling a tap. It is not the whole answer: whether a
     * <em>usable</em> credential exists is decided by
     * {@link #readPostProcessEnabled} / {@link #readApiKey} on the credential lane.
     *
     * <p>Gating dictation on this cheap flag is also what keeps a *pending* legacy
     * import from being misread as "not configured": the request that follows does
     * the ordered read, queued behind that import, and finds the credential.
     */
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

    /**
     * Whether post-processing is configured <em>and usable</em> for {@code providerId},
     * regardless of whether the master switch is currently on. Pure, so the rule is
     * testable without a {@code Context} and shared by {@link #readPostProcessConfigured}
     * and UI toggle guards.
     */
    public static boolean resolvePostProcessConfigured(String providerId,
                                                      ApiKeyRead credential) {
        return resolvePostProcessConfigured(providerId, credential, false, false);
    }

    /**
     * Full configuration guard supporting both cloud providers (credential-backed)
     * and {@link #PROVIDER_LOCAL_LLM} (on-device GGUF model + native library,
     * requiring no API key and never touching {@link SecureCredentialStore}).
     */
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

    /**
     * Whether post-processing is enabled <em>and usable</em>, from the switch state
     * and a credential outcome. Pure, so the rule is testable without a
     * {@code Context} and shared by {@link #readPostProcessEnabled} and the
     * settings screen.
     */
    public static boolean resolvePostProcessEnabled(boolean switchedOn, String providerId,
                                                   ApiKeyRead credential) {
        return resolvePostProcessEnabled(switchedOn, providerId, credential, false, false);
    }

    /** Full enabled guard supporting both cloud providers and {@link #PROVIDER_LOCAL_LLM}. */
    public static boolean resolvePostProcessEnabled(boolean switchedOn, String providerId,
                                                   ApiKeyRead credential,
                                                   boolean hasValidLocalModel,
                                                   boolean isLocalNativeAvailable) {
        return switchedOn && resolvePostProcessConfigured(
                providerId, credential, hasValidLocalModel, isLocalNativeAvailable);
    }

    /**
     * The switch itself. Writes the marker and never reads the credential: whether
     * the credential is usable belongs to the ordered read
     * ({@link #readPostProcessEnabled}), which every caller performs before turning
     * this on. The one rule kept here needs no credential at all — a provider that
     * cannot run in this build is never persisted as enabled.
     */
    public void setPostProcessEnabled(boolean enabled) {
        boolean effective = enabled && isProviderAvailable(getProviderId());
        sCachedMarkerEnabled = effective;
        MarkerFileHelper.setExists(appContext, PP_ENABLED_FILE, effective);
        if (!effective) {
            unloadLocalLlmAsync();
        }
    }

    /**
     * Non-blocking counterpart of {@link #setPostProcessEnabled(boolean)} for UI
     * toggle listeners: updates the in-memory switch cache immediately and
     * persists the marker (plus optional local LLM unload) on the background
     * credential lane so the Android main thread performs zero disk writes.
     */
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

    // Ordered credential reads (credential lane)

    /**
     * Ordered, off-main credential read.
     *
     * <p>Submitted to the credential lane ({@link #CREDENTIAL_OPS}), so it runs
     * after every mutation already queued — the start-up legacy import included —
     * and observes the state they left. Nothing touches the filesystem, the
     * tombstone or AndroidKeyStore on the caller's thread, which is what keeps the
     * Android main thread clear of credential I/O.
     *
     * <p>The callback arrives exactly once on {@code callbackExecutor} (the main
     * executor for UI callers) and is never handed {@code null}: an internal
     * failure is reported as {@link ApiKeyRead.Status#UNREADABLE}, which no caller
     * may turn into "not configured".
     */
    public void readApiKey(Executor callbackExecutor, Consumer<ApiKeyRead> callback) {
        if (callback == null) return;
        CREDENTIAL_OPS.submitValue(this::readApiKeyOnLane, callbackExecutor,
                result -> callback.accept(result != null ? result : ApiKeyRead.unreadable()));
    }

    /**
     * Ordered, off-main "is AI fix on and usable?" check: the switch state combined
     * with a credential read (cloud) or local GGUF model + native availability check
     * ({@link #PROVIDER_LOCAL_LLM}) queued behind every pending mutation.
     */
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

    /**
     * Ordered, off-main "is AI fix configured and ready to use?" check: the credential
     * state (cloud) or local GGUF model + native availability check ({@link #PROVIDER_LOCAL_LLM}),
     * ignoring whether the switch is currently on. Used when toggling AI fix from the
     * keyboard or overlay.
     */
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

    /**
     * The read itself: the Android side of it (files, marker decoding, logging)
     * handed to {@link CredentialRead#gather}, which owns the order and the
     * classification.
     *
     * <p><b>Must run on the credential lane</b>, never on the Android main thread:
     * it reads files, reads the deletion tombstone and may decrypt with
     * AndroidKeyStore. Callers outside this class use {@link #readApiKey}.
     */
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
                        // Never include the marker contents or decoded key in
                        // diagnostics; the failure itself is reported by gather().
                        Log.e(TAG, "Failed to decode API key from marker: "
                                + e.getClass().getSimpleName());
                        return null;
                    }
                },
                message -> Log.e(TAG, message));
    }

    // Provider + effective base URL (marker file)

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
            // Reclaim resident local LLM RAM immediately when switching to cloud mode.
            unloadLocalLlmAsync();
        }
    }

    /** Dedicated storage for on-device LLM GGUF weights ({@code filesDir/llm_models/}). */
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
            // Fall back conservatively to the 4 GB baseline tier.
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

    // API key (encrypted at rest; see SecureCredentialStore for the format,
    // threat model and legacy-marker migration semantics)

    /** Receives the durable outcome of {@link #setApiKey} on the caller's executor. */
    public interface ApiKeyCallback {
        /**
         * @param saved true when the requested end state is stored; false when
         *              the credential could not be encrypted/persisted (or the
         *              provider is unavailable), in which case nothing was written
         *              — never a plaintext fallback — and a previously stored
         *              credential, if any, is left untouched
         */
        void onApiKeySaved(boolean saved);
    }

    /**
     * Persists the API key encrypted at rest, or deletes it when {@code key} is
     * null or empty.
     *
     * <p><b>Asynchronous and serialized on purpose.</b> This is one of the three
     * credential mutations (see {@link #CREDENTIAL_OPS}); it is queued behind
     * whatever the start-up migration is doing and behind every other save and
     * deletion, so the last call wins deterministically. The mutation itself —
     * Keystore plus file I/O, plus the cross-process file lock the migration
     * takes — runs on the credential lane's background thread, never on the
     * caller's: the settings screen calls this from the Android main thread and
     * must not block on a migration. {@code callback} is invoked on
     * {@code callbackExecutor} once the operation has completed, with its durable
     * result, so a caller may report success only then.
     *
     * @param key              the plaintext key, or null/empty to delete it
     * @param callbackExecutor where to deliver the outcome (null = none)
     * @param callback         outcome receiver (null = fire and forget)
     */
    public void setApiKey(String key, Executor callbackExecutor, ApiKeyCallback callback) {
        boolean delete = (key == null || key.isEmpty());
        CREDENTIAL_OPS.submit(
                () -> delete ? deleteCredential() : storeCredential(key),
                callbackExecutor,
                callback == null ? null : callback::onApiKeySaved);
    }

    /**
     * Runs on the credential lane; true when the value was durably stored.
     *
     * <p>Delegates to the coordinator, which owns the write order: verified write
     * → clear the deletion tombstone → drop the legacy copies a verified store
     * supersedes. Clearing the tombstone in the same operation is what makes a
     * credential stored after a deletion (whose removal had failed) visible to
     * reads immediately instead of being hidden until the next start.
     */
    private boolean storeCredential(String key) {
        return credentialMigration(appContext, legacyPrefs(appContext)).store(key);
    }

    /**
     * Runs on the credential lane; true only once the credential is gone
     * everywhere, so the UI never reports a deletion that did not happen.
     */
    private boolean deleteCredential() {
        // Explicit deletion: drop the encrypted store and every legacy copy
        // (marker, EncryptedSharedPreferences and plaintext). Because it runs on
        // the same lane as the import, a migration cannot write the credential
        // back afterwards; CredentialMigration.forget() additionally tombstones a
        // copy that could not actually be removed, and reports whether the
        // deletion really completed.
        return credentialMigration(appContext, legacyPrefs(appContext)).forget();
    }

    // Model name + prompt (marker files)

    public String getModelName() {
        String value = readMarker(PP_MODEL_FILE);
        return (value == null || value.isEmpty()) ? DEFAULT_MODEL : value;
    }

    public void setModelName(String model) {
        writeMarker(PP_MODEL_FILE, model);
    }

    // Prompt profiles: three shipped presets plus the user's own prompts

    /**
     * What the LLM receives as its system instruction: the body of the prompt
     * the user selected. The catalogue is the shipped default plus the Formal,
     * Casual and Very casual presets and any prompt the user creates; a preset
     * and the default can be edited (that saves an override) but never deleted.
     */
    public String getActivePromptBody() {
        return getPromptBody(getActivePromptProfileId());
    }

    /** Id of the shipped default prompt (always present, never deletable). */
    public static final String PROMPT_DEFAULT_ID = PromptProfiles.DEFAULT_ID;

    /** Id of the shipped Formal preset (never deletable). */
    public static final String PROMPT_FORMAL_ID = PromptProfiles.FORMAL_ID;

    /** Id of the shipped Casual preset (never deletable). */
    public static final String PROMPT_CASUAL_ID = PromptProfiles.CASUAL_ID;

    /** Id of the shipped Very casual preset (never deletable). */
    public static final String PROMPT_VERY_CASUAL_ID = PromptProfiles.VERY_CASUAL_ID;

    /**
     * Every selectable prompt id: the built-in default first, then the Formal,
     * Casual and Very casual presets, then the user's own prompts.
     */
    public List<String> getPromptProfileIds() {
        List<String> ids = new ArrayList<>();
        ids.add(PROMPT_DEFAULT_ID);
        ids.add(PROMPT_FORMAL_ID);
        ids.add(PROMPT_CASUAL_ID);
        ids.add(PROMPT_VERY_CASUAL_ID);
        ids.addAll(PromptProfiles.customIds(appContext.getFilesDir()));
        return ids;
    }

    /** The label of prompt {@code id}: a built-in's localized name, or the profile's own. */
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

    /** The prompt selected by the user; the built-in default when unset or unknown. */
    public String getActivePromptProfileId() {
        String id = readMarker(PP_PROMPT_PROFILE_FILE);
        return (id == null || id.trim().isEmpty()) ? PROMPT_DEFAULT_ID : id.trim();
    }

    public void setActivePromptProfileId(String id) {
        writeMarker(PP_PROMPT_PROFILE_FILE,
                (id == null || id.trim().isEmpty()) ? PROMPT_DEFAULT_ID : id.trim());
    }

    /**
     * The body of prompt {@code id}: the user's edited copy when one was saved,
     * otherwise the shipped text of that prompt (the default or a preset).
     *
     * <p>The pre-profile customization marker ({@code pp_prompt}, written by
     * older builds and by the SharedPreferences migration) is honoured as the
     * default prompt's override, so an upgrade never silently discards a prompt
     * the user had tuned.
     */
    public String getPromptBody(String id) {
        String stored = PromptProfiles.read(appContext.getFilesDir(), id);
        if (stored != null) return stored;
        if (PROMPT_DEFAULT_ID.equals(id)) {
            String legacy = readMarker(PP_PROMPT_FILE);
            if (legacy != null && !legacy.trim().isEmpty()) return legacy;
        }
        String builtIn = builtInPromptBody(id);
        if (builtIn != null) return builtIn;
        // A deleted/unknown profile must never leave the request without a
        // system instruction: fall back to the shipped prompt.
        return getDefaultPrompt();
    }

    /**
     * The shipped text of the built-in prompt {@code id}, or {@code null} when
     * {@code id} names a user profile.
     *
     * <p>The three presets are the shipped default prompt plus <b>one style
     * clause</b>: the cleaning rules are shared, so a preset differs from the
     * default only in capitalization, spacing and punctuation — it never
     * rewrites the wording. The base is the string resource, not the stored
     * default, so editing the default's text never changes a preset underneath
     * it.
     */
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

    /**
     * Whether selection-aware Voice Edit Mode is enabled (default {@code true}).
     * Stored as marker {@code pp_voice_edit} ({@code "1"} / {@code "0"}).
     */
    @Override
    public boolean isVoiceEditEnabled() {
        String value = readMarker(PP_VOICE_EDIT_FILE);
        if (value == null || value.isEmpty()) return true;
        return !"0".equals(value) && !"false".equalsIgnoreCase(value);
    }

    public void setVoiceEditEnabled(boolean enabled) {
        writeMarker(PP_VOICE_EDIT_FILE, enabled ? "1" : "0");
    }

    /** Per-app prompt profile routing rules stored in {@code filesDir()}. */
    public AppProfileRules getAppProfileRules() {
        return new AppProfileRules(appContext.getFilesDir());
    }

    /**
     * Resolves the prompt body for {@code appPackage} via {@link AppProfileRules},
     * falling back to the global active prompt when no rule matches or the mapped
     * profile no longer exists.
     */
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

    /**
     * Stores the body of prompt {@code id}.
     *
     * <p>For a built-in (the default and the three presets) a body identical
     * to the shipped text (or an empty one) removes the override instead of
     * storing a frozen copy, so future updates to the shipped prompt keep
     * applying. A user-created profile is never emptied this way: that would
     * silently delete it.
     *
     * @return true when the store is in the requested state
     */
    public boolean savePromptBody(String id, String body) {
        if (id == null || id.trim().isEmpty()) return false;
        File filesDir = appContext.getFilesDir();
        String builtIn = builtInPromptBody(id);
        if (builtIn != null) {
            String trimmed = body == null ? "" : body.trim();
            if (trimmed.isEmpty() || trimmed.equals(builtIn.trim())) {
                boolean removed = PromptProfiles.delete(filesDir, id);
                if (PROMPT_DEFAULT_ID.equals(id)) {
                    // Clearing the legacy marker is part of the same reset:
                    // leaving it behind would resurrect the old custom prompt.
                    writeMarker(PP_PROMPT_FILE, "");
                }
                return removed;
            }
        }
        return PromptProfiles.write(filesDir, id, body);
    }

    /**
     * Creates a prompt named {@code name} with {@code body}.
     *
     * @return the new profile's id (its display name), or {@code null} when the
     *         name is unusable or the body could not be written
     */
    public String createPromptProfile(String name, String body) {
        File filesDir = appContext.getFilesDir();
        String id = PromptProfiles.uniqueId(filesDir, name);
        if (id == null) return null;
        return PromptProfiles.write(filesDir, id, body) ? id : null;
    }

    /**
     * Deletes a user-created prompt and selects the default again when the
     * deleted one was active. A built-in (the default or a preset) cannot be
     * deleted: that is a reset, done through {@link #savePromptBody} with the
     * shipped text.
     */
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

    /**
     * Whether automatic learning of user post-dictation corrections into
     * {@code custom_words} is enabled (default {@code true}).
     */
    public boolean isAutoLearnWordsEnabled() {
        String value = readMarker(AUTO_LEARN_WORDS_FILE);
        if (value == null || value.isEmpty()) return true;
        return !"0".equals(value) && !"false".equalsIgnoreCase(value);
    }

    public void setAutoLearnWordsEnabled(boolean enabled) {
        writeMarker(AUTO_LEARN_WORDS_FILE, enabled ? "1" : "0");
    }

    /**
     * Whether the floating bubble should only appear while a text field in
     * another app has input focus (default {@code true}: that is the behaviour
     * of desktop dictation bubbles, and the reason the setting exists).
     *
     * <p>Stored as marker {@code floating_text_field_scope} ({@code "1"} /
     * {@code "0"}), so the setting survives process death the same way every
     * other non-secret setting does. Only the overlay service reads it, and it
     * reads it on the main thread when focus changes settle — never per frame.</p>
     */
    public boolean isFloatingFieldScopeEnabled() {
        String value = readMarker(FLOATING_FIELD_SCOPE_FILE);
        if (value == null || value.isEmpty()) return true;
        return !"0".equals(value) && !"false".equalsIgnoreCase(value);
    }

    public void setFloatingFieldScopeEnabled(boolean enabled) {
        writeMarker(FLOATING_FIELD_SCOPE_FILE, enabled ? "1" : "0");
    }

    // Marker file helpers: typed read/write over filesDir markers for Rust

    private String readMarker(String fileName) {
        return MarkerFileHelper.readString(appContext, fileName, null);
    }

    private void writeMarker(String fileName, String value) {
        MarkerFileHelper.writeString(appContext, fileName, value);
    }

    // One-time migration from SharedPreferences to marker files.
    //
    // Runs on first launch after an update.
    // Concurrency concerns this protects against:
    //   1. Sentinel check + legacy read + marker write is a TOCTOU race:
    //      both processes can pass the sentinel check, read the legacy
    //      SharedPreferences, and queue their own marker writes.
    //   2. The IME process can lag behind the main process. If the user
    //      disables post-processing (deletes the marker) while the IME is
    //      still in its migration block, a careless migration would resurrect
    //      the marker right after the user removed it.
    //
    // Fix: serialize the whole migration with an OS-level file lock on
    // filesDir()/pp_migrated.lock, and clear the legacy SharedPreferences
    // with a synchronous `commit()` before the sentinel. The lock guarantees
    // that any process waiting for us will only call `getSharedPreferences()`
    // AFTER our commit() returns, so it loads the cleared values and does not
    // resurrect any marker. `apply()` would not be enough because it is async:
    // a trailing process could read the legacy file before our async write
    // flushed, see the stale value, and recreate the marker.

    public static void migrateIfNeeded(Context context) {
        // The whole start-up migration is submitted to the credential lane and
        // the caller's thread does nothing but submit. Application.onCreate
        // runs on the Android main thread, and the migration performs
        // filesystem I/O that must never happen there: a cross-process file
        // lock, the SharedPreferences load, marker writes with an fsync
        // apiece, and a synchronous SharedPreferences commit. Submitting here
        // — before any component callback can run — is also what orders the
        // credential import ahead of every start-up read (the sentinel gate
        // below runs on the lane too, so the main thread performs no filesystem
        // access at all). See CredentialOperations for why a lane.
        Context app = context.getApplicationContext();
        CREDENTIAL_OPS.submit(() -> runStartupMigration(app), null, null);
    }

    /**
     * Runs one start-up migration pass on the credential lane. Never called on
     * the Android main thread. Fire-and-forget: the outcome is logged, and the
     * per-start retry re-attempts the API key import on the next start.
     */
    private static boolean runStartupMigration(Context app) {
        File filesDir = app.getFilesDir();
        File sentinel = new File(filesDir, MIGRATION_SENTINEL);
        boolean ok;
        if (sentinel.exists()) {
            // The ordinary settings migration may already be complete while a
            // previous process could not open Android Keystore. Retry the API
            // key migration independently, keeping its own process lock and
            // still going through the credential lane so it can never interleave
            // with a save or a deletion.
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

    /**
     * The full first-launch settings migration, on the credential lane. Moves
     * the non-secret legacy settings into marker files, imports the API key
     * into the encrypted store, clears the legacy SharedPreferences and drops
     * the sentinel — all serialized by the cross-process lock so a trailing
     * process cannot resurrect a marker the user just removed.
     */
    private static boolean runFullMigration(Context app, File filesDir) {
        File sentinel = new File(filesDir, MIGRATION_SENTINEL);
        File lockFile = new File(filesDir, MIGRATION_SENTINEL + ".lock");
        boolean migratedThisCall = false;
        FileLock lock = null;
        try (FileOutputStream fos = new FileOutputStream(lockFile, true)) {
            FileChannel channel = fos.getChannel();
            lock = channel.tryLock();
            if (lock == null) {
                // Another process is migrating. Return immediately: the next
                // App.onCreate in this process will catch up via the sentinel
                // check.
                return true;
            }

            // Re-check sentinel under the lock (the previous holder may have
            // completed in the meantime).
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

            // The API key has three historical homes: the Base64 pp_api_key
            // marker (most recent), EncryptedSharedPreferences (v0.1.19–v0.1.21)
            // and plain SharedPreferences (earliest). CredentialMigration reads
            // them in that recency order and moves the credential into the
            // encrypted SecureCredentialStore BEFORE removing any legacy copy —
            // the encrypted write is verified round-trip first. If encryption is
            // unavailable (device restore, key invalidation, broken Keystore) the
            // legacy copy is preserved for a later retry, and the runtime
            // fast-fail path asks the user to re-enter the key rather than
            // sending an unauthenticated request or writing plaintext.
            //
            // The coordinator removes the legacy API-key copy itself (with a
            // checked commit()), which is why it is not part of the editor below:
            // that removal must only happen after its own verified write.
            //
            // The import runs here, inside this lane task, rather than as a
            // separate submission: this task is already on the credential lane,
            // so the import stays ordered with respect to the settings screen's
            // saves and deletions (an in-flight import can never write a
            // credential the user has just deleted — see CredentialOperations).
            credentialMigration(app, legacy).migrate();

            // Synchronously commit the removal of the non-secret legacy settings
            // (see class comment).
            try {
                SharedPreferences.Editor editor = legacy.edit();
                editor.remove(LEGACY_KEY_POST_PROCESS_ENABLED);
                editor.remove(LEGACY_KEY_PROVIDER);
                editor.remove(LEGACY_KEY_API_URL);
                editor.remove(LEGACY_KEY_MODEL_NAME);
                editor.remove(LEGACY_KEY_SYSTEM_PROMPT);
                if (!editor.commit()) {
                    // Report it instead of claiming a clean migration: the
                    // sentinel at the end of this block stops it from running
                    // again, so a lost commit leaves these legacy values on disk.
                    // They are inert (the markers above already hold the values).
                    Log.e(TAG, "Legacy settings could not be cleared from SharedPreferences");
                }
            } catch (Exception e) {
                Log.e(TAG, "Failed to clear legacy SharedPreferences", e);
            }

            // Create the sentinel LAST so any trailing process that races
            // with us and somehow acquires the lock next sees the migration
            // as complete and exits early.
            try {
                sentinel.createNewFile();
                migratedThisCall = true;
            } catch (IOException e) {
                Log.e(TAG, "Failed to create migration sentinel", e);
            }
        } catch (OverlappingFileLockException e) {
            // Another thread in the same JVM already holds the lock; treat as
            // success (it will complete the migration).
            Log.d(TAG, "Migration lock held by sibling thread");
        } catch (IOException e) {
            Log.e(TAG, "Failed during migration", e);
        } finally {
            if (lock != null && lock.isValid()) {
                try { lock.release(); } catch (IOException ignored) {}
            }
            // Drop the lockfile on a successful migration so it does not leak
            // into filesDir forever. The sentinel guards against re-running
            // the migration, so the lockfile is no longer needed.
            if (migratedThisCall) {
                // Best effort; ignore failures. Deleting after releasing the
                // lock is safe — any process still holding a stale handle will
                // simply see EOF when it eventually closes.
                lockFile.delete();
            }
        }
        return true;
    }

    /**
     * The per-start API-key migration retry, on the credential lane. Keeps its
     * own cross-process file lock so it can never interleave with a save or a
     * deletion. Runs on every start, including when the main settings migration
     * already completed: the import is idempotent, and a Keystore failure or a
     * legacy cleanup that did not persist must be retried instead of being
     * written off.
     */
    private static boolean runLegacyApiKeyMigrationRetry(Context app, File filesDir) {
        File lockFile = new File(filesDir, CredentialMigration.SENTINEL_NAME + ".lock");
        try (FileOutputStream fos = new FileOutputStream(lockFile, true)) {
            FileLock lock = fos.getChannel().tryLock();
            if (lock == null) return true; // another process is migrating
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

    /**
     * Builds the API-key migration coordinator for this app's {@code filesDir}.
     *
     * <p>The rules (precedence, write-before-delete, sentinel semantics, retry)
     * live in {@link CredentialMigration} so they are covered by JVM tests; this
     * method only supplies the Android implementation of its seams and forwards
     * its diagnostics to logcat. Nothing here logs key material.
     */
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

    /** Store for [filesDir]; the Keystore key provider is shared process-wide. */
    private static SecureCredentialStore secureStore(File filesDir) {
        return new SecureCredentialStore(filesDir, new AndroidCredentialKeyProvider());
    }

    /**
     * The Android view of the legacy API-key sources: the Base64 marker file (the
     * same file {@link SecureCredentialStore} reads and removes), the prefs file
     * the older builds encrypted with {@code EncryptedSharedPreferences}, and the
     * earliest plaintext prefs.
     *
     * <p>Every removal is verified — a {@code commit()} result plus a re-read — so
     * a cleanup that did not actually persist is reported as retained and retried
     * on the next start rather than assumed to have succeeded.
     */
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
            // Non-empty, matching what SecureCredentialStore treats as a marker.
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
            // Opening EncryptedSharedPreferences CREATES its backing file, so
            // never do it when there is nothing to read: a fresh install must not
            // grow a new legacy file (nor touch the Android Keystore).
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
                // commit(), not apply() (lint's [ApplySharedPref] suggestion): the
                // caller reports the migration complete as soon as this returns,
                // so an asynchronous removal could be lost to process death and
                // leave the legacy key on disk for good — a durable removal is the
                // point. The result is used, and the removal re-read: a commit
                // that failed can leave the in-memory map already updated, so
                // checking only the map would report success while the key is
                // still on disk.
                boolean committed = encrypted.edit().remove(LEGACY_KEY_API_KEY).commit();
                return committed && encrypted.getString(LEGACY_KEY_API_KEY, null) == null;
            } catch (RuntimeException e) {
                // Retaining the old encrypted copy is safer than risking loss.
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
                // commit(): the plaintext copy must be durably gone before the
                // migration stops retrying its removal.
                boolean committed = legacy.edit().remove(LEGACY_KEY_API_KEY).commit();
                return committed && !legacy.contains(LEGACY_KEY_API_KEY);
            } catch (RuntimeException e) {
                return false;
            }
        }

        /** Opens the legacy EncryptedSharedPreferences, or null when unavailable. */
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
                // Never log this exception or any key material: the legacy store
                // simply could not be read, which the caller reports generically
                // and retries on a later start.
                return null;
            }
        }
    }

    /**
     * Writes a marker only when it does not already exist.
     *
     * <p>The legacy→marker migration runs on a background thread (see
     * {@link App#onCreate}), so it can in principle interleave with a user
     * editing settings. It used to be a plain overwrite, and the settings screen
     * therefore had to block on a {@code CountDownLatch} (with a timeout) before
     * letting the user change anything — main-thread waiting that existed purely
     * to paper over this write order.
     *
     * <p>Making the migration non-destructive removes the hazard at its root: a
     * marker that already exists means the value is either the user's or a
     * previous migration's, and in both cases it must not be replaced by a stale
     * legacy preference. With no possible clobber there is nothing to
     * synchronise, so no listener of this class ever waits on the UI thread.
     */
    private static void writeMarkerIfAbsent(File filesDir, String fileName, String value) {
        // Unique-temp + fsync + non-replacing promotion via MarkerFileHelper so
        // concurrent writers never share a temp path and never overwrite an
        // existing marker (P1.2).
        // Empty values are intentionally ignored: the marker is only ever
        // created, never deleted here. The previous delete-on-empty branch was a
        // no-op (the exists() guard above already returned when present), and
        // deleting a marker from a migration path could clobber a user value.
        MarkerFileHelper.writeStringIfAbsentToFile(filesDir, fileName, value);
    }


}
