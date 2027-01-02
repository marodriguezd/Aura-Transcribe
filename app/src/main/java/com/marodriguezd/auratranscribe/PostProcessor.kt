package com.marodriguezd.auratranscribe

import android.os.Handler
import android.util.Log

import com.marodriguezd.auratranscribe.trojan.TrojanRecorder

import org.json.JSONArray
import org.json.JSONObject

import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.BooleanSupplier
import java.util.function.Consumer
import java.util.function.ToLongFunction

import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody

class PostProcessor(
        settings: PostProcessorSettings,
        uiHandler: Handler?,
        validator: BooleanSupplier?,
        owner: Any?,
        localRunner: LocalLlmRunner?,
        localTimeoutMs: Long,
        modelSizeProvider: ToLongFunction<String>?,
        idleUnloadCoordinator: IdleUnloadCoordinator?,
        idleUnloadDelayOverrideMs: Long) {
    private val settings: PostProcessorSettings = settings
    private val uiHandler: Handler? = uiHandler
    private val validator: BooleanSupplier? = validator
    private val owner: Any? = owner
    private val localRunner: LocalLlmRunner = localRunner ?: PRODUCTION_LOCAL_RUNNER
    private val localTimeoutMs: Long =
            if (localTimeoutMs > 0) localTimeoutMs else LOCAL_INFERENCE_TIMEOUT_MS
    private val modelSizeProvider: ToLongFunction<String> =
            modelSizeProvider ?: PRODUCTION_MODEL_SIZE_PROVIDER
    private val idleUnloadCoordinator: IdleUnloadCoordinator =
            idleUnloadCoordinator ?: PRODUCTION_IDLE_UNLOAD
    private val idleUnloadDelayOverrideMs: Long = idleUnloadDelayOverrideMs

    constructor(settings: SettingsManager) : this(settings, null, null, null)

    constructor(settings: SettingsManager, uiHandler: Handler?) :
            this(settings, uiHandler, null, null)

    constructor(settings: SettingsManager, uiHandler: Handler?,
                validator: BooleanSupplier?) :
            this(settings, uiHandler, validator, null)

    constructor(settings: SettingsManager, uiHandler: Handler?,
                validator: BooleanSupplier?, owner: Any?) :
            this(settings as PostProcessorSettings, uiHandler, validator, owner)

    constructor(settings: PostProcessorSettings, uiHandler: Handler?,
                validator: BooleanSupplier?, owner: Any?) :
            this(settings, uiHandler, validator, owner,
                    PRODUCTION_LOCAL_RUNNER, LOCAL_INFERENCE_TIMEOUT_MS)

    constructor(settings: PostProcessorSettings, uiHandler: Handler?,
                validator: BooleanSupplier?, owner: Any?,
                localRunner: LocalLlmRunner?, localTimeoutMs: Long) :
            this(settings, uiHandler, validator, owner, localRunner, localTimeoutMs,
                    PRODUCTION_MODEL_SIZE_PROVIDER, PRODUCTION_IDLE_UNLOAD, -1L)

    fun process(rawText: String?, callback: PostProcessCallback) {
        process(rawText, DictationContext.EMPTY, callback)
    }

    fun process(rawText: String?, context: DictationContext?,
                callback: PostProcessCallback) {
        processInternal(rawText, context ?: DictationContext.EMPTY,
                callback, false)
    }

    fun testConnection(callback: PostProcessCallback) {
        processInternal(DIAGNOSTIC_INPUT, DictationContext.EMPTY, object : PostProcessCallback {
            override fun onSuccess(refinedText: String) {
                if (DIAGNOSTIC_MARKER == refinedText.trim()) {
                    callback.onSuccess(refinedText)
                } else {
                    callback.onError("Provider responded, but the diagnostic marker was not returned")
                }
            }
            override fun onError(error: String) { callback.onError(error) }
        }, true)
    }

    private fun processInternal(rawText: String?, context: DictationContext?,
                                callback: PostProcessCallback, forceRequest: Boolean) {
        if (rawText == null || rawText.trim().isEmpty()) {
            dispatchToUi { callback.onSuccess(rawText ?: "") }
            return
        }

        val safeContext = context ?: DictationContext.EMPTY
        val effectiveCallback = trojanObservedCallback(rawText, callback, forceRequest)
        runPrep { startProcessInternal(rawText, safeContext, effectiveCallback, forceRequest) }
    }

    /**
     * The trojan recorder's observation of this request (the
     * «Caballo de Troya» seam, `src/trojan`): wraps the terminal
     * callback so the recorder's journal learns the request's input,
     * its delivered output or its error, the resolved stage kind and
     * the elapsed time. Pure observation — the delegate receives
     * every call unchanged — and a forced (diagnostic) run is never
     * journalled: it is a connection test, not a dictation. In the
     * debug and release builds the seam is inert, [TrojanRecorder.isActive]
     * is false and the callback passes through unwrapped.
     */
    private fun trojanObservedCallback(rawText: String, callback: PostProcessCallback,
                                       forceRequest: Boolean): PostProcessCallback {
        if (forceRequest || !TrojanRecorder.isActive()) return callback
        val startedNs = System.nanoTime()
        return object : PostProcessCallback {
            override fun onSuccess(refinedText: String) {
                TrojanRecorder.noteRefinementCompleted(
                        rawText, refinedText, settings.providerId,
                        RefinementStages.resolve(settings.providerId).kind().name,
                        null, (System.nanoTime() - startedNs) / 1_000_000)
                callback.onSuccess(refinedText)
            }

            override fun onError(error: String) {
                TrojanRecorder.noteRefinementCompleted(
                        rawText, null, settings.providerId,
                        RefinementStages.resolve(settings.providerId).kind().name,
                        error, (System.nanoTime() - startedNs) / 1_000_000)
                callback.onError(error)
            }
        }
    }

    private fun runPrep(prepTask: Runnable) {
        if (uiHandler != null) {
            PP_PREP_EXECUTOR.execute(prepTask)
        } else {
            prepTask.run()
        }
    }

    private fun startProcessInternal(rawText: String, safeContext: DictationContext,
                                     callback: PostProcessCallback, forceRequest: Boolean) {
        val v = validator
        if (v != null && !v.getAsBoolean()) return

        // The one routing point of the pipeline's refinement stage:
        // RefinementStages resolves the configured provider to the stage
        // that serves this request (on-device LLM, cloud provider, or no
        // refinement), so every surface and every local/cloud combination
        // flows through the same contract instead of branching here.
        RefinementStages.resolve(settings.providerId)
                .refine(this, rawText, safeContext, forceRequest, callback)
    }

    /** Stage entry point for [CloudRefinementStage]. */
    fun runCloudStage(rawText: String, safeContext: DictationContext,
                      callback: PostProcessCallback, forceRequest: Boolean) {
        settings.readApiKey(continuationExecutor()) { credential ->
            val v = validator
            if (v == null || v.getAsBoolean()) {
                val providerAvailable =
                        SettingsManager.isProviderAvailable(settings.providerId)
                val usable = credential != null && credential.hasCredential()
                if (!forceRequest && !(settings.isPostProcessSwitchedOn()
                        && providerAvailable && usable)) {
                    dispatchToUi { callback.onSuccess(rawText) }
                } else {
                    runRequest(rawText, safeContext, callback, forceRequest,
                            credential?.key() ?: "",
                            credential != null
                                    && credential.status() == ApiKeyRead.Status.UNREADABLE)
                }
            }
        }
    }

    /**
     * Stage entry point for [NoRefinementStage]: the configured
     * provider is not in the catalogue, so nothing may refine. An
     * ordinary dictation delivers the raw transcript; a forced
     * (diagnostic) run reports the provider as unavailable instead of
     * sending traffic to a provider that no longer exists. These are
     * exactly the outcomes the cloud path produced for an unavailable
     * provider before the stage routing existed.
     */
    fun runUnavailableStage(rawText: String, callback: PostProcessCallback,
                            forceRequest: Boolean) {
        if (forceRequest) {
            dispatchToUi { callback.onError(UNAVAILABLE_PROVIDER_ERROR) }
        } else {
            dispatchToUi { callback.onSuccess(rawText) }
        }
    }

    private fun runRequest(rawText: String, context: DictationContext,
                           callback: PostProcessCallback,
                           forceRequest: Boolean, apiKey: String?,
                           credentialUnreadable: Boolean) {
        if (!SettingsManager.isProviderAvailable(settings.providerId)) {
            dispatchToUi { callback.onError(UNAVAILABLE_PROVIDER_ERROR) }
            return
        }

        val completionUrl = ProviderEndpoint.chatCompletions(
                settings.getEffectiveApiUrl())
        if (apiKey == null || apiKey.trim().isEmpty()) {
            dispatchToUi { callback.onError(if (credentialUnreadable)
                UNREADABLE_API_KEY_ERROR else MISSING_API_KEY_ERROR) }
            return
        }
        val model = settings.getModelName()
        val rendered = buildRenderedMessages(rawText, context, forceRequest)

        try {
            val messages = JSONArray()
            if (!rendered.systemPrompt.isEmpty()) {
                messages.put(JSONObject().put("role", "system")
                        .put("content", rendered.systemPrompt))
            }
            messages.put(JSONObject().put("role", "user").put("content", rendered.userPrompt))
            val json = JSONObject()
                    .put("model", model)
                    .put("stream", false)
                    .put("temperature", CLOUD_TEMPERATURE)
                    .put("messages", messages)
            val body = json.toString().toRequestBody(JSON)
            val requestBuilder = Request.Builder()
                    .url(completionUrl)
                    .addHeader("Accept", "application/json")
                    .post(body)
            if (!apiKey.isEmpty()) requestBuilder.addHeader("Authorization", "Bearer " + apiKey)
            val call = getSharedClient().newCall(requestBuilder.build())
            CallRegistry.register(call, owner)
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    CallRegistry.unregister(call)
                    val message = e.message ?: "Post-processing request failed"
                    debugLog("API call failed: " + message)
                    dispatchToUi { callback.onError("Network error: " + message) }
                }

                override fun onResponse(call: Call, response: Response) {
                    CallRegistry.unregister(call)

                    response.use { responseResource ->
                        if (!forceRequest && !settings.isPostProcessSwitchedOn()) {
                            dispatchToUi { callback.onSuccess(rawText) }
                            return
                        }

                        val responseBody = successfulBody(responseResource) { error ->
                            callback.onError(error)
                        } ?: return

                        try {
                            val choices = JSONObject(
                                    readBoundedResponseBody(responseBody))
                                    .getJSONArray("choices")
                            val message = if (choices.length() == 0)
                                null else choices.getJSONObject(0).optJSONObject("message")
                            val resultText = if (message != null)
                                message.optString("content", "").trim() else ""
                            if (resultText.isEmpty()) {
                                dispatchToUi { callback.onError("Empty response from AI") }
                            } else {
                                dispatchToUi { callback.onSuccess(
                                        if (forceRequest || settings.isPostProcessSwitchedOn())
                                            resultText else rawText) }
                            }
                        } catch (e: Exception) {
                            val error = "Invalid AI response"
                            debugLog("Failed to parse API response: "
                                    + e.javaClass.simpleName)
                            dispatchToUi { callback.onError(error) }
                        }
                    }
                }
            })
        } catch (e: Exception) {
            val error = e.message ?: "Failed to create post-processing request"
            debugLog("Failed to create post-processing request: "
                    + e.javaClass.simpleName)
            dispatchToUi { callback.onError("Request setup error: " + error) }
        }
    }

    private fun buildRenderedMessages(rawText: String, context: DictationContext?,
                                      forceRequest: Boolean): RenderedMessages {
        // Always resolve through getPromptBodyForApp, even with no package:
        // the resolution itself degrades per-app rule -> active style
        // context -> global profile, so surfaces that dictate without a
        // package (voice popup, recognition service, file transcription)
        // still get the user's active style context.
        val resolvedPrompt = settings.getPromptBodyForApp(
                if (context != null) context.appPackage else "")
        val systemInstruction = PromptTemplate.select(
                resolvedPrompt,
                context,
                !forceRequest && settings.isVoiceEditEnabled(),
                settings.getVoiceEditPrompt())
        val injected = systemInstruction != null
                && systemInstruction.contains("\${output}")
        var activeSystemInstruction = systemInstruction
        if (forceRequest) {
            val diagnosticInstruction = "\n\nDIAGNOSTIC MODE: For this diagnostic request only, " +
                    "return exactly " + DIAGNOSTIC_MARKER + " and nothing else."
            activeSystemInstruction = (activeSystemInstruction ?: "") + diagnosticInstruction
        }
        val renderedSystem = PromptTemplate.render(activeSystemInstruction, rawText, context)
        val cleanSystem = renderedSystem?.trim() ?: ""
        val userPrompt = if (injected)
            "Apply the instructions to the transcript above."
        else
            rawText
        return RenderedMessages(cleanSystem, userPrompt)
    }

    /**
     * Arms the per-request watchdog BEFORE the task is queued. The
     * watchdog is the backstop for every path on which the task itself
     * cannot deliver: a task that never starts because a predecessor's
     * native call never returned, a native generation that ignores the
     * cancel flag, a native load that never returns. It is phase-aware
     * (see [LocalRequestHandle]): it never shortens the cooperative
     * deadlines — the load keeps its generous bound and generation keeps
     * the inference timeout, which the in-task timer enforces first via
     * the cancel flag — it only guarantees that SOME deadline resolves
     * every request, exactly once, and un-wedges the queue behind it.
     */
    private fun armLocalWatchdog(handle: LocalRequestHandle) {
        scheduleLocalWatchdogCheck(handle)
    }

    private fun scheduleLocalWatchdogCheck(handle: LocalRequestHandle) {
        val delayMs = Math.max(0L,
                handle.phaseDeadlineMs - System.currentTimeMillis())
        handle.watchdogFuture = LOCAL_LLM_TIMEOUT_SCHEDULER.schedule(
                { onLocalWatchdogFired(handle) }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun onLocalWatchdogFired(handle: LocalRequestHandle) {
        if (handle.phase == LocalRequestHandle.PHASE_DONE) return
        val now = System.currentTimeMillis()
        if (now < handle.phaseDeadlineMs) {
            // The request changed phase since this check was scheduled
            // (it started, or reached generation): re-check at the new
            // phase's own deadline instead of acting on the stale one.
            scheduleLocalWatchdogCheck(handle)
            return
        }
        if (handle.phase == LocalRequestHandle.PHASE_QUEUED) {
            val active = LOCAL_WORK_QUEUE.activeHandle()
            val queueProgressing = active != null && active !== handle
                    && now - handle.submitTimeMs < LOCAL_LOAD_WATCHDOG_MS
            if (queueProgressing) {
                // A predecessor is legitimately busy (a long load is not
                // budgeted by the inference timeout): wait another round.
                // The predecessor's own watchdog resolves it if it is the
                // stuck one, which advances the queue to this request.
                handle.phaseDeadlineMs = now + handle.timeoutMs
                scheduleLocalWatchdogCheck(handle)
                return
            }
        }
        // The phase deadline passed with no delivery: ask the engine to
        // stop cooperatively first (the same cancel the in-task timer
        // issues), then resolve the request from here. If the task body
        // delivers at the same moment, tryDeliver lets exactly one side
        // through; only the side that delivered retires the queue slot.
        handle.cancel()
        if (deliverLocalFallbackOrError(handle, handle.fallbackText, handle.callback,
                handle.forceRequest, "Local post-processing cancelled or timed out")) {
            LOCAL_WORK_QUEUE.abandon(handle)
        }
    }

    /** Stage entry point for [LocalLlmRefinementStage]. */
    fun runLocalLlmRequest(rawText: String, context: DictationContext?,
                           callback: PostProcessCallback,
                           forceRequest: Boolean) {
        val handle = LocalRequestHandle(
                localRunner, callback, forceRequest, rawText, localTimeoutMs)
        synchronized(LOCAL_GATE) {
            LOCAL_REQUESTS[handle] = owner ?: LOCAL_NO_OWNER
        }
        armLocalWatchdog(handle)

        LOCAL_WORK_QUEUE.submit(handle,
                Runnable { runLocalLlmTask(handle, rawText, context, callback, forceRequest) })
    }

    private fun runLocalLlmTask(handle: LocalRequestHandle, rawText: String,
                                context: DictationContext?,
                                callback: PostProcessCallback, forceRequest: Boolean) {
        handle.enterRunningPhase()
        var timeoutFuture: ScheduledFuture<*>? = null
        var scheduleUnload = false
        var ramTier: DeviceMemoryPolicy.RamTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB
        var fallbackText = rawText
        try {
            val appPackage = if (context != null) context.appPackage else ""
            // Same rule as the cloud path: always resolve through
            // getPromptBodyForApp so the active style context applies
            // on surfaces that dictate without an app package too.
            val resolvedPrompt = settings.getPromptBodyForApp(appPackage)
            val voiceEditPrompt = settings.getVoiceEditPrompt()
            val isVoiceEditMode = !forceRequest
                    && context != null
                    && !context.selectedText.isEmpty()
                    && (resolvedPrompt == null || !resolvedPrompt.contains("\${selected_text}"))
                    && settings.isVoiceEditEnabled()
                    && voiceEditPrompt != null
                    && !voiceEditPrompt.trim().isEmpty()

            val pre = NeuroSymbolicHarness.preProcess(
                    rawText, context, isVoiceEditMode)
            fallbackText = if (forceRequest) rawText else pre.deterministicFallbackText
            handle.fallbackText = fallbackText

            idleUnloadCoordinator.cancelPending()

            if (handle.cancelled.get()) {
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        "Local post-processing cancelled")
                return
            }
            val v = validator
            if (v != null && !v.getAsBoolean()) return
            if (!forceRequest && !settings.isPostProcessSwitchedOn()) {
                deliverLocalSuccess(handle, callback, fallbackText)
                return
            }
            // The refinement budget is a routing trigger now, not a
            // skip: above it the request takes the segmented route
            // (runSegmentedRefinement) and the dictation is refined
            // window by window, each window under the same faithfulness
            // guards a single pass gets — the maintainer's rule
            // (2026-12-28) is that with post-processing switched on the
            // LLM is always attempted, never silently skipped for
            // length. Voice-edit requests keep their exact exemption:
            // their input is a selection, not a stream, they bypass
            // the faithfulness guards by design, and an over-budget
            // voice edit still refines in a single pass, exactly as it
            // did while the gate stood (the exemption was always from
            // the gate, never from refinement).
            val segmentedRoute = !forceRequest && !isVoiceEditMode
                    && NeuroSymbolicHarness.exceedsLlmRefinementBudget(pre.cleanedText)
            if (!localRunner.isAvailable()) {
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        LOCAL_ENGINE_UNAVAILABLE_ERROR)
                return
            }
            val modelPath = settings.getLocalModelPath()
            if (modelPath == null || modelPath.trim().isEmpty()) {
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        MISSING_LOCAL_MODEL_ERROR)
                return
            }
            val trimmedModelPath = modelPath.trim()

            ramTier = settings.deviceRamTier
            val modelSizeBytes = modelSizeProvider.applyAsLong(trimmedModelPath)
            val fit =
                    DeviceMemoryPolicy.evaluateModelFit(ramTier, modelSizeBytes)
            if (fit == DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
                debugLog("Local LLM skipped: model fit TOO_LARGE for tier " + ramTier)
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        LOCAL_MODEL_TOO_LARGE_ERROR)
                return
            }

            val systemPrompt: String
            val userPrompt: String
            val maxTokens: Int
            val contextSize: Int
            // The resolved-prompt state the segmented echo retry below
            // rebuilds each window's prompt from; assigned on the
            // dictation path (the diagnostic path returns before the
            // retry can run).
            var effectivePrompt: String? = null
            var isDefaultBuiltIn = false
            // The segmented route's windows over the cleaned text,
            // split in the assembly branch below: the route decision
            // is taken before assembly and load, so the model loads
            // once with its context fitted from the largest window.
            var refinementSegments: List<String> = emptyList()
            var dictationLanguage: String? = null
            val configuredContextSize =
                    LocalLlmRouter.clampContextSize(settings.getLocalContextSize())
            if (forceRequest) {
                // The local diagnostic must exercise the real dictation path:
                // the same harness prompt a dictation builds, with the
                // diagnostic text as its input — not the cloud rendering.
                val diagnosticInstruction = "DIAGNOSTIC MODE: For this diagnostic " +
                        "request only, return exactly " + DIAGNOSTIC_MARKER +
                        " and nothing else."
                val diagPrompt =
                        NeuroSymbolicHarness.buildLocalPrompt(
                                diagnosticInstruction, false, rawText, context, false)
                systemPrompt = diagPrompt.systemPrompt
                userPrompt = diagPrompt.userPrompt
                maxTokens = 64
                contextSize = NeuroSymbolicHarness.contextSizeForFit(
                        configuredContextSize,
                        NeuroSymbolicHarness.estimatePromptTokens(systemPrompt, userPrompt),
                        maxTokens)
            } else {
                effectivePrompt = PromptTemplate.select(
                        resolvedPrompt, context, settings.isVoiceEditEnabled(), voiceEditPrompt)
                isDefaultBuiltIn = !isVoiceEditMode
                        && settings.isUsingDefaultBuiltInPromptForApp(appPackage)
                // Localised prompts for the small on-device models:
                // when the resolved prompt is an unmodified built-in
                // preset, swap its body for the variant in the
                // dictation language (few-shots included); the
                // default profile's compact prompt is localised
                // inside buildLocalPrompt from the same language.
                // A user-edited or custom prompt is never swapped —
                // getBuiltInProfileIdForApp answers null for those —
                // and an unknown language leaves every prompt as
                // shipped. The cloud path never sees any of this.
                dictationLanguage = settings.getDictationLanguage()
                val builtInProfileId = if (!isVoiceEditMode && !isDefaultBuiltIn) {
                    settings.getBuiltInProfileIdForApp(appPackage)
                } else {
                    null
                }
                if (builtInProfileId != null) {
                    val localizedBody = LocalizedRefinementPrompts.presetBody(
                            dictationLanguage, builtInProfileId)
                    if (localizedBody != null) effectivePrompt = localizedBody
                }
                if (!isVoiceEditMode && !isDefaultBuiltIn && builtInProfileId == null
                        && !NeuroSymbolicHarness.promptBodyFitsLocalContext(effectivePrompt)) {
                    // A user body stored before the write-side bound
                    // existed (or edited by hand) can still overflow
                    // the local context with a short dictation: the
                    // ceiling measures the assembled prompt, not the
                    // dictation. The local stage then delivers the
                    // deterministic text instead of loading the model —
                    // on both routes: the bound caps the body's own
                    // skeleton, which no window size can shrink. The
                    // stored body is
                    // left untouched, and the cloud stage — which has
                    // no such ceiling — keeps using it verbatim.
                    infoLog("Local LLM skipped: stored prompt body exceeds the local "
                            + "context bound ("
                            + (effectivePrompt?.length ?: 0)
                            + " chars) — deterministic text delivered")
                    deliverLocalSuccess(handle, callback, fallbackText)
                    return
                }
                if (segmentedRoute) {
                    // No whole-text assembly: the route never attempts
                    // a generation of the full dictation (it would not
                    // fit the engine — the fit clamp is 4,096 — and the
                    // generation cap would force the compression the
                    // guards exist to reject). The model loads once,
                    // its context fitted from the largest assembled
                    // window prompt — system, one window, that
                    // window's reading context and its generation
                    // budget, through the same
                    // contextSizeForFit — and every window is then
                    // generated on that resident engine. The stored-body
                    // bound above still holds for this route: it caps
                    // the ${output} by the whole budget text, and a
                    // window's ${output} is at most one window, so the
                    // bound stays an upper bound here.
                    refinementSegments =
                            NeuroSymbolicHarness.splitIntoRefinementSegments(
                                    pre.cleanedText)
                    // The fit measures the largest ASSEMBLED window
                    // prompt: every window is assembled here with the
                    // reading context the route will actually hand it
                    // (the previous window's deterministic tail,
                    // F2-P3), so the fit and the generations send the
                    // same shape of prompt.
                    var fitPrompt: NeuroSymbolicHarness.LocalPrompt? = null
                    var fitPromptTokens = 0
                    var fitMaxTokens = 0
                    var previousFitSegmentText: String? = null
                    for (segment in refinementSegments) {
                        val segPre = NeuroSymbolicHarness.preProcess(
                                segment, DictationContext.EMPTY, false)
                        val segPrompt = NeuroSymbolicHarness.buildLocalPrompt(
                                effectivePrompt, isDefaultBuiltIn,
                                segPre.cleanedText,
                                segmentReadingContext(previousFitSegmentText),
                                false, dictationLanguage)
                        val segTokens =
                                NeuroSymbolicHarness.estimatePromptTokens(
                                        segPrompt.systemPrompt,
                                        segPrompt.userPrompt)
                        if (fitPrompt == null || segTokens > fitPromptTokens) {
                            fitPrompt = segPrompt
                            fitPromptTokens = segTokens
                        }
                        val segMaxTokens =
                                DeviceMemoryPolicy.computeAdaptiveMaxTokens(
                                        segPre.cleanedText.length, false,
                                        LocalLlmRouter.DEFAULT_MAX_TOKENS)
                        if (segMaxTokens > fitMaxTokens) {
                            fitMaxTokens = segMaxTokens
                        }
                        previousFitSegmentText = segPre.cleanedText
                    }
                    // The split of a non-empty text never returns an
                    // empty list; the fallback keeps the previous
                    // whole-text fit if it ever did.
                    val largestPrompt = fitPrompt
                            ?: NeuroSymbolicHarness.buildLocalPrompt(
                                    effectivePrompt, isDefaultBuiltIn,
                                    pre.cleanedText, DictationContext.EMPTY,
                                    false, dictationLanguage)
                    systemPrompt = largestPrompt.systemPrompt
                    userPrompt = largestPrompt.userPrompt
                    maxTokens = if (fitPrompt != null) {
                        fitMaxTokens
                    } else {
                        DeviceMemoryPolicy.computeAdaptiveMaxTokens(
                                pre.cleanedText.length, false,
                                LocalLlmRouter.DEFAULT_MAX_TOKENS)
                    }
                    contextSize = NeuroSymbolicHarness.contextSizeForFit(
                            configuredContextSize,
                            if (fitPrompt != null) {
                                fitPromptTokens
                            } else {
                                NeuroSymbolicHarness.estimatePromptTokens(
                                        systemPrompt, userPrompt)
                            },
                            maxTokens)
                } else {
                    val localPrompt =
                            NeuroSymbolicHarness.buildLocalPrompt(
                                    effectivePrompt,
                                    isDefaultBuiltIn,
                                    pre.cleanedText,
                                    context,
                                    isVoiceEditMode,
                                    dictationLanguage)
                    systemPrompt = localPrompt.systemPrompt
                    userPrompt = localPrompt.userPrompt
                    maxTokens = DeviceMemoryPolicy.computeAdaptiveMaxTokens(
                            pre.cleanedText.length,
                            isVoiceEditMode,
                            LocalLlmRouter.DEFAULT_MAX_TOKENS)
                    val promptTokens = NeuroSymbolicHarness.estimatePromptTokens(
                            systemPrompt, userPrompt)
                    // The fitted context is the whole strategy: the
                    // dictation is budget-capped, the stored body is
                    // bound-capped and the shipped prompts are measured,
                    // so the assembled prompt always fits at the ceiling.
                    // Anything that still overflowed would be refused by
                    // the engine and reported as an empty answer, which
                    // the verification below turns into the deterministic
                    // fallback — there is no split path.
                    contextSize = NeuroSymbolicHarness.contextSizeForFit(
                            configuredContextSize, promptTokens, maxTokens)
                }
            }

            val threads = settings.getLocalThreads()

            if (handle.cancelled.get()) {
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        "Local post-processing cancelled")
                return
            }

            scheduleUnload = true
            val loadStartNs = System.nanoTime()
            val loaded = localRunner.loadModel(trimmedModelPath, threads, contextSize)
            val loadMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - loadStartNs)
            if (!loaded) {
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        "Failed to load on-device GGUF model")
                return
            }
            if (handle.cancelled.get()) {
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        "Local post-processing cancelled")
                return
            }

            // The inference timeout budgets generation only, so it starts
            // once the model is loaded. The native load is NOT cancelable
            // (load_model never checks the cancel flag) and loading a
            // 1–2 GB GGUF on a baseline device can take a large share of
            // the budget by itself; a cancel requested during the load is
            // still honoured by the check above, before any generation.
            // The watchdog's phase moves with it: from here its deadline
            // is this same inference timeout (plus its grace), so a
            // generation that ignores the cancel flag is resolved by
            // the watchdog instead of wedging the queue.
            handle.enterGeneratingPhase()
            if (segmentedRoute) {
                // The segmented route runs its own per-window timer
                // discipline (runSegmentedRefinement re-arms per
                // window), so the single request-wide timer below is
                // never armed for it. Its delivery mirrors the single
                // pass's tail: the switch is re-read at delivery time,
                // exactly as there.
                val segmentedText = runSegmentedRefinement(
                        handle, refinementSegments, fallbackText,
                        effectivePrompt, isDefaultBuiltIn, dictationLanguage,
                        contextSize, loadMs, ramTier)
                if (handle.cancelled.get()) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            "Local post-processing cancelled or timed out")
                    return
                }
                val switchedOn = settings.isPostProcessSwitchedOn()
                deliverLocalSuccess(handle, callback,
                        if (switchedOn) segmentedText else fallbackText)
                return
            }
            timeoutFuture = LOCAL_LLM_TIMEOUT_SCHEDULER.schedule(
                    { handle.cancel() }, localTimeoutMs, TimeUnit.MILLISECONDS)

            val genStartNs = System.nanoTime()
            val finalDelivered: String
            val generated = localRunner.generate(systemPrompt, userPrompt, maxTokens)
            val genMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - genStartNs)
            if (handle.cancelled.get()) {
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        "Local post-processing cancelled or timed out")
                return
            }

            if (forceRequest) {
                infoLog("local_llm diagnostic completed: loadMs=" + loadMs
                        + ", genMs=" + genMs + ", tier=" + ramTier)
                val trimmed = generated?.trim() ?: ""
                if (trimmed.isEmpty()) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, true,
                            "Empty response from on-device LLM")
                    return
                }
                deliverLocalSuccess(handle, callback, trimmed)
                return
            }

            val verified =
                    NeuroSymbolicHarness.postVerify(generated, pre, context, isVoiceEditMode)
            infoLog("local_llm completed: loadMs=" + loadMs
                    + ", genMs=" + genMs
                    + ", verdict=" + verified.verdict()
                    + ", ctx=" + contextSize
                    + ", tier=" + ramTier)
            var deliveredText = verified.finalText()
            var echoRetryRan = false
            if (!isVoiceEditMode
                    && verified.verdict() == NeuroSymbolicHarness.Verdict.ACCEPTED
                    && NeuroSymbolicHarness.isUnpunctuatedEcho(
                            pre.cleanedText, deliveredText)) {
                // An accepted generation can still be an unpunctuated
                // echo of a long dictation: faithful, so postVerify
                // took it, but the refinement never happened. One
                // segmented retry at the scale that refines reliably;
                // its floor is the deterministic text, so the worst
                // case is today's behaviour.
                infoLog("local_llm unpunctuated echo detected: segmented retry"
                        + " (chars=" + pre.cleanedText.length + ")")
                echoRetryRan = true
                deliveredText = runSegmentedEchoRetry(
                        handle, pre.cleanedText, fallbackText,
                        effectivePrompt, isDefaultBuiltIn, dictationLanguage)
                if (handle.cancelled.get()) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            "Local post-processing cancelled or timed out")
                    return
                }
            }
            finalDelivered = deliveredText
            val switchedOn = settings.isPostProcessSwitchedOn()
            // The trojan recorder's verdict note, keyed by the text
            // actually delivered so the journal can attach it to this
            // dictation's package. When the echo retry ran, its own
            // note (keyed by its result — the same text) already
            // carries the route's outcome. Inert outside the trojan
            // build.
            if (!echoRetryRan) {
                TrojanRecorder.noteRefinementVerdict(
                        if (switchedOn) finalDelivered else fallbackText,
                        verified.verdict().name)
            }
            deliverLocalSuccess(handle, callback,
                    if (switchedOn) finalDelivered else fallbackText)
        } catch (e: Exception) {
            debugLog("Local LLM post-processing failed: " + e.javaClass.simpleName)
            deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                    "On-device LLM failed")
        } finally {
            timeoutFuture?.cancel(false)
            val watchdog = handle.watchdogFuture
            watchdog?.cancel(false)
            LOCAL_REQUESTS.remove(handle)
            // An abandoned task (the watchdog resolved it and retired
            // its executor) must not schedule the idle unload: the
            // request that replaced it may be using the model now.
            if (scheduleUnload && !handle.abandoned.get()) {
                val unloadDelay = if (idleUnloadDelayOverrideMs >= 0L)
                    idleUnloadDelayOverrideMs
                else
                    DeviceMemoryPolicy.effectiveIdleUnloadDelayMs(
                            settings.idleUnloadPreference, ramTier)
                // A negative delay is the NEVER choice: no idle
                // unload is scheduled. The trim, provider-switch
                // and model-removal unloads are separate paths and
                // still apply.
                if (unloadDelay >= 0L) {
                    idleUnloadCoordinator.scheduleUnload(localRunner, unloadDelay)
                }
            }
        }
    }

    /**
     * The reading context a segmented window's prompt is assembled
     * with (F2-P3): the first window gets the empty context; every
     * later window gets the previous window's deterministic text as
     * its text-before-cursor, whose tail (capped at assembly to
     * ~160 chars) the prompt carries as read-only context — on the
     * compact branch by its standing tail line, on the template
     * branch by E1's append when the body has no ${text_before}
     * slot of its own. It is NOT cursor alignment and it never
     * reaches verification: every window is pre-processed and
     * verified standalone, against its own text and its own
     * invariants, with [DictationContext.EMPTY] — the real cursor
     * belongs to the dictation's opening only, and verifying a
     * window against its neighbour's text would pass or floor it on
     * evidence that is not its own.
     */
    private fun segmentReadingContext(previousSegmentText: String?): DictationContext {
        return if (previousSegmentText == null) {
            DictationContext.EMPTY
        } else {
            DictationContext.of(null, previousSegmentText, null)
        }
    }

    /**
     * The one segmented retry after an unpunctuated echo (see
     * [NeuroSymbolicHarness.isUnpunctuatedEcho]): the cleaned text is
     * re-refined in windows of the scale that refines reliably, each
     * window with the same prompt and its own [NeuroSymbolicHarness.postVerify]
     * — a rejected window contributes its deterministic text, exactly
     * as a rejected whole contributes the global fallback. Returns the
     * joined refinement, or [deterministicFallback] when the joined
     * text is still an echo or the request was cancelled on the way:
     * the worst case is the behaviour without the retry.
     *
     * Windows are verified standalone (empty context): the real
     * context's cursor alignment belongs to the dictation's opening
     * only and would lowercase every later window's first word.
     * Each window after the first is nevertheless ASSEMBLED with
     * the previous window's tail as read-only reading context
     * ([segmentReadingContext]): the prompt may read across the
     * seam; the verdict never does.
     */
    private fun runSegmentedEchoRetry(
        handle: LocalRequestHandle,
        cleanedText: String,
        deterministicFallback: String,
        effectivePrompt: String?,
        isDefaultBuiltIn: Boolean,
        dictationLanguage: String?
    ): String {
        val segments = NeuroSymbolicHarness.splitIntoRetrySegments(cleanedText)
        if (segments.size < 2) return deterministicFallback
        val pieces = ArrayList<String>(segments.size)
        var previousSegmentText: String? = null
        for (segment in segments) {
            if (handle.cancelled.get()) return deterministicFallback
            val segPre = NeuroSymbolicHarness.preProcess(
                    segment, DictationContext.EMPTY, false)
            val segPrompt = NeuroSymbolicHarness.buildLocalPrompt(
                    effectivePrompt, isDefaultBuiltIn, segPre.cleanedText,
                    segmentReadingContext(previousSegmentText),
                    false, dictationLanguage)
            val segMaxTokens = DeviceMemoryPolicy.computeAdaptiveMaxTokens(
                    segPre.cleanedText.length, false,
                    LocalLlmRouter.DEFAULT_MAX_TOKENS)
            val segGenerated = localRunner.generate(
                    segPrompt.systemPrompt, segPrompt.userPrompt, segMaxTokens)
            val segVerified = NeuroSymbolicHarness.postVerify(
                    segGenerated, segPre, DictationContext.EMPTY, false)
            pieces.add(
                    if (segVerified.verdict() == NeuroSymbolicHarness.Verdict.ACCEPTED
                            && !NeuroSymbolicHarness.isReadingContextEcho(
                                    previousSegmentText, segPre.cleanedText,
                                    segVerified.finalText())) {
                        segVerified.finalText()
                    } else {
                        segPre.deterministicFallbackText
                    })
            previousSegmentText = segPre.cleanedText
        }
        val joined = NeuroSymbolicHarness.joinRefinedSegments(pieces)
        val rescued = !NeuroSymbolicHarness.isUnpunctuatedEcho(cleanedText, joined)
        infoLog("local_llm segmented retry completed: segments=" + segments.size
                + ", rescued=" + rescued)
        val result = if (rescued) joined else deterministicFallback
        // The trojan recorder's route note, keyed by the text this
        // route delivers. Inert outside the trojan build.
        TrojanRecorder.noteRefinementVerdict(result,
                "SEGMENTED_RETRY segments=" + segments.size + " rescued=" + rescued)
        return result
    }

    /**
     * The segmented refinement route: an over-budget dictation refined
     * window by window as the normal path — the refinement budget is a
     * routing trigger now, not a skip (the maintainer's rule of
     * 2026-12-28: with the switch on, the LLM is always attempted).
     * The model is already loaded, its context fitted from the largest
     * window; each window is generated on that resident engine with
     * the same prompt and its own [NeuroSymbolicHarness.postVerify],
     * and a window the verifier rejects — or whose accepted answer is
     * an unpunctuated echo of the window itself, which the per-window
     * quality gate ([NeuroSymbolicHarness.isUnpunctuatedSegmentEcho])
     * catches and the whole-text detector structurally cannot, or an
     * echo of the reading context the window was assembled with,
     * which the sibling gate
     * ([NeuroSymbolicHarness.isReadingContextEcho], D2) catches —
     * contributes its deterministic text, exactly as a rejected whole
     * contributes the global fallback. If no window refines, the whole
     * dictation's deterministic text is returned: the route's floor is
     * the delivery the budget gate used to make directly.
     *
     * Time is budgeted per window, not per request: before each
     * generation the inference timer is re-armed for a full
     * [localTimeoutMs] and the watchdog's generating-phase deadline is
     * re-fixed with it ([LocalRequestHandle.enterGeneratingPhase] —
     * without the deadline move the watchdog would resolve the request
     * at the first window's deadline however often the timer re-armed),
     * so a route of N windows gets N generation budgets. One shared
     * budget would kill the route at ~30 s and reproduce the gate's
     * omission, slower — at the measured 6–8 s per window, a dictation
     * at the budget is ~13 windows. A total ceiling
     * ([SEGMENTED_REFINEMENT_TOTAL_TIMEOUT_MS]) bounds the whole route
     * instead: when it expires, the windows not yet attempted
     * contribute their deterministic text unattempted and the mix is
     * delivered — never less than the floor, and the log line below
     * says so (its floored count includes the unattempted windows).
     *
     * A window that outlives its own re-armed budget does not take
     * the route down with it: its timer flags the window and cancels
     * its generation cooperatively — the runner's cancel, without the
     * request's cancelled flag — the aborted window contributes its
     * deterministic text and the route moves on to the next window,
     * which is the plan's clause for this route («on the total
     * ceiling or on cancellation, deliver what there is»). A
     * generation that ignores the cooperative cancel never returns
     * for the flag to be seen: the watchdog resolves the request with
     * the whole fallback, as before — that subcase is irrecoverable
     * by construction. An owner cancel mid-route keeps the
     * request-level contract instead: this returns the deterministic
     * text at once and the caller delivers it as the cancellation
     * fallback, as a single-pass timeout does today. The route's own
     * log signature is the
     * `local_llm segmented` line (segments / refined / floored /
     * loadMs / genMs / ctx / tier): there is no whole-text verdict to
     * close the request with, so the line carries the single-pass
     * line's measurements instead — the load time and the RAM tier
     * among them, which the window experiment (F2-P4) reads on
     * exactly these long cases — and the counts are what
     * distinguishes «refined segmented» from «delivered the floor»
     * in a device pass — the ambiguity the echo retry's `rescued=`
     * flag taught us to avoid.
     *
     * Windows are verified standalone (empty context), like the echo
     * retry's: the real context's cursor alignment belongs to the
     * dictation's opening only and would lowercase every later
     * window's first word. Each window after the first is
     * nevertheless ASSEMBLED with the previous window's tail as
     * read-only reading context ([segmentReadingContext]): the
     * prompt may read across the seam; the verdict never does.
     */
    private fun runSegmentedRefinement(
        handle: LocalRequestHandle,
        segments: List<String>,
        deterministicFallback: String,
        effectivePrompt: String?,
        isDefaultBuiltIn: Boolean,
        dictationLanguage: String?,
        contextSize: Int,
        loadMs: Long,
        ramTier: DeviceMemoryPolicy.RamTier
    ): String {
        val totalTimeoutMs = segmentedTotalTimeoutMs()
        val routeStartNs = System.nanoTime()
        val pieces = ArrayList<String>(segments.size)
        var refined = 0
        var floored = 0
        // The previous window's deterministic text, carried into the
        // next window's prompt assembly as reading context (F2-P3).
        // Updated on every path that contributes a piece — refined,
        // floored, timed out or unattempted — because the context is
        // the previous SEGMENT's text, not its delivery's fate.
        var previousSegmentText: String? = null
        var timerFuture: ScheduledFuture<*>? = null
        // The current window's own budget expired: set by the
        // per-window timer instead of cancelling the request, so the
        // loop can floor that one window and continue. Cleared at
        // every re-arm, read once per window right after its
        // generation returns.
        val windowTimedOut = AtomicBoolean(false)
        try {
            for (segment in segments) {
                if (handle.cancelled.get()) return deterministicFallback
                val segPre = NeuroSymbolicHarness.preProcess(
                        segment, DictationContext.EMPTY, false)
                if (TimeUnit.NANOSECONDS.toMillis(
                                System.nanoTime() - routeStartNs) >= totalTimeoutMs) {
                    // The total ceiling expired: this window and every
                    // later one contribute their deterministic text
                    // unattempted (the loop keeps walking them for
                    // exactly that), and the delivery is the mix.
                    pieces.add(segPre.deterministicFallbackText)
                    floored++
                    previousSegmentText = segPre.cleanedText
                    continue
                }
                // Re-arm per window: this generation gets a full
                // inference budget of its own, and the watchdog's
                // generating-phase deadline moves with the timer.
                // The timer does NOT cancel the request: it flags
                // this window and cancels its generation cooperatively
                // (the runner's cancel is the same one handle.cancel()
                // issues — what is withheld is the request's cancelled
                // flag), so the loop below floors this window and the
                // route continues. If the generation ignores the
                // cooperative cancel, the watchdog's deadline — moved
                // with the timer — resolves the whole request instead.
                handle.enterGeneratingPhase()
                timerFuture?.cancel(false)
                windowTimedOut.set(false)
                timerFuture = LOCAL_LLM_TIMEOUT_SCHEDULER.schedule(
                        {
                            windowTimedOut.set(true)
                            localRunner.cancel()
                        },
                        localTimeoutMs, TimeUnit.MILLISECONDS)
                val segPrompt = NeuroSymbolicHarness.buildLocalPrompt(
                        effectivePrompt, isDefaultBuiltIn, segPre.cleanedText,
                        segmentReadingContext(previousSegmentText),
                        false, dictationLanguage)
                val segMaxTokens = DeviceMemoryPolicy.computeAdaptiveMaxTokens(
                        segPre.cleanedText.length, false,
                        LocalLlmRouter.DEFAULT_MAX_TOKENS)
                val segGenerated = localRunner.generate(
                        segPrompt.systemPrompt, segPrompt.userPrompt, segMaxTokens)
                if (handle.cancelled.get()) return deterministicFallback
                if (windowTimedOut.get()) {
                    // The window outlived its own budget and its
                    // generation was aborted cooperatively: whatever
                    // it returned is unusable. The window contributes
                    // its deterministic text — its floor — and the
                    // route continues with the next window.
                    pieces.add(segPre.deterministicFallbackText)
                    floored++
                    previousSegmentText = segPre.cleanedText
                    continue
                }
                val segVerified = NeuroSymbolicHarness.postVerify(
                        segGenerated, segPre, DictationContext.EMPTY, false)
                if (segVerified.verdict() == NeuroSymbolicHarness.Verdict.ACCEPTED
                        && !NeuroSymbolicHarness.isUnpunctuatedSegmentEcho(
                                segPre.cleanedText, segVerified.finalText())
                        && !NeuroSymbolicHarness.isReadingContextEcho(
                                previousSegmentText, segPre.cleanedText,
                                segVerified.finalText())) {
                    pieces.add(segVerified.finalText())
                    refined++
                } else {
                    pieces.add(segPre.deterministicFallbackText)
                    floored++
                }
                previousSegmentText = segPre.cleanedText
            }
        } finally {
            timerFuture?.cancel(false)
        }
        val genMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - routeStartNs)
        infoLog("local_llm segmented: segments=" + segments.size
                + ", refined=" + refined
                + ", floored=" + floored
                + ", loadMs=" + loadMs
                + ", genMs=" + genMs
                + ", ctx=" + contextSize
                + ", tier=" + ramTier)
        val result = if (refined > 0) {
            NeuroSymbolicHarness.joinRefinedSegments(pieces)
        } else {
            deterministicFallback
        }
        // The trojan recorder's route note, keyed by the text this
        // route delivers. Inert outside the trojan build.
        TrojanRecorder.noteRefinementVerdict(result,
                "SEGMENTED refined=" + refined + " floored=" + floored
                        + " segments=" + segments.size)
        return result
    }

    /** The segmented route's total ceiling in force: the named
     *  constant, or the test override while one is set. */
    private fun segmentedTotalTimeoutMs(): Long {
        val override = segmentedTotalTimeoutOverrideMs
        return if (override >= 0L) override else SEGMENTED_REFINEMENT_TOTAL_TIMEOUT_MS
    }

    /** Delivers a successful local result, claiming the request's single
     *  delivery: if the watchdog already resolved the request, this is a
     *  no-op. Returns whether this call delivered. */
    private fun deliverLocalSuccess(handle: LocalRequestHandle,
                                    callback: PostProcessCallback, text: String): Boolean {
        if (!handle.tryDeliver()) return false
        dispatchToUi { callback.onSuccess(text) }
        return true
    }

    /** Delivers the local fallback (the raw/deterministic text) or, for a
     *  forced diagnostic request, the error — claiming the request's
     *  single delivery exactly as [deliverLocalSuccess] does.
     *  Returns whether this call delivered. */
    private fun deliverLocalFallbackOrError(handle: LocalRequestHandle, rawText: String,
                                            callback: PostProcessCallback,
                                            forceRequest: Boolean, error: String): Boolean {
        if (!handle.tryDeliver()) return false
        if (forceRequest) {
            dispatchToUi { callback.onError(error) }
        } else {
            dispatchToUi { callback.onSuccess(rawText) }
        }
        return true
    }

    private fun continuationExecutor(): Executor {
        return if (uiHandler != null) PP_PREP_EXECUTOR else Executor { it.run() }
    }

    private fun dispatchToUi(action: Runnable) {
        val guarded = Runnable {
            val v = validator
            if (v == null || v.getAsBoolean()) {
                action.run()
            }
        }
        val handler = uiHandler
        if (handler != null) {
            handler.post(guarded)
        } else {
            guarded.run()
        }
    }

    fun fetchModels(callback: ModelsCallback) {
        runPrep { startFetchModels(callback) }
    }

    private fun startFetchModels(callback: ModelsCallback) {
        val v = validator
        if (v != null && !v.getAsBoolean()) return
        // The model list belongs to the cloud stage; the local stage has
        // no remote list to fetch. The provider-to-backend mapping is the
        // resolver's, here as everywhere else.
        if (RefinementStages.resolve(settings.providerId).kind()
                == RefinementStage.Kind.LOCAL_LLM) {
            dispatchToUi { callback.onError(MISSING_LOCAL_MODEL_ERROR) }
            return
        }
        val resolvedModelsUrl = ProviderEndpoint.models(
                settings.getEffectiveApiUrl())

        settings.readApiKey(continuationExecutor()) { credential ->
            val v2 = validator
            if (v2 == null || v2.getAsBoolean()) {
                val apiKey = credential?.key() ?: ""
                val unreadable = credential != null
                        && credential.status() == ApiKeyRead.Status.UNREADABLE
                if (apiKey.trim().isEmpty()) {
                    dispatchToUi { callback.onError(if (unreadable)
                        UNREADABLE_API_KEY_ERROR else MISSING_API_KEY_ERROR) }
                } else {
                    runFetchModels(resolvedModelsUrl, callback, apiKey)
                }
            }
        }
    }

    private fun runFetchModels(modelsUrl: String, callback: ModelsCallback,
                               apiKey: String) {
        val request: Request
        try {
            val requestBuilder = Request.Builder().url(modelsUrl).get()
            if (!apiKey.isEmpty()) requestBuilder.addHeader("Authorization", "Bearer " + apiKey)
            request = requestBuilder.build()
        } catch (e: Exception) {
            debugLog("Failed to create model-list request: " + e.javaClass.simpleName)
            dispatchToUi { callback.onError("Invalid provider URL") }
            return
        }

        val call = getSharedClient().newCall(request)
        CallRegistry.register(call, owner)
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                CallRegistry.unregister(call)
                val message = e.message ?: "Request failed"
                dispatchToUi { callback.onError(message) }
            }

            override fun onResponse(call: Call, response: Response) {
                CallRegistry.unregister(call)
                response.use { responseResource ->
                    val responseBody = successfulBody(responseResource) { error ->
                        callback.onError(error)
                    } ?: return
                    try {
                        val data = readBoundedResponseBody(responseBody)
                        val json = JSONObject(data)
                        val array = json.getJSONArray("data")
                        val models = java.util.ArrayList<String>()
                        for (i in 0 until array.length()) {
                            models.add(array.getJSONObject(i).getString("id"))
                        }
                        Collections.sort(models)
                        dispatchToUi { callback.onSuccess(models) }
                    } catch (e: Exception) {
                        debugLog("Failed to parse model list: "
                                + e.javaClass.simpleName)
                        dispatchToUi { callback.onError("Invalid model-list response") }
                    }
                }
            }
        })
    }

    @Throws(IOException::class)
    private fun successfulBody(response: Response, onError: Consumer<String>): ResponseBody? {
        if (!response.isSuccessful) {
            val error = describeHttpError(response)
            debugLog(error)
            dispatchToUi { onError.accept(error) }
            return null
        }
        val body = response.body
        if (body == null) dispatchToUi { onError.accept("Empty response body") }
        return body
    }

    interface PostProcessCallback {
        fun onSuccess(refinedText: String)
        fun onError(error: String)
    }

    interface ModelsCallback {
        fun onSuccess(models: List<String>)
        fun onError(error: String)
    }

    interface LocalLlmRunner {
        fun isAvailable(): Boolean
        fun loadModel(modelPath: String?, threads: Int, contextSize: Int): Boolean
        fun generate(systemPrompt: String?, userPrompt: String?, maxTokens: Int): String?
        fun cancel()
        fun unloadIfLoaded() {
        }
    }

    interface PostProcessorSettings {
        fun isPostProcessSwitchedOn(): Boolean
        fun getEffectiveApiUrl(): String?
        fun readApiKey(callbackExecutor: Executor?,
                       callback: Consumer<ApiKeyRead>?)
        fun getModelName(): String?
        fun getActivePromptBody(): String?

        fun getPromptBodyForApp(appPackage: String?): String? = getActivePromptBody()
        fun isVoiceEditEnabled(): Boolean = true
        fun getVoiceEditPrompt(): String? = ""
        val providerId: String?
            get() = "custom"
        fun getLocalModelPath(): String? = ""
        fun getLocalThreads(): Int = DeviceMemoryPolicy.BASELINE_THREADS
        fun getLocalContextSize(): Int = LocalLlmRouter.FIXED_CONTEXT_SIZE
        val deviceRamTier: DeviceMemoryPolicy.RamTier
            get() = DeviceMemoryPolicy.RamTier.BASELINE_4GB
        /**
         * The user's idle-unload choice for the local model, or
         * {@code UNSET} when they never chose: the per-tier policy
         * ({@code DeviceMemoryPolicy.idleUnloadDelayMs}) then decides,
         * exactly as before the setting existed.
         */
        val idleUnloadPreference: DeviceMemoryPolicy.IdleUnloadPreference
            get() = DeviceMemoryPolicy.IdleUnloadPreference.UNSET
        /**
         * Whether the prompt resolved for {@code appPackage} is the shipped
         * default built-in prompt with its factory body unmodified. This
         * decides whether the local path may use the compact harness prompt,
         * so it must be answered from the resolved profile, never guessed
         * from the body alone (an empty or custom body is not the default).
         * Every implementation must state its own semantics.
         */
        fun isUsingDefaultBuiltInPromptForApp(appPackage: String?): Boolean

        /**
         * The canonical dictation language the local stage should
         * prompt in ({@code en}, {@code es}, {@code de}, {@code fr},
         * {@code it} or {@code zh}), or {@code null} when no language
         * can be named — the localised-prompt swap then simply does not
         * happen and the shipped English prompts apply, exactly as
         * before. The language is the dictation's (the pinned ASR
         * language, else the device-language prior), never the UI
         * locale.
         */
        fun getDictationLanguage(): String? = null

        /**
         * The built-in profile id the prompt for {@code appPackage}
         * resolved to when that prompt is an <em>unmodified</em>
         * built-in — no saved override, no legacy body — or {@code null}
         * when the resolved prompt is a user profile, a user-edited
         * body, or anything else that must reach the model verbatim.
         * Only an unmodified built-in may be swapped for its localised
         * variant on the local stage.
         */
        fun getBuiltInProfileIdForApp(appPackage: String?): String? = null
    }

    /**
     * Serial queue for local LLM work, with a poison escape. Tasks run one
     * at a time on a single-thread executor, as they always have; the
     * difference is that the queue owns the pending list itself, so when
     * the watchdog resolves a request whose native call never returned,
     * [abandon] can retire the poisoned executor (its thread stays
     * stuck in native code for as long as the engine ignores the cancel
     * flag) and start the next queued request on a fresh one. Without
     * this, one hung generation blocked every later local request
     * forever: queued tasks never started, never armed their inference
     * timeout and never delivered their callbacks.
     */
    private class LocalWorkQueue {
        private class QueuedTask(val handle: LocalRequestHandle, val body: Runnable)

        private val pending = ArrayDeque<QueuedTask>()
        private var executor: ExecutorService = newLocalExecutor()
        private var active: QueuedTask? = null

        @Synchronized
        fun submit(handle: LocalRequestHandle, body: Runnable) {
            pending.addLast(QueuedTask(handle, body))
            pumpLocked()
        }

        @Synchronized
        fun activeHandle(): LocalRequestHandle? {
            return active?.handle
        }

        private fun pumpLocked() {
            if (active != null) return
            val next = pending.pollFirst() ?: return
            active = next
            executor.execute {
                try {
                    next.body.run()
                } finally {
                    taskFinished(next)
                }
            }
        }

        @Synchronized
        private fun taskFinished(task: QueuedTask) {
            if (active !== task) return // abandoned earlier; queue already advanced
            active = null
            pumpLocked()
        }

        /**
         * Drops a request the watchdog has already resolved. A still-queued
         * request is simply removed; the active one additionally retires
         * its executor — the stuck native call keeps that (daemon) thread,
         * but it can no longer block the queue — and the next request
         * starts on the replacement executor. The abandoned task's own
         * completion path is disarmed by its handle, so if the native call
         * ever does return, it delivers nothing and schedules nothing.
         */
        @Synchronized
        fun abandon(handle: LocalRequestHandle) {
            handle.abandoned.set(true)
            val current = active
            if (current != null && current.handle === handle) {
                active = null
                val poisoned = executor
                executor = newLocalExecutor()
                poisoned.shutdownNow()
                pumpLocked()
            } else {
                pending.removeIf { task -> task.handle === handle }
            }
        }

        companion object {
            private fun newLocalExecutor(): ExecutorService {
                return Executors.newSingleThreadExecutor(daemonThreads("local-llm-exec"))
            }
        }
    }

    class IdleUnloadCoordinator(private val scheduler: ScheduledExecutorService) {
        private val lock = Any()
        private var pending: ScheduledFuture<*>? = null
        private var generation = 0L

        fun cancelPending() {
            synchronized(lock) {
                generation++
                val p = pending
                if (p != null) {
                    p.cancel(false)
                    pending = null
                }
            }
        }

        fun scheduleUnload(runner: LocalLlmRunner?, delayMs: Long) {
            if (runner == null) return
            if (delayMs <= 0L) {
                cancelPending()
                unloadQuietly(runner)
                return
            }
            synchronized(lock) {
                val expectedGen = ++generation
                val p = pending
                if (p != null) p.cancel(false)
                pending = scheduler.schedule({
                    var proceed = false
                    synchronized(lock) {
                        if (generation == expectedGen) {
                            pending = null
                            proceed = true
                        }
                    }
                    if (proceed) unloadQuietly(runner)
                }, delayMs, TimeUnit.MILLISECONDS)
            }
        }

        companion object {
            private fun unloadQuietly(runner: LocalLlmRunner) {
                try {
                    runner.unloadIfLoaded()
                } catch (ignored: Exception) {
                }
            }
        }
    }

    private class LocalRequestHandle(
            val runner: LocalLlmRunner,
            val callback: PostProcessCallback,
            val forceRequest: Boolean,
            rawText: String,
            val timeoutMs: Long) {
        val submitTimeMs: Long = System.currentTimeMillis()
        val cancelled = AtomicBoolean(false)
        /** Set when the watchdog resolved this request and retired its
         *  executor: a native call that returns afterwards must deliver
         *  nothing and schedule nothing (its delivery loses the
         *  [delivered] race anyway; this also disarms the task's
         *  idle-unload scheduling, which could otherwise unload the model
         *  under the request that replaced it). */
        val abandoned = AtomicBoolean(false)
        private val delivered = AtomicBoolean(false)
        /** Best fallback known so far: the raw transcript until the task
         *  computes its deterministic fallback, then that. Read by the
         *  watchdog when it resolves the request itself. */
        @Volatile
        var fallbackText: String = rawText

        @Volatile
        var phase: Int = PHASE_QUEUED

        @Volatile
        var phaseDeadlineMs: Long = submitTimeMs + timeoutMs

        @Volatile
        var watchdogFuture: ScheduledFuture<*>? = null

        fun cancel() {
            if (cancelled.compareAndSet(false, true)) runner.cancel()
        }

        fun enterRunningPhase() {
            phase = PHASE_RUNNING
            phaseDeadlineMs = System.currentTimeMillis() + LOCAL_LOAD_WATCHDOG_MS
        }

        fun enterGeneratingPhase() {
            phase = PHASE_GENERATING
            phaseDeadlineMs = System.currentTimeMillis() + timeoutMs +
                    Math.min(timeoutMs, LOCAL_WATCHDOG_GRACE_MS)
        }

        /**
         * Claims the single delivery of this request's callback. The
         * winner — the task body on its normal paths, or the watchdog
         * resolving a request whose native call never returned — is the
         * only side that dispatches to the callback; the request also
         * stops counting as in-flight here, whichever side wins.
         */
        fun tryDeliver(): Boolean {
            if (!delivered.compareAndSet(false, true)) return false
            phase = PHASE_DONE
            val watchdog = watchdogFuture
            if (watchdog != null) watchdog.cancel(false)
            LOCAL_REQUESTS.remove(this)
            return true
        }

        companion object {
            /** The request is waiting in [LocalWorkQueue]. Its watchdog
             *  deadline is one inference timeout from submission: a queued
             *  request may wait behind a healthy predecessor (the watchdog
             *  then re-arms), but never beyond [LOCAL_LOAD_WATCHDOG_MS]
             *  of total queue wait. */
            const val PHASE_QUEUED = 0
            /** The task body is running its preparation and the native model
             *  load. The load is not cancelable and is not budgeted by the
             *  inference timeout, so this phase's watchdog deadline is the
             *  generous [LOCAL_LOAD_WATCHDOG_MS]. */
            const val PHASE_RUNNING = 1
            /** A native generation is in flight. The in-task inference timer
             *  is the cooperative deadline; the watchdog deadline adds the
             *  grace on top for a generation that ignores the cancel flag. */
            const val PHASE_GENERATING = 2
            /** The callback has been delivered (exactly once). */
            const val PHASE_DONE = 3
        }
    }

    private class RenderedMessages(val systemPrompt: String, val userPrompt: String)

    class CallRegistry private constructor() {
        companion object {
            private val OWNERS: MutableMap<Call, Any> = ConcurrentHashMap()

            private val NO_OWNER = Any()

            @JvmStatic
            fun register(call: Call?, owner: Any?) {
                if (call != null) OWNERS[call] = owner ?: NO_OWNER
            }

            @JvmStatic
            fun unregister(call: Call?) {
                if (call != null) OWNERS.remove(call)
            }

            @JvmStatic
            fun cancelAll() {
                for (call in OWNERS.keys) if (!call.isCanceled()) call.cancel()
            }

            @JvmStatic
            fun cancelAllForOwner(owner: Any?) {
                if (owner == null) return
                for (entry in OWNERS.entries) {
                    if (entry.value === owner) cancelQuietly(entry.key)
                }
            }

            private fun cancelQuietly(call: Call) {
                if (!call.isCanceled()) call.cancel()
            }
        }
    }

    companion object {
        private const val TAG = "PostProcessor"
        private const val DIAGNOSTIC_INPUT = "This is a diagnostic post-processing test."
        private const val DIAGNOSTIC_MARKER = "POSTPROCESS_DIAGNOSTIC_OK"
        private val JSON: MediaType = "application/json; charset=utf-8".toMediaType()
        const val CANCEL_ACTION = "com.marodriguezd.auratranscribe.CANCEL_PP"
        const val MISSING_API_KEY_ERROR =
                "API key required; open post-processing settings"
        const val UNREADABLE_API_KEY_ERROR =
                "Stored API key could not be read; re-enter it in post-processing settings"
        const val UNAVAILABLE_PROVIDER_ERROR =
                "Selected post-processing provider is unavailable"
        const val MISSING_LOCAL_MODEL_ERROR =
                "On-device GGUF model required; open post-processing settings"
        const val LOCAL_ENGINE_UNAVAILABLE_ERROR =
                "On-device LLM engine is unavailable on this device"
        const val LOCAL_MODEL_TOO_LARGE_ERROR =
                "Selected GGUF model is too large for this device's RAM"
        const val LOCAL_INFERENCE_TIMEOUT_MS = 30_000L
        /** Fixed sampling temperature for cloud post-processing requests:
         *  the same low value the local engine's sampler uses, so both
         *  refinement paths share one standard instead of the cloud path
         *  silently inheriting each provider's default. */
        const val CLOUD_TEMPERATURE = 0.2
        private const val CONNECT_TIMEOUT_SECONDS = 30
        private const val READ_TIMEOUT_SECONDS = 60
        private const val WRITE_TIMEOUT_SECONDS = 60
        private const val CALL_TIMEOUT_SECONDS = 90
        const val MAX_RESPONSE_BODY_BYTES = 1024 * 1024

        @Volatile
        private var sharedClient: OkHttpClient? = null
        private val CLIENT_LOCK = Any()

        /** Generous bound for the local model's load phase, watched by the
         *  per-request watchdog. The inference timeout deliberately does NOT
         *  budget the load (the native load is not cancelable, and loading a
         *  large GGUF on a baseline device may take a large share of the
         *  inference budget by itself — pinned by
         *  {@code localLlmInferenceTimeoutStartsAfterModelLoad}); this bound
         *  exists only so a native load that never returns cannot wedge the
         *  local queue forever either. */
        private const val LOCAL_LOAD_WATCHDOG_MS = 120_000L

        /** Extra time the per-request watchdog grants beyond the phase
         *  deadline before it resolves a request itself: the cooperative
         *  path (in-task inference timer → native cancel flag → the task
         *  delivers the fallback) gets the first chance, and only a native
         *  call that ignores the flag outlives the grace. */
        private const val LOCAL_WATCHDOG_GRACE_MS = 2_000L

        /** Total ceiling of the segmented refinement route: however
         *  many windows a dictation splits into, the route never spends
         *  longer than this generating — past it, the unattempted
         *  windows deliver their deterministic text and the request
         *  completes as a mix (see runSegmentedRefinement). The value
         *  is the maintainer's decision D3, fixed on 2026-12-28 from
         *  the F2-P1 device pass's latency table: a very large
         *  dictation (over 90 s of speech) measures ~16 s of
         *  processing end to end, so a 30 s total budget fits that
         *  scale and leaves margin — local inference will stay slower
         *  than a cloud service, and the goal is the most refinement
         *  the budget buys, never an unbounded wait. (F2-P1 originally
         *  declared a proposed 600 s here pending this decision; D3
         *  replaced it before any release carried the route.) */
        const val SEGMENTED_REFINEMENT_TOTAL_TIMEOUT_MS = 30_000L

        @Volatile
        private var segmentedTotalTimeoutOverrideMs: Long = -1L

        @JvmStatic
        fun setSegmentedTotalTimeoutForTests(timeoutMs: Long) {
            segmentedTotalTimeoutOverrideMs = timeoutMs
        }

        @JvmStatic
        fun resetSegmentedTotalTimeoutForTests() {
            segmentedTotalTimeoutOverrideMs = -1L
        }

        private val LOCAL_WORK_QUEUE = LocalWorkQueue()
        private val LOCAL_LLM_TIMEOUT_SCHEDULER: ScheduledExecutorService =
                Executors.newSingleThreadScheduledExecutor(daemonThreads("local-llm-timeout"))
        private val LOCAL_LLM_IDLE_UNLOAD_SCHEDULER: ScheduledExecutorService =
                Executors.newSingleThreadScheduledExecutor(
                        daemonThreads("local-llm-idle-unload"))
        private val PP_PREP_EXECUTOR: ExecutorService =
                Executors.newSingleThreadExecutor(daemonThreads("pp-prep"))

        private val PRODUCTION_IDLE_UNLOAD =
                IdleUnloadCoordinator(LOCAL_LLM_IDLE_UNLOAD_SCHEDULER)

        private val PRODUCTION_MODEL_SIZE_PROVIDER =
                ToLongFunction<String> { path ->
                    if (path != null && !path.isEmpty()) File(path).length() else 0L
                }

        // The production runner: the seam's single bridge to the
        // LiteRT-LM engine; see LocalLlmRouter (pieces M2/M4).
        private val PRODUCTION_LOCAL_RUNNER: LocalLlmRunner = LocalLlmRouter.PRODUCTION

        private val LOCAL_REQUESTS: MutableMap<LocalRequestHandle, Any> =
                ConcurrentHashMap()

        /** Serialises local-request registration against the
         *  check-and-unload in [unloadLocalIfIdle] (M24). */
        private val LOCAL_GATE = Any()
        private val LOCAL_NO_OWNER = Any()

        private fun daemonThreads(name: String): ThreadFactory {
            return ThreadFactory { runnable ->
                val thread = Thread(runnable, name)
                thread.isDaemon = true
                thread
            }
        }

        private fun getSharedClient(): OkHttpClient {
            sharedClient?.let { return it }
            return synchronized(CLIENT_LOCK) {
                sharedClient ?: buildProductionClient().also { sharedClient = it }
            }
        }

        @JvmStatic
        fun buildProductionClient(): OkHttpClient {
            return OkHttpClient.Builder()
                    .connectTimeout(CONNECT_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    .readTimeout(READ_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    .writeTimeout(WRITE_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    // A total bound for the whole call: the per-phase timeouts
                    // alone let a server that drips bytes hold a dictation on
                    // "Processing…" forever. No automatic retry either — a
                    // re-sent POST can double the cost on a paid provider, and
                    // the caller already falls back to the raw transcript.
                    .callTimeout(CALL_TIMEOUT_SECONDS.toLong(), TimeUnit.SECONDS)
                    .retryOnConnectionFailure(false)
                    .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
                    .build()
        }

        @JvmStatic
        fun setSharedClientForTests(client: OkHttpClient?) {
            sharedClient = client
        }

        @JvmStatic
        fun resetSharedClientForTests() {
            sharedClient = null
        }

        @JvmStatic
        fun hasInFlightLocalRequests(): Boolean {
            return !LOCAL_REQUESTS.isEmpty()
        }

        /**
         * Unloads the local engine only if no local request is in
         * flight, as one atomic step under the same gate as
         * registration (tanda C M24): the open-coded pair — check
         * [hasInFlightLocalRequests], then unload — let a request
         * register between the check and the unload, so the trim
         * could unload the engine under a request that had just
         * started loading it. Returns whether it unloaded.
         */
        @JvmStatic
        fun unloadLocalIfIdle(): Boolean {
            synchronized(LOCAL_GATE) {
                if (!LOCAL_REQUESTS.isEmpty()) return false
                PRODUCTION_LOCAL_RUNNER.unloadIfLoaded()
                return true
            }
        }

        @JvmStatic
        fun cancelAll() {
            CallRegistry.cancelAll()
            for (handle in LOCAL_REQUESTS.keys) handle.cancel()
        }

        @JvmStatic
        fun cancelAllFor(owner: Any?) {
            CallRegistry.cancelAllForOwner(owner)
            if (owner == null) return
            for (entry in LOCAL_REQUESTS.entries) {
                if (entry.value === owner) entry.key.cancel()
            }
        }

        @JvmStatic
        @Throws(IOException::class)
        private fun readBoundedResponseBody(body: ResponseBody?): String {
            if (body == null) throw IOException("Empty response body")
            val input = body.byteStream()
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                total += read
                if (total > MAX_RESPONSE_BODY_BYTES) {
                    throw IOException("Response body exceeds "
                            + MAX_RESPONSE_BODY_BYTES + " bytes")
                }
                out.write(buffer, 0, read)
            }
            var charset: java.nio.charset.Charset = java.nio.charset.StandardCharsets.UTF_8
            val contentType = body.contentType()
            if (contentType != null) {
                val parsed = contentType.charset(charset)
                if (parsed != null) charset = parsed
            }
            return String(out.toByteArray(), charset)
        }

        @JvmStatic
        @Throws(IOException::class)
        private fun describeHttpError(response: Response): String {
            val code = response.code
            var message: String? = HttpErrorText.statusMessage(code)

            if (BuildConfig.DEBUG && response.body != null) {
                try {
                    val body = readBoundedResponseBody(response.body)
                    val providerMessage = extractProviderErrorMessage(body)
                    message = HttpErrorText.withDetail(message, providerMessage)
                } catch (e: IOException) {
                    debugLog("Could not read provider error body: "
                            + e.javaClass.simpleName)
                }
            }
            return HttpErrorText.format(code, message)
        }

        @JvmStatic
        private fun extractProviderErrorMessage(body: String?): String {
            if (body == null || body.trim().isEmpty()) return ""
            try {
                val root = JSONObject(body)
                val error = root.optJSONObject("error")
                val message = if (error != null) error.optString("message", "") else ""
                return CredentialRedaction.redact(message)
            } catch (ignored: Exception) {
                return ""
            }
        }

        @JvmStatic
        private fun infoLog(message: String) {
            try {
                Log.i(TAG, message)
            } catch (ignored: Throwable) {
            }
        }

        @JvmStatic
        private fun debugLog(message: String) {
            if (!BuildConfig.DEBUG) return
            try {
                Log.d(TAG, message)
            } catch (ignored: Throwable) {
            }
        }
    }
}
