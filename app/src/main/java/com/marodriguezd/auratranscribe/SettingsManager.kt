package com.marodriguezd.auratranscribe

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.function.Consumer
import java.util.function.Function

class SettingsManager(context: Context) : PostProcessor.PostProcessorSettings {
    private val appContext: Context = context.applicationContext

    class Provider(
        @JvmField val id: String,
        @JvmField val label: String,
        @JvmField val baseUrl: String?,
        @JvmField val defaultModel: String
    )

    fun interface ApiKeyCallback {
        fun onApiKeySaved(saved: Boolean)
    }

    override fun isPostProcessSwitchedOn(): Boolean {
        return isPostProcessMarkerSet()
            && isProviderAvailable(providerId)
    }

    fun isPostProcessMarkerSet(): Boolean {
        val cached = sCachedMarkerEnabled
        if (cached != null) return cached
        val exists = MarkerFileHelper.exists(appContext, MarkerStore.PP_ENABLED)
        sCachedMarkerEnabled = exists
        return exists
    }

    fun setPostProcessEnabled(enabled: Boolean) {
        val effective = enabled && isProviderAvailable(providerId)
        // The cache follows the confirmed write, never precedes
        // it (tanda C M15): an unconfirmed value here would make
        // every later read affirm a state the disk does not hold.
        if (MarkerFileHelper.setExists(appContext, MarkerStore.PP_ENABLED, effective)) {
            sCachedMarkerEnabled = effective
        } else {
            sCachedMarkerEnabled = null
            Log.e(TAG, "setPostProcessEnabled: marker write not confirmed; cache invalidated")
        }
        if (!effective) unloadLocalLlmAsync()
    }

    fun setPostProcessEnabledAsync(enabled: Boolean) {
        val effective = enabled && isProviderAvailable(providerId)
        CREDENTIAL_OPS.submit(
            {
                if (MarkerFileHelper.setExists(appContext, MarkerStore.PP_ENABLED, effective)) {
                    sCachedMarkerEnabled = effective
                } else {
                    sCachedMarkerEnabled = null
                    Log.e(TAG, "setPostProcessEnabledAsync: marker write not confirmed; cache invalidated")
                }
                if (!effective) LocalLlmRouter.PRODUCTION.unloadIfLoaded()
                true
            }, null, null
        )
    }

    override fun readApiKey(callbackExecutor: Executor?, callback: Consumer<ApiKeyRead>?) {
        val cb = callback ?: return
        CREDENTIAL_OPS.submitValue(
            ::readApiKeyOnLane, callbackExecutor,
            { result -> cb.accept(result ?: ApiKeyRead.unreadable()) }
        )
    }

    fun readPostProcessEnabled(
        callbackExecutor: Executor?,
        callback: Consumer<Boolean>?
    ) {
        submitResolved(callbackExecutor, callback, { providerId ->
            val switchedOn = isPostProcessSwitchedOn()
            if (PROVIDER_LOCAL_LLM != providerId) {
                resolvePostProcessEnabled(switchedOn, providerId, readApiKeyOnLane())
            } else {
                resolvePostProcessEnabled(
                    switchedOn, providerId, null,
                    getLocalLlmModelStore().hasValidActiveModel(),
                    LocalLlmRouter.PRODUCTION.isAvailable()
                )
            }
        })
    }

    /**
     * The settings screen's switch state: the persisted preference
     * alone — the marker as [isPostProcessMarkerSet] reads it, gated
     * only by provider availability — resolved on the credential
     * lane like [readPostProcessEnabled] but WITHOUT that read's
     * capability legs (credential, valid local model, native
     * engine). Those legs answer "can refinement run right now" for
     * status surfaces (Home line, IME toggle); the settings switch
     * instead EDITS the preference, and its own save path persists
     * from the switch, so binding the switch to the capability
     * resolution showed a stored ON as OFF whenever a capability
     * input read false at load time — and Save then wrote that OFF
     * back over the stored ON.
     */
    fun readPostProcessSwitchState(
        callbackExecutor: Executor?,
        callback: Consumer<Boolean>?
    ) {
        submitResolved(callbackExecutor, callback, { providerId ->
            resolveSwitchStateOnOpen(isPostProcessMarkerSet(), providerId)
        })
    }

    fun readPostProcessConfigured(
        callbackExecutor: Executor?,
        callback: Consumer<Boolean>?
    ) {
        submitResolved(callbackExecutor, callback, { providerId ->
            if (PROVIDER_LOCAL_LLM != providerId) {
                resolvePostProcessConfigured(providerId, readApiKeyOnLane())
            } else {
                resolvePostProcessConfigured(
                    providerId, null,
                    getLocalLlmModelStore().hasValidActiveModel(),
                    LocalLlmRouter.PRODUCTION.isAvailable()
                )
            }
        })
    }

    private fun submitResolved(
        callbackExecutor: Executor?,
        callback: Consumer<Boolean>?,
        resolve: Function<String, Boolean>
    ) {
        val cb = callback ?: return
        CREDENTIAL_OPS.submitValue(
            { resolve.apply(providerId) },
            callbackExecutor,
            { result -> cb.accept(result == true) }
        )
    }

    /**
     * The post-processing key read, with the shared-BYOK-key fallback
     * (see [ByokKeySharing]): when this surface stores no key
     * and the cloud ASR surface is configured for the same shareable
     * provider, that surface's key serves here too. Runs on the
     * credential lane, like every credential read.
     */
    private fun readApiKeyOnLane(): ApiKeyRead {
        val own = readOwnApiKeyOnLane()
        if (own.status() != ApiKeyRead.Status.ABSENT) return own
        if (!ByokKeySharing.providersCoincide(providerId, getCloudAsrProviderId())) {
            return own
        }
        return ByokKeySharing.withFallback(own, readOwnCloudAsrApiKeyOnLane())
    }

    private fun readOwnApiKeyOnLane(): ApiKeyRead {
        val filesDir = appContext.filesDir
        return CredentialRead.gather(
            filesDir,
            secureStore(filesDir),
            { readMarker(PP_API_KEY_FILE) },
            { encoded ->
                try {
                    String(
                        Base64.decode(encoded, Base64.NO_WRAP), StandardCharsets.UTF_8
                    )
                } catch (e: Exception) {
                    Log.e(
                        TAG, "Failed to decode API key from marker: "
                            + e.javaClass.simpleName
                    )
                    null
                }
            },
            { message -> Log.e(TAG, message) }
        )
    }

    fun getApiUrl(): String {
        val value = readMarker(MarkerStore.PP_API_URL)
        return if (value == null || value.isEmpty()) DEFAULT_API_URL else value
    }

    fun setApiUrl(url: String?) {
        writeMarker(MarkerStore.PP_API_URL, url)
    }

    override val providerId: String
        get() {
            val cached = sCachedProviderId
            if (cached != null) return cached
            val value = readMarker(MarkerStore.PP_PROVIDER)
            val resolved = if (value == null || value.isEmpty()) "custom" else value
            sCachedProviderId = resolved
            return resolved
        }

    fun setProviderId(id: String?) {
        // The file gets the resolved, trimmed id (audit B24):
        // writing the raw argument let cache and file diverge
        // (null wrote a deletion the cache called "custom"; spaces
        // persisted verbatim and silently disabled the provider).
        val resolved = if (id == null || id.trim { it <= ' ' }.isEmpty()) "custom" else id.trim { it <= ' ' }
        if (writeMarker(MarkerStore.PP_PROVIDER, resolved)) {
            sCachedProviderId = resolved
        } else {
            sCachedProviderId = null
            Log.e(TAG, "setProviderId: marker write not confirmed; cache invalidated")
        }
        if (PROVIDER_LOCAL_LLM != resolved) unloadLocalLlmAsync()
    }

    fun getLocalLlmModelStore(): LocalLlmModelStore {
        return LocalLlmModelStore(appContext.filesDir)
    }

    override fun getLocalModelPath(): String {
        val active = getLocalLlmModelStore().resolveActiveModelFile()
        return active?.absolutePath ?: ""
    }

    override fun getLocalThreads(): Int {
        return LocalLlmRouter.clampThreads(
            readIntMarker(
                MarkerStore.PP_LOCAL_THREADS,
                DeviceMemoryPolicy.BASELINE_THREADS
            )
        )
    }

    override fun getLocalContextSize(): Int {
        // Fixed at 4,096 tokens by the maintainer's decision of
        // 2026-12-28 (the F2-P4 device table): the pp_local_ctx
        // marker is no longer read as a setting, so a stored value
        // — the A059 still carries the "1024" the F2-P4 pass
        // restored — cannot resurrect the old adaptive default.
        return LocalLlmRouter.FIXED_CONTEXT_SIZE
    }

    override val idleUnloadPreference: DeviceMemoryPolicy.IdleUnloadPreference
        get() = DeviceMemoryPolicy.parseIdleUnloadPreference(
            readMarker(MarkerStore.PP_LOCAL_IDLE_UNLOAD)
        )

    fun setIdleUnloadPreference(preference: DeviceMemoryPolicy.IdleUnloadPreference?) {
        writeMarker(
            MarkerStore.PP_LOCAL_IDLE_UNLOAD,
            DeviceMemoryPolicy.idleUnloadPreferenceMarkerValue(preference)
        )
    }

    override val deviceRamTier: DeviceMemoryPolicy.RamTier
        get() {
            try {
                val am = appContext.getSystemService(Context.ACTIVITY_SERVICE)
                    as? android.app.ActivityManager
                if (am != null) {
                    val mi = android.app.ActivityManager.MemoryInfo()
                    am.getMemoryInfo(mi)
                    return DeviceMemoryPolicy.classifyTier(mi.totalMem, am.isLowRamDevice)
                }
            } catch (ignored: Exception) {
            }
            return DeviceMemoryPolicy.RamTier.BASELINE_4GB
        }

    private fun readIntMarker(fileName: String, defaultValue: Int): Int {
        val raw = readMarker(fileName)
        if (raw == null || raw.trim { it <= ' ' }.isEmpty()) return defaultValue
        try {
            return raw.trim { it <= ' ' }.toInt()
        } catch (ignored: NumberFormatException) {
            return defaultValue
        }
    }

    override fun getEffectiveApiUrl(): String {
        val p = providerById(providerId)
        if (p.baseUrl != null) return p.baseUrl
        return getApiUrl()
    }

    fun setApiKey(key: String?, callbackExecutor: Executor?, callback: ApiKeyCallback?) {
        val keyCopy = key
        CREDENTIAL_OPS.submit(
            {
                if (keyCopy == null || keyCopy.isEmpty()) {
                    deleteCredential()
                } else {
                    storeCredential(keyCopy)
                }
            },
            callbackExecutor,
            if (callback == null) null else callback::onApiKeySaved
        )
    }

    private fun storeCredential(key: String): Boolean {
        return credentialMigration(appContext, legacyPrefs(appContext)).store(key)
    }

    private fun deleteCredential(): Boolean {
        return credentialMigration(appContext, legacyPrefs(appContext)).forget()
    }

    // cloud ASR
    //
    // Optional BYOK transcription layer. The on-device engine is the
    // default: the engine marker is absent (local) unless the user
    // explicitly picks cloud in Models. The API key lives in its own
    // SecureCredentialStore file (same AES-256-GCM + KeyStore machinery
    // as the post-processing key, separate store instance) and is only
    // ever read or written on the credential lane.

    fun isCloudAsrEngineSelected(): Boolean {
        return CLOUD_ASR_ENGINE_CLOUD == readMarker(MarkerStore.CLOUD_ASR_ENGINE)
    }

    fun getCloudAsrProviderId(): String {
        val value = readMarker(MarkerStore.CLOUD_ASR_PROVIDER)
        return if (value == null || value.isEmpty()) {
            CloudAsrProviders.PROVIDER_OPENAI
        } else {
            value.trim { it <= ' ' }
        }
    }

    fun getCloudAsrApiUrl(): String {
        val value = readMarker(MarkerStore.CLOUD_ASR_API_URL)
        return value ?: ""
    }

    /**
     * The cloud ASR key read, with the same shared-BYOK-key fallback
     * in the other direction: no key of its own plus the same
     * shareable provider in post-processing means that key serves.
     */
    private fun readCloudAsrApiKeyOnLane(): ApiKeyRead {
        val own = readOwnCloudAsrApiKeyOnLane()
        if (own.status() != ApiKeyRead.Status.ABSENT) return own
        if (!ByokKeySharing.providersCoincide(providerId, getCloudAsrProviderId())) {
            return own
        }
        return ByokKeySharing.withFallback(own, readOwnApiKeyOnLane())
    }

    private fun readOwnCloudAsrApiKeyOnLane(): ApiKeyRead {
        val store = cloudAsrStore(appContext.filesDir)
        if (!store.exists()) return ApiKeyRead.absent()
        try {
            val key = store.read()
            return if (key != null) ApiKeyRead.loaded(key) else ApiKeyRead.absent()
        } catch (e: SecureCredentialStore.CredentialStoreException) {
            Log.e(
                TAG, "Stored cloud ASR API key could not be decrypted ("
                    + e.javaClass.simpleName + "); re-enter it in Models"
            )
            return ApiKeyRead.unreadable()
        }
    }

    fun readCloudAsrApiKey(callbackExecutor: Executor?, callback: Consumer<ApiKeyRead>?) {
        val cb = callback ?: return
        CREDENTIAL_OPS.submitValue(
            ::readCloudAsrApiKeyOnLane, callbackExecutor,
            { result -> cb.accept(result ?: ApiKeyRead.unreadable()) }
        )
    }

    fun setCloudAsrApiKey(key: String?, callbackExecutor: Executor?, callback: ApiKeyCallback?) {
        val keyCopy = key
        CREDENTIAL_OPS.submit(
            {
                val store = cloudAsrStore(appContext.filesDir)
                if (keyCopy == null || keyCopy.isEmpty()) {
                    store.delete()
                } else {
                    try {
                        store.store(keyCopy)
                        true
                    } catch (e: SecureCredentialStore.CredentialStoreException) {
                        Log.e(
                            TAG, "Cloud ASR API key could not be stored ("
                                + e.javaClass.simpleName + ")"
                        )
                        false
                    }
                }
            },
            callbackExecutor,
            if (callback == null) null else callback::onApiKeySaved
        )
    }

    /**
     * Resolves the full cloud configuration (provider, endpoint, model
     * and decrypted key) on the credential lane. The result is only
     * usable when `CloudAsrConfig.isConfigured()` holds.
     */
    @Suppress("EXPOSED_PARAMETER_TYPE")
    fun readCloudAsrConfig(
        callbackExecutor: Executor?,
        callback: Consumer<CloudAsrConfig>?
    ) {
        val cb = callback ?: return
        CREDENTIAL_OPS.submitValue(
            ::resolveCloudAsrConfigOnLane, callbackExecutor,
            { result -> cb.accept(result ?: CloudAsrConfig(null, "", "", "", null)) }
        )
    }

    private fun resolveCloudAsrConfigOnLane(): CloudAsrConfig {
        val provider = CloudAsrProviders.providerById(getCloudAsrProviderId())
        val key = readCloudAsrApiKeyOnLane()
        return CloudAsrConfig(
            provider,
            CloudAsrConfig.resolveBaseUrl(provider, getCloudAsrApiUrl()),
            CloudAsrConfig.resolveModel(provider, readMarker(MarkerStore.CLOUD_ASR_MODEL)),
            if (key.hasCredential()) key.key() else "",
            readMarker(MarkerStore.MODEL_LANGUAGE)
        )
    }

    override fun getModelName(): String {
        val value = readMarker(MarkerStore.PP_MODEL)
        return if (value == null || value.isEmpty()) DEFAULT_MODEL else value
    }

    fun setModelName(model: String?) {
        writeMarker(MarkerStore.PP_MODEL, model)
    }

    override fun getActivePromptBody(): String {
        return getPromptBody(activePromptProfileId)
    }

    val promptProfileIds: List<String>
        get() {
        val ids = ArrayList(
            listOf(
                PROMPT_DEFAULT_ID, PROMPT_FORMAL_ID, PROMPT_CASUAL_ID, PROMPT_VERY_CASUAL_ID,
                PROMPT_EXCITED_ID
            )
        )
        ids.addAll(PromptProfiles.customIds(appContext.filesDir))
        return ids
    }

    fun getPromptProfileLabel(id: String?): String? {
        if (PROMPT_DEFAULT_ID == id) return appContext.getString(R.string.pp_prompt_default_name)
        if (PROMPT_FORMAL_ID == id) return appContext.getString(R.string.pp_prompt_formal_name)
        if (PROMPT_CASUAL_ID == id) return appContext.getString(R.string.pp_prompt_casual_name)
        if (PROMPT_VERY_CASUAL_ID == id) {
            return appContext.getString(R.string.pp_prompt_very_casual_name)
        }
        if (PROMPT_EXCITED_ID == id) return appContext.getString(R.string.pp_prompt_excited_name)
        return id
    }

    val activePromptProfileId: String
        get() {
        val id = readMarker(MarkerStore.PP_PROMPT_PROFILE)
        return if (id == null || id.trim { it <= ' ' }.isEmpty()) {
            PROMPT_DEFAULT_ID
        } else {
            id.trim { it <= ' ' }
        }
    }

    fun setActivePromptProfileId(id: String?) {
        writeMarker(
            MarkerStore.PP_PROMPT_PROFILE,
            if (id == null || id.trim { it <= ' ' }.isEmpty()) {
                PROMPT_DEFAULT_ID
            } else {
                id.trim { it <= ' ' }
            }
        )
    }

    fun getPromptBody(id: String?): String {
        val stored = PromptProfiles.read(appContext.filesDir, id)
        if (stored != null) return stored
        if (PROMPT_DEFAULT_ID == id) {
            val legacy = readMarker(MarkerStore.PP_PROMPT)
            if (legacy != null && legacy.trim { it <= ' ' }.isNotEmpty()) return legacy
        }
        val builtIn = builtInPromptBody(id)
        if (builtIn != null) return builtIn
        return getDefaultPrompt()
    }

    fun builtInPromptBody(id: String?): String? {
        if (id == null) return null
        if (PROMPT_DEFAULT_ID == id) return getDefaultPrompt()
        val styleRes = if (PROMPT_FORMAL_ID == id) {
            R.string.pp_style_formal
        } else if (PROMPT_CASUAL_ID == id) {
            R.string.pp_style_casual
        } else if (PROMPT_VERY_CASUAL_ID == id) {
            R.string.pp_style_very_casual
        } else if (PROMPT_EXCITED_ID == id) {
            R.string.pp_style_excited
        } else {
            0
        }
        if (styleRes == 0) return null
        return appContext.getString(R.string.pp_default_prompt) +
            "\n\n" + appContext.getString(styleRes)
    }

    fun getDefaultPrompt(): String {
        return appContext.getString(R.string.pp_default_prompt)
    }

    override fun getVoiceEditPrompt(): String {
        return appContext.getString(R.string.pp_voice_edit_prompt)
    }

    private fun readFlagMarker(fileName: String): Boolean {
        val value = readMarker(fileName)
        if (value == null || value.isEmpty()) return true
        return value != "0" && !value.equals("false", ignoreCase = true)
    }

    override fun isVoiceEditEnabled(): Boolean {
        return readFlagMarker(MarkerStore.PP_VOICE_EDIT)
    }

    fun setVoiceEditEnabled(enabled: Boolean) {
        writeMarker(MarkerStore.PP_VOICE_EDIT, if (enabled) "1" else "0")
    }

    fun getAppProfileRules(): AppProfileRules {
        return AppProfileRules(appContext.filesDir)
    }

    fun getStyleContexts(): StyleContexts {
        return StyleContexts(appContext.filesDir)
    }

    /** The dictation context whose style applies, or null when none is active. */
    fun getActiveStyleContext(): String? {
        return getStyleContexts().activeContext
    }

    /** Whether the Style screen's Automatic (per-app) context mode is on. */
    fun isStyleContextAuto(): Boolean {
        return getStyleContexts().isAutoActive
    }

    override fun getPromptBodyForApp(appPackage: String?): String {
        return getPromptBody(resolvePromptId(appPackage))
    }

    private fun resolvePromptId(appPackage: String?): String? {
        return resolvePromptId(
            getAppProfileRules().loadAll(),
            getStyleContexts().loadAll(), getActiveStyleContext(),
            isStyleContextAuto(), appPackage, activePromptProfileId,
            HashSet(promptProfileIds)
        )
    }

    override fun isUsingDefaultBuiltInPromptForApp(appPackage: String?): Boolean {
        val resolvedId = resolvePromptId(appPackage)
        if (PROMPT_DEFAULT_ID != resolvedId) return false
        val defaultPromptTrimmed = getDefaultPrompt().trim { it <= ' ' }
        val storedOverride = PromptProfiles.read(appContext.filesDir, PROMPT_DEFAULT_ID)
        if (storedOverride != null && storedOverride.trim { it <= ' ' }.isNotEmpty()) {
            return storedOverride.trim { it <= ' ' } == defaultPromptTrimmed
        }
        val legacy = readMarker(MarkerStore.PP_PROMPT)
        if (legacy != null && legacy.trim { it <= ' ' }.isNotEmpty()) {
            return legacy.trim { it <= ' ' } == defaultPromptTrimmed
        }
        return true
    }

    /**
     * The dictation language the local refinement stage prompts in:
     * the pinned model language when it names a concrete language,
     * otherwise the device-language prior — the same priority the
     * engine's language guard applies. `null` when neither names
     * one of the six shipped languages.
     */
    override fun getDictationLanguage(): String? {
        return LocalizedRefinementPrompts.selectLanguage(
            readMarker(MarkerStore.MODEL_LANGUAGE),
            readMarker(MarkerStore.DEVICE_LANGUAGE)
        )
    }

    /**
     * The resolved profile id when the prompt for `appPackage`
     * is an unmodified built-in: no saved override file under the id,
     * and for the default profile no differing legacy body either. A
     * stored override is the user's own text and always wins verbatim,
     * so it answers `null` here, as does any custom profile.
     */
    override fun getBuiltInProfileIdForApp(appPackage: String?): String? {
        val resolvedId = resolvePromptId(appPackage)
        if (!PromptProfiles.isBuiltInId(resolvedId)) return null
        if (PromptProfiles.read(appContext.filesDir, resolvedId) != null) return null
        if (PROMPT_DEFAULT_ID == resolvedId) {
            val legacy = readMarker(MarkerStore.PP_PROMPT)
            if (legacy != null && legacy.trim { it <= ' ' }.isNotEmpty()
                && legacy.trim { it <= ' ' } != getDefaultPrompt().trim { it <= ' ' }
            ) {
                return null
            }
        }
        return resolvedId
    }

    fun savePromptBody(id: String?, body: String?): Boolean {
        if (id == null || id.trim { it <= ' ' }.isEmpty()) return false
        val filesDir = appContext.filesDir
        val builtIn = builtInPromptBody(id)
        if (builtIn != null) {
            val trimmed = body?.trim { it <= ' ' } ?: ""
            if (trimmed.isEmpty() || trimmed == builtIn.trim { it <= ' ' }) {
                val removed = PromptProfiles.delete(filesDir, id)
                if (PROMPT_DEFAULT_ID == id) writeMarker(MarkerStore.PP_PROMPT, "")
                return removed
            }
        }
        return PromptProfiles.write(filesDir, id, body)
    }

    fun createPromptProfile(name: String?, body: String?): String? {
        val filesDir = appContext.filesDir
        val id = PromptProfiles.uniqueId(filesDir, name) ?: return null
        return if (PromptProfiles.write(filesDir, id, body)) id else null
    }

    fun deletePromptProfile(id: String?): Boolean {
        if (id == null || PromptProfiles.isBuiltInId(id)) return false
        val deleted = PromptProfiles.delete(appContext.filesDir, id)
        if (deleted) {
            if (id == activePromptProfileId) {
                setActivePromptProfileId(PROMPT_DEFAULT_ID)
            }
            getAppProfileRules().pruneMissingProfiles(HashSet(promptProfileIds))
            getStyleContexts().pruneMissingProfiles(HashSet(promptProfileIds))
        }
        return deleted
    }

    fun getMicMode(): String {
        val value = readMarker(MarkerStore.MIC_MODE)
        return if (value != null && value.trim { it <= ' ' }.isNotEmpty()) {
            value.trim { it <= ' ' }
        } else {
            AudioDeviceManager.MIC_MODE_BUILTIN_ONLY
        }
    }

    fun setMicMode(mode: String?) {
        val value = mode ?: AudioDeviceManager.MIC_MODE_BUILTIN_ONLY
        writeMarker(MarkerStore.MIC_MODE, value)
        AudioDeviceManager.onMicModeChanged(value)
    }

    val isAutoLearnWordsEnabled: Boolean
        get() {
        return readFlagMarker(MarkerStore.AUTO_LEARN_WORDS)
    }

    fun setAutoLearnWordsEnabled(enabled: Boolean) {
        writeMarker(MarkerStore.AUTO_LEARN_WORDS, if (enabled) "1" else "0")
    }

    /**
     * Deterministic dictation cleanup (fillers, accidental repetitions,
     * punctuation spacing, sentence capitalization) runs in the Rust
     * engine on final dictation text, on by default; the engine reads this
     * same marker directly, with the same flag semantics as
     * [readFlagMarker]: absent means on.
     */
    val isDictationCleanupEnabled: Boolean
        get() {
        return readFlagMarker(MarkerStore.DICTATION_CLEANUP)
    }

    fun setDictationCleanupEnabled(enabled: Boolean) {
        writeMarker(MarkerStore.DICTATION_CLEANUP, if (enabled) "1" else "0")
    }

    val isFloatingFieldScopeEnabled: Boolean
        get() {
        return readFlagMarker(MarkerStore.FLOATING_FIELD_SCOPE)
    }

    fun setFloatingFieldScopeEnabled(enabled: Boolean) {
        writeMarker(MarkerStore.FLOATING_FIELD_SCOPE, if (enabled) "1" else "0")
    }

    /**
     * Whether the floating bubble's first-use tutorial (piece 4.4) has
     * been seen and dismissed. Unlike the opt-out flags above, absence
     * means NOT seen: the tutorial shows until the user dismisses it
     * (or starts a session), and never again afterwards.
     */
    fun isFloatingTutorialSeen(): Boolean {
        val value = readMarker(MarkerStore.FLOATING_TUTORIAL_SEEN)
        return value != null && value.isNotEmpty()
            && value != "0" && !value.equals("false", ignoreCase = true)
    }

    fun setFloatingTutorialSeen() {
        writeMarker(MarkerStore.FLOATING_TUTORIAL_SEEN, "1")
    }

    private fun readMarker(fileName: String): String? {
        return MarkerFileHelper.readString(appContext, fileName, null)
    }

    private fun writeMarker(fileName: String, value: String?): Boolean {
        return MarkerFileHelper.writeString(appContext, fileName, value)
    }

    private class AndroidLegacySources(
        private val app: Context,
        private val legacy: SharedPreferences?
    ) : CredentialMigration.LegacySources {
        private val legacyEncryptedFile: File = File(
            File(app.applicationInfo.dataDir, "shared_prefs"),
            LEGACY_ENCRYPTED_PREFS_NAME + ".xml"
        )

        override fun hasMarker(): Boolean {
            return MarkerFileHelper.readStringFromFile(
                app.filesDir, PP_API_KEY_FILE, null
            ) != null
        }

        override fun deleteMarker(): Boolean {
            MarkerFileHelper.delete(app, PP_API_KEY_FILE)
            return !File(app.filesDir, PP_API_KEY_FILE).exists()
        }

        override fun hasLegacyEncrypted(): Boolean {
            return legacyEncryptedFile.exists()
        }

        override fun readLegacyEncrypted(): CredentialMigration.LegacyRead {
            if (!legacyEncryptedFile.exists()) {
                return CredentialMigration.LegacyRead(true, null)
            }
            val encrypted = openLegacyEncrypted()
                ?: return CredentialMigration.LegacyRead.unavailable()
            try {
                val key = encrypted.getString(LEGACY_KEY_API_KEY, "")
                return CredentialMigration.LegacyRead(
                    true, if (key == null || key.isEmpty()) null else key
                )
            } catch (e: RuntimeException) {
                return CredentialMigration.LegacyRead.unavailable()
            }
        }

        override fun deleteLegacyEncrypted(): Boolean {
            if (!legacyEncryptedFile.exists()) return true
            val encrypted = openLegacyEncrypted() ?: return false
            try {
                val committed = encrypted.edit().remove(LEGACY_KEY_API_KEY).commit()
                return committed && encrypted.getString(LEGACY_KEY_API_KEY, null) == null
            } catch (e: RuntimeException) {
                return false
            }
        }

        override fun hasLegacyPlain(): Boolean {
            return legacy != null && legacy.contains(LEGACY_KEY_API_KEY)
        }

        override fun legacyPlain(): String? {
            return legacy?.getString(LEGACY_KEY_API_KEY, null)
        }

        override fun deleteLegacyPlain(): Boolean {
            val prefs = legacy ?: return true
            if (!prefs.contains(LEGACY_KEY_API_KEY)) return true
            try {
                val committed = prefs.edit().remove(LEGACY_KEY_API_KEY).commit()
                return committed && !prefs.contains(LEGACY_KEY_API_KEY)
            } catch (e: RuntimeException) {
                return false
            }
        }

        private fun openLegacyEncrypted(): SharedPreferences? {
            try {
                val masterKey = MasterKey.Builder(app)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                return EncryptedSharedPreferences.create(
                    app,
                    LEGACY_ENCRYPTED_PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (e: Exception) {
                return null
            }
        }
    }

    companion object {
        private const val TAG = "SettingsManager"
        private const val PREFS_NAME = "transcribe_settings"
        private const val LEGACY_KEY_POST_PROCESS_ENABLED = "post_process_enabled"
        private const val LEGACY_KEY_PROVIDER = "pp_provider"
        private const val LEGACY_KEY_API_URL = "api_url"
        private const val LEGACY_KEY_MODEL_NAME = "model_name"
        private const val LEGACY_KEY_SYSTEM_PROMPT = "system_prompt"
        private const val LEGACY_KEY_API_KEY = "api_key"
        private const val LEGACY_ENCRYPTED_PREFS_NAME = PREFS_NAME + "_encrypted"
        private const val PP_API_KEY_FILE = SecureCredentialStore.LEGACY_MARKER_FILE
        private const val MIGRATION_SENTINEL = MarkerStore.MIGRATION_SENTINEL
        private const val DEFAULT_API_URL = "https://api.openai.com/v1"
        private const val DEFAULT_MODEL = "gpt-4o-mini"

        const val PROVIDER_LOCAL_LLM = "local_llm"

        @JvmField
        val PROVIDERS: Array<Provider> = arrayOf(
            Provider(PROVIDER_LOCAL_LLM, "On-Device GGUF (Local)", null, ""),
            Provider("groq", "Groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile"),
            Provider("openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
            Provider(
                "gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
                "gemini-3.8-flash"
            ),
            Provider("anthropic", "Anthropic", "https://api.anthropic.com/v1", "claude-haiku-4-5"),
            Provider("deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
            Provider("cerebras", "Cerebras", "https://api.cerebras.ai/v1", "llama-3.3-70b"),
            Provider(
                "openrouter", "OpenRouter", "https://openrouter.ai/api/v1",
                "meta-llama/llama-3.3-70b-instruct"
            ),
            Provider("mistral", "Mistral", "https://api.mistral.ai/v1", "mistral-small-latest"),
            Provider(
                "together", "Together", "https://api.together.xyz/v1",
                "meta-llama/Llama-3.3-70B-Instruct-Turbo"
            ),
            Provider("ollama", "Ollama (local)", "http://localhost:11434/v1", "llama3.2"),
            Provider("custom", "Custom", null, "")
        )

        const val CLOUD_ASR_ENGINE_CLOUD = "cloud"

        const val PROMPT_DEFAULT_ID = PromptProfiles.DEFAULT_ID
        const val PROMPT_FORMAL_ID = PromptProfiles.FORMAL_ID
        const val PROMPT_CASUAL_ID = PromptProfiles.CASUAL_ID
        const val PROMPT_VERY_CASUAL_ID = PromptProfiles.VERY_CASUAL_ID
        const val PROMPT_EXCITED_ID = PromptProfiles.EXCITED_ID

        private val CREDENTIAL_OPS = CredentialOperations(
            Executors.newSingleThreadExecutor { runnable ->
                val thread = Thread(runnable, "credential-ops")
                thread.isDaemon = true
                thread
            },
            { message -> Log.e(TAG, message) }
        )

        @Volatile
        private var sCachedMarkerEnabled: Boolean? = null

        @Volatile
        private var sCachedProviderId: String? = null

        private val DIAGNOSTICS: CredentialMigration.Diagnostics =
            object : CredentialMigration.Diagnostics {
                override fun warn(message: String) {
                    Log.w(TAG, message)
                }

                override fun error(message: String) {
                    Log.e(TAG, message)
                }
            }

        @JvmStatic
        fun isProviderAvailable(id: String?): Boolean {
            if (id == null) return false
            for (p in PROVIDERS) if (p.id == id) return true
            return false
        }

        @JvmStatic
        fun resolveEnabledOnSave(providerId: String?, requested: Boolean): Boolean {
            return requested && isProviderAvailable(providerId)
        }

        /**
         * What the settings screen's enable switch shows when the
         * screen opens: the stored preference and nothing else. The
         * capability legs of [resolvePostProcessEnabled] (credential,
         * valid local model, native engine) deliberately do not
         * enter — they describe whether refinement can run, not what
         * the user stored, and the save path persists from this
         * switch, so a capability-shaped OFF here would be saved
         * back over a stored ON.
         */
        @JvmStatic
        fun resolveSwitchStateOnOpen(
            markerEnabled: Boolean,
            providerId: String?
        ): Boolean {
            return markerEnabled && isProviderAvailable(providerId)
        }

        @JvmStatic
        fun providerById(id: String?): Provider {
            for (p in PROVIDERS) if (p.id == id) return p
            return PROVIDERS[PROVIDERS.size - 1]
        }

        @JvmStatic
        fun resolvePostProcessConfigured(
            providerId: String?,
            credential: ApiKeyRead?
        ): Boolean {
            return resolvePostProcessConfigured(providerId, credential, false, false)
        }

        @JvmStatic
        fun resolvePostProcessConfigured(
            providerId: String?,
            credential: ApiKeyRead?,
            hasValidLocalModel: Boolean,
            isLocalNativeAvailable: Boolean
        ): Boolean {
            if (!isProviderAvailable(providerId)) return false
            if (PROVIDER_LOCAL_LLM == providerId) {
                return hasValidLocalModel && isLocalNativeAvailable
            }
            return credential != null && credential.hasCredential()
        }

        @JvmStatic
        fun resolvePostProcessEnabled(
            switchedOn: Boolean,
            providerId: String?,
            credential: ApiKeyRead?
        ): Boolean {
            return resolvePostProcessEnabled(switchedOn, providerId, credential, false, false)
        }

        @JvmStatic
        fun resolvePostProcessEnabled(
            switchedOn: Boolean,
            providerId: String?,
            credential: ApiKeyRead?,
            hasValidLocalModel: Boolean,
            isLocalNativeAvailable: Boolean
        ): Boolean {
            return switchedOn && resolvePostProcessConfigured(
                providerId, credential, hasValidLocalModel, isLocalNativeAvailable
            )
        }

        private fun unloadLocalLlmAsync() {
            CREDENTIAL_OPS.submit(
                {
                    LocalLlmRouter.PRODUCTION.unloadIfLoaded()
                    true
                }, null, null
            )
        }

        /**
         * Pure prompt resolution, most specific first: a per-app rule wins over
         * the active dictation context, which wins over the global profile.
         * With no app package and no active context the global profile applies,
         * exactly as before this wiring existed.
         */
        @JvmStatic
        fun resolvePromptId(
            appRules: Map<String, String>?,
            styleRules: Map<String, String>?,
            activeContext: String?,
            appPackage: String?,
            fallbackProfileId: String?,
            availableProfileIds: Set<String>?
        ): String? {
            return resolvePromptId(
                appRules, styleRules, activeContext, false,
                appPackage, fallbackProfileId, availableProfileIds
            )
        }

        /**
         * The same chain with the Style screen's Automatic mode: when
         * `autoContext` is on and the dictation names its target app,
         * the effective context is the app's classified category
         * ([AppCategoryClassifier]) instead of the pinned context. A
         * per-app rule still wins over the classified context, and with no
         * target package the pinned context (or the global profile) applies
         * unchanged — surfaces that dictate without a package are unaffected.
         */
        @JvmStatic
        fun resolvePromptId(
            appRules: Map<String, String>?,
            styleRules: Map<String, String>?,
            activeContext: String?,
            autoContext: Boolean,
            appPackage: String?,
            fallbackProfileId: String?,
            availableProfileIds: Set<String>?
        ): String? {
            var effectiveContext = activeContext
            if (autoContext && appPackage != null && appPackage.trim { it <= ' ' }.isNotEmpty()) {
                effectiveContext = AppCategoryClassifier.classify(appPackage)
            }
            val contextResolved = StyleContexts.resolveProfileId(
                styleRules, effectiveContext, fallbackProfileId, availableProfileIds
            )
            if (appPackage == null || appPackage.trim { it <= ' ' }.isEmpty()) {
                return contextResolved
            }
            return AppProfileRules.resolveProfileId(
                appRules, appPackage, contextResolved, availableProfileIds
            )
        }

        @JvmStatic
        fun migrateIfNeeded(context: Context) {
            val app = context.applicationContext
            CREDENTIAL_OPS.submit({ runStartupMigration(app) }, null, null)
        }

        private fun runStartupMigration(app: Context): Boolean {
            val filesDir = app.filesDir
            val sentinel = File(filesDir, MIGRATION_SENTINEL)
            val ok: Boolean
            if (sentinel.exists()) {
                ok = runLegacyApiKeyMigrationRetry(app, filesDir)
            } else {
                ok = runFullMigration(app, filesDir)
            }
            refreshSwitchCache(filesDir)
            return ok
        }

        // Runs when the startup migration completes: the caches are
        // overwritten unconditionally, because a component may already have
        // read (and cached) the pre-migration values while the migration was
        // still queued on the credential lane. The backup import calls it
        // too, after applying: the caches may only ever affirm what the
        // disk actually holds (tanda C M15).
        @JvmStatic
        fun refreshSwitchCache(filesDir: File?) {
            if (filesDir == null) return
            sCachedMarkerEnabled = File(filesDir, MarkerStore.PP_ENABLED).exists()
            val value = MarkerFileHelper.readStringFromFile(
                filesDir, MarkerStore.PP_PROVIDER, null
            )
            sCachedProviderId = if (value == null || value.isEmpty()) "custom" else value
        }

        private fun runFullMigration(app: Context, filesDir: File): Boolean {
            val sentinel = File(filesDir, MIGRATION_SENTINEL)
            val lockFile = File(filesDir, MIGRATION_SENTINEL + ".lock")
            var migratedThisCall = false
            var lock: FileLock? = null
            try {
                FileOutputStream(lockFile, true).use { fos ->
                    val channel = fos.channel
                    lock = channel.tryLock()
                    if (lock == null) return true
                    if (sentinel.exists()) return true
                    migratedThisCall = migrateLegacySettings(app, filesDir, sentinel)
                }
            } catch (e: OverlappingFileLockException) {
                Log.d(TAG, "Migration lock held by sibling thread")
            } catch (e: IOException) {
                Log.e(TAG, "Failed during migration", e)
            } finally {
                val held = lock
                if (held != null && held.isValid) {
                    try {
                        held.release()
                    } catch (ignored: IOException) {
                    }
                }
                if (migratedThisCall) lockFile.delete()
            }
            return true
        }

        private fun migrateLegacySettings(
            app: Context,
            filesDir: File,
            sentinel: File
        ): Boolean {
            val legacy = legacyPrefs(app)
            migrateEnabledMarker(legacy, filesDir)
            migrateLegacyString(
                legacy, filesDir, LEGACY_KEY_PROVIDER, MarkerStore.PP_PROVIDER, "custom"
            )
            migrateLegacyString(
                legacy, filesDir, LEGACY_KEY_API_URL, MarkerStore.PP_API_URL, DEFAULT_API_URL
            )
            migrateLegacyString(
                legacy, filesDir, LEGACY_KEY_MODEL_NAME, MarkerStore.PP_MODEL, DEFAULT_MODEL
            )
            if (legacy.contains(LEGACY_KEY_SYSTEM_PROMPT)) {
                val prompt = legacy.getString(LEGACY_KEY_SYSTEM_PROMPT, "")
                if (prompt != null && prompt.isNotEmpty()) {
                    writeMarkerIfAbsent(filesDir, MarkerStore.PP_PROMPT, prompt)
                }
            }
            credentialMigration(app, legacy).migrate()
            clearLegacyPrefs(legacy)
            try {
                sentinel.createNewFile()
                return true
            } catch (e: IOException) {
                Log.e(TAG, "Failed to create migration sentinel", e)
                return false
            }
        }

        private fun migrateEnabledMarker(legacy: SharedPreferences, filesDir: File) {
            if (!legacy.contains(LEGACY_KEY_POST_PROCESS_ENABLED)) return
            if (!legacy.getBoolean(LEGACY_KEY_POST_PROCESS_ENABLED, false)) return
            try {
                File(filesDir, MarkerStore.PP_ENABLED).createNewFile()
            } catch (e: IOException) {
                Log.e(TAG, "Failed to create pp_enabled marker during migration", e)
            }
        }

        private fun clearLegacyPrefs(legacy: SharedPreferences) {
            try {
                val editor = legacy.edit()
                for (key in arrayOf(
                    LEGACY_KEY_POST_PROCESS_ENABLED, LEGACY_KEY_PROVIDER, LEGACY_KEY_API_URL,
                    LEGACY_KEY_MODEL_NAME, LEGACY_KEY_SYSTEM_PROMPT
                )) {
                    editor.remove(key)
                }
                if (!editor.commit()) {
                    Log.e(TAG, "Legacy settings could not be cleared from SharedPreferences")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to clear legacy SharedPreferences", e)
            }
        }

        private fun runLegacyApiKeyMigrationRetry(app: Context, filesDir: File): Boolean {
            val lockFile = File(filesDir, CredentialMigration.SENTINEL_NAME + ".lock")
            try {
                FileOutputStream(lockFile, true).use { fos ->
                    val lock = fos.channel.tryLock()
                    if (lock == null) return true
                    try {
                        credentialMigration(app, legacyPrefs(app)).migrate()
                    } finally {
                        try {
                            lock.release()
                        } catch (ignored: IOException) {
                        }
                    }
                }
            } catch (e: OverlappingFileLockException) {
                Log.w(TAG, "Legacy API key migration deferred")
            } catch (e: IOException) {
                Log.w(TAG, "Legacy API key migration deferred")
            }
            return true
        }

        private fun legacyPrefs(app: Context): SharedPreferences {
            return app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        }

        private fun credentialMigration(
            app: Context,
            legacy: SharedPreferences
        ): CredentialMigration {
            return CredentialMigration(
                secureStore(app.filesDir),
                AndroidLegacySources(app, legacy),
                app.filesDir,
                DIAGNOSTICS
            )
        }

        private fun secureStore(filesDir: File): SecureCredentialStore {
            return SecureCredentialStore(filesDir, AndroidCredentialKeyProvider())
        }

        private fun cloudAsrStore(filesDir: File): SecureCredentialStore {
            return SecureCredentialStore(
                filesDir, AndroidCredentialKeyProvider(),
                MarkerStore.CLOUD_ASR_API_KEY_ENC
            )
        }

        private fun writeMarkerIfAbsent(filesDir: File?, fileName: String, value: String?) {
            MarkerFileHelper.writeStringIfAbsentToFile(filesDir, fileName, value)
        }

        private fun migrateLegacyString(
            legacy: SharedPreferences,
            filesDir: File,
            key: String,
            fileName: String,
            fallback: String?
        ) {
            if (legacy.contains(key)) {
                writeMarkerIfAbsent(filesDir, fileName, legacy.getString(key, fallback))
            }
        }
    }
}
