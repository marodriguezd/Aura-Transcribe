package com.marodriguezd.auratranscribe;

import android.os.Handler;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.ToLongFunction;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.ConnectionPool;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

public class PostProcessor {
    private static final String TAG = "PostProcessor";
    private static final String DIAGNOSTIC_INPUT = "This is a diagnostic post-processing test.";
    private static final String DIAGNOSTIC_MARKER = "POSTPROCESS_DIAGNOSTIC_OK";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    public static final String CANCEL_ACTION = "com.marodriguezd.auratranscribe.CANCEL_PP";
    public static final String MISSING_API_KEY_ERROR =
            "API key required; open post-processing settings";
    public static final String UNREADABLE_API_KEY_ERROR =
            "Stored API key could not be read; re-enter it in post-processing settings";
    public static final String UNAVAILABLE_PROVIDER_ERROR =
            "Selected post-processing provider is unavailable";
    public static final String MISSING_LOCAL_MODEL_ERROR =
            "On-device GGUF model required; open post-processing settings";
    public static final String LOCAL_ENGINE_UNAVAILABLE_ERROR =
            "On-device LLM engine is unavailable on this device";
    public static final String LOCAL_MODEL_TOO_LARGE_ERROR =
            "Selected GGUF model is too large for this device's RAM";
    static final long LOCAL_INFERENCE_TIMEOUT_MS = 30_000L;
    /** Fixed sampling temperature for cloud post-processing requests:
     *  the same low value the local engine's sampler uses, so both
     *  refinement paths share one standard instead of the cloud path
     *  silently inheriting each provider's default. */
    static final double CLOUD_TEMPERATURE = 0.2;
    private static final int CONNECT_TIMEOUT_SECONDS = 30;
    private static final int READ_TIMEOUT_SECONDS = 60;
    private static final int WRITE_TIMEOUT_SECONDS = 60;
    private static final int CALL_TIMEOUT_SECONDS = 90;
    public static final int MAX_RESPONSE_BODY_BYTES = 1024 * 1024;
    private static volatile OkHttpClient sharedClient;
    private static final Object CLIENT_LOCK = new Object();

    private static ThreadFactory daemonThreads(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }

    /** Generous bound for the local model's load phase, watched by the
     *  per-request watchdog. The inference timeout deliberately does NOT
     *  budget the load (the native load is not cancelable, and loading a
     *  large GGUF on a baseline device may take a large share of the
     *  inference budget by itself — pinned by
     *  {@code localLlmInferenceTimeoutStartsAfterModelLoad}); this bound
     *  exists only so a native load that never returns cannot wedge the
     *  local queue forever either. */
    private static final long LOCAL_LOAD_WATCHDOG_MS = 120_000L;

    /** Extra time the per-request watchdog grants beyond the phase
     *  deadline before it resolves a request itself: the cooperative
     *  path (in-task inference timer → native cancel flag → the task
     *  delivers the fallback) gets the first chance, and only a native
     *  call that ignores the flag outlives the grace. */
    private static final long LOCAL_WATCHDOG_GRACE_MS = 2_000L;

    /**
     * Serial queue for local LLM work, with a poison escape. Tasks run one
     * at a time on a single-thread executor, as they always have; the
     * difference is that the queue owns the pending list itself, so when
     * the watchdog resolves a request whose native call never returned,
     * {@link #abandon} can retire the poisoned executor (its thread stays
     * stuck in native code for as long as the engine ignores the cancel
     * flag) and start the next queued request on a fresh one. Without
     * this, one hung generation blocked every later local request
     * forever: queued tasks never started, never armed their inference
     * timeout and never delivered their callbacks.
     */
    private static final class LocalWorkQueue {
        private static final class QueuedTask {
            final LocalRequestHandle handle;
            final Runnable body;

            QueuedTask(LocalRequestHandle handle, Runnable body) {
                this.handle = handle;
                this.body = body;
            }
        }

        private final ArrayDeque<QueuedTask> pending = new ArrayDeque<>();
        private ExecutorService executor = newLocalExecutor();
        private QueuedTask active;

        private static ExecutorService newLocalExecutor() {
            return Executors.newSingleThreadExecutor(daemonThreads("local-llm-exec"));
        }

        synchronized void submit(LocalRequestHandle handle, Runnable body) {
            pending.addLast(new QueuedTask(handle, body));
            pumpLocked();
        }

        synchronized LocalRequestHandle activeHandle() {
            return active != null ? active.handle : null;
        }

        private void pumpLocked() {
            if (active != null) return;
            QueuedTask next = pending.pollFirst();
            if (next == null) return;
            active = next;
            executor.execute(() -> {
                try {
                    next.body.run();
                } finally {
                    taskFinished(next);
                }
            });
        }

        private synchronized void taskFinished(QueuedTask task) {
            if (active != task) return; // abandoned earlier; queue already advanced
            active = null;
            pumpLocked();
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
        synchronized void abandon(LocalRequestHandle handle) {
            handle.abandoned.set(true);
            if (active != null && active.handle == handle) {
                active = null;
                ExecutorService poisoned = executor;
                executor = newLocalExecutor();
                poisoned.shutdownNow();
                pumpLocked();
            } else {
                pending.removeIf(task -> task.handle == handle);
            }
        }
    }

    private static final LocalWorkQueue LOCAL_WORK_QUEUE = new LocalWorkQueue();
    private static final ScheduledExecutorService LOCAL_LLM_TIMEOUT_SCHEDULER =
            Executors.newSingleThreadScheduledExecutor(daemonThreads("local-llm-timeout"));
    private static final ScheduledExecutorService LOCAL_LLM_IDLE_UNLOAD_SCHEDULER =
            Executors.newSingleThreadScheduledExecutor(daemonThreads("local-llm-idle-unload"));
    private static final ExecutorService PP_PREP_EXECUTOR =
            Executors.newSingleThreadExecutor(daemonThreads("pp-prep"));

    static final class IdleUnloadCoordinator {
        private final ScheduledExecutorService scheduler;
        private final Object lock = new Object();
        private ScheduledFuture<?> pending;
        private long generation = 0L;

        IdleUnloadCoordinator(ScheduledExecutorService scheduler) {
            this.scheduler = scheduler;
        }

        void cancelPending() {
            synchronized (lock) {
                generation++;
                if (pending != null) {
                    pending.cancel(false);
                    pending = null;
                }
            }
        }

        void scheduleUnload(LocalLlmRunner runner, long delayMs) {
            if (runner == null) return;
            if (delayMs <= 0L) {
                cancelPending();
                unloadQuietly(runner);
                return;
            }
            synchronized (lock) {
                final long expectedGen = ++generation;
                if (pending != null) pending.cancel(false);
                pending = scheduler.schedule(() -> {
                    synchronized (lock) {
                        if (generation != expectedGen) return;
                        pending = null;
                    }
                    unloadQuietly(runner);
                }, delayMs, TimeUnit.MILLISECONDS);
            }
        }

        private static void unloadQuietly(LocalLlmRunner runner) {
            try {
                runner.unloadIfLoaded();
            } catch (Exception ignored) {
            }
        }
    }

    private static final IdleUnloadCoordinator PRODUCTION_IDLE_UNLOAD =
            new IdleUnloadCoordinator(LOCAL_LLM_IDLE_UNLOAD_SCHEDULER);

    private static final ToLongFunction<String> PRODUCTION_MODEL_SIZE_PROVIDER =
            path -> path != null && !path.isEmpty() ? new File(path).length() : 0L;

    interface LocalLlmRunner {
        boolean isAvailable();
        boolean loadModel(String modelPath, int threads, int contextSize);
        String generate(String systemPrompt, String userPrompt, int maxTokens);
        void cancel();
        default void unloadIfLoaded() {
        }
    }

    private static final LocalLlmRunner PRODUCTION_LOCAL_RUNNER = new LocalLlmRunner() {
        @Override public boolean isAvailable() { return LocalLlmBridge.isNativeAvailable(); }
        @Override public boolean loadModel(String path, int threads, int context) {
            return LocalLlmBridge.loadModel(path, threads, context);
        }
        @Override public String generate(String system, String user, int maxTokens) {
            return LocalLlmBridge.generate(system, user, maxTokens);
        }
        @Override public void cancel() { LocalLlmBridge.cancel(); }
        @Override public void unloadIfLoaded() { LocalLlmBridge.unloadIfLoaded(); }
    };

    private static final class LocalRequestHandle {
        /** The request is waiting in {@link LocalWorkQueue}. Its watchdog
         *  deadline is one inference timeout from submission: a queued
         *  request may wait behind a healthy predecessor (the watchdog
         *  then re-arms), but never beyond {@link #LOCAL_LOAD_WATCHDOG_MS}
         *  of total queue wait. */
        static final int PHASE_QUEUED = 0;
        /** The task body is running its preparation and the native model
         *  load. The load is not cancelable and is not budgeted by the
         *  inference timeout, so this phase's watchdog deadline is the
         *  generous {@link #LOCAL_LOAD_WATCHDOG_MS}. */
        static final int PHASE_RUNNING = 1;
        /** A native generation is in flight. The in-task inference timer
         *  is the cooperative deadline; the watchdog deadline adds the
         *  grace on top for a generation that ignores the cancel flag. */
        static final int PHASE_GENERATING = 2;
        /** The callback has been delivered (exactly once). */
        static final int PHASE_DONE = 3;

        final LocalLlmRunner runner;
        final PostProcessCallback callback;
        final boolean forceRequest;
        final long timeoutMs;
        final long submitTimeMs;
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        /** Set when the watchdog resolved this request and retired its
         *  executor: a native call that returns afterwards must deliver
         *  nothing and schedule nothing (its delivery loses the
         *  {@link #delivered} race anyway; this also disarms the task's
         *  idle-unload scheduling, which could otherwise unload the model
         *  under the request that replaced it). */
        final AtomicBoolean abandoned = new AtomicBoolean(false);
        private final AtomicBoolean delivered = new AtomicBoolean(false);
        /** Best fallback known so far: the raw transcript until the task
         *  computes its deterministic fallback, then that. Read by the
         *  watchdog when it resolves the request itself. */
        volatile String fallbackText;
        volatile int phase = PHASE_QUEUED;
        volatile long phaseDeadlineMs;
        volatile ScheduledFuture<?> watchdogFuture;

        LocalRequestHandle(LocalLlmRunner runner, PostProcessCallback callback,
                           boolean forceRequest, String rawText, long timeoutMs) {
            this.runner = runner;
            this.callback = callback;
            this.forceRequest = forceRequest;
            this.fallbackText = rawText;
            this.timeoutMs = timeoutMs;
            this.submitTimeMs = System.currentTimeMillis();
            this.phaseDeadlineMs = submitTimeMs + timeoutMs;
        }

        void cancel() {
            if (cancelled.compareAndSet(false, true)) runner.cancel();
        }

        void enterRunningPhase() {
            phase = PHASE_RUNNING;
            phaseDeadlineMs = System.currentTimeMillis() + LOCAL_LOAD_WATCHDOG_MS;
        }

        void enterGeneratingPhase() {
            phase = PHASE_GENERATING;
            phaseDeadlineMs = System.currentTimeMillis() + timeoutMs
                    + Math.min(timeoutMs, LOCAL_WATCHDOG_GRACE_MS);
        }

        /**
         * Claims the single delivery of this request's callback. The
         * winner — the task body on its normal paths, or the watchdog
         * resolving a request whose native call never returned — is the
         * only side that dispatches to the callback; the request also
         * stops counting as in-flight here, whichever side wins.
         */
        boolean tryDeliver() {
            if (!delivered.compareAndSet(false, true)) return false;
            phase = PHASE_DONE;
            ScheduledFuture<?> watchdog = watchdogFuture;
            if (watchdog != null) watchdog.cancel(false);
            LOCAL_REQUESTS.remove(this);
            return true;
        }
    }

    /** Floor for one chunk of a split dictation, in characters: below this
     *  the per-chunk prompt overhead would dominate the generation. */
    private static final int MIN_LOCAL_CHUNK_CHARS = 240;

    /** One generation unit of a dictation split to fit the local context:
     *  its own prompt, its own pre-processing (invariants are verified per
     *  chunk) and the separator that rejoins it to the previous chunk. */
    private static final class LocalChunkJob {
        final NeuroSymbolicHarness.LocalPrompt prompt;
        final NeuroSymbolicHarness.PreResult pre;
        final DictationContext context;
        final String separatorBefore;
        final int maxTokens;

        LocalChunkJob(NeuroSymbolicHarness.LocalPrompt prompt,
                      NeuroSymbolicHarness.PreResult pre,
                      DictationContext context,
                      String separatorBefore,
                      int maxTokens) {
            this.prompt = prompt;
            this.pre = pre;
            this.context = context;
            this.separatorBefore = separatorBefore;
            this.maxTokens = maxTokens;
        }
    }

    private static java.util.List<LocalChunkJob> buildLocalChunkJobs(
            String effectivePrompt, boolean isDefaultBuiltIn,
            NeuroSymbolicHarness.PreResult pre, DictationContext context,
            int contextSize, String dictationLanguage) {
        NeuroSymbolicHarness.LocalPrompt basePrompt = NeuroSymbolicHarness.buildLocalPrompt(
                effectivePrompt, isDefaultBuiltIn, "", context, false, dictationLanguage);
        int baseTokens = NeuroSymbolicHarness.estimatePromptTokens(
                basePrompt.systemPrompt, basePrompt.userPrompt);
        // Reserve the worst-case generation budget so every chunk prompt
        // plus its own adaptive maxTokens stays inside the context.
        int chunkTokenBudget = contextSize - baseTokens
                - LocalLlmBridge.DEFAULT_MAX_TOKENS
                - NeuroSymbolicHarness.ENGINE_CONTEXT_HEADROOM_TOKENS;
        int maxChunkChars = Math.max(MIN_LOCAL_CHUNK_CHARS,
                (int) (chunkTokenBudget
                        * NeuroSymbolicHarness.charsPerToken(pre.cleanedText)));
        java.util.List<NeuroSymbolicHarness.TextChunk> chunks =
                NeuroSymbolicHarness.splitIntoChunks(pre.cleanedText, maxChunkChars);
        java.util.List<LocalChunkJob> jobs = new java.util.ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            NeuroSymbolicHarness.TextChunk chunk = chunks.get(i);
            // Only the first chunk continues the text before the cursor;
            // later chunks start mid-dictation, so cursor alignment and the
            // before-cursor prompt suffix must not apply to them.
            DictationContext chunkContext = i == 0 ? context : DictationContext.EMPTY;
            NeuroSymbolicHarness.PreResult chunkPre =
                    NeuroSymbolicHarness.preProcess(chunk.text, chunkContext, false);
            NeuroSymbolicHarness.LocalPrompt chunkPrompt =
                    NeuroSymbolicHarness.buildLocalPrompt(
                            effectivePrompt, isDefaultBuiltIn, chunkPre.cleanedText,
                            chunkContext, false, dictationLanguage);
            int chunkMaxTokens = DeviceMemoryPolicy.computeAdaptiveMaxTokens(
                    chunkPre.cleanedText.length(), false, LocalLlmBridge.DEFAULT_MAX_TOKENS);
            jobs.add(new LocalChunkJob(chunkPrompt, chunkPre, chunkContext,
                    chunk.separatorBefore, chunkMaxTokens));
        }
        return jobs;
    }

    private static final Map<LocalRequestHandle, Object> LOCAL_REQUESTS =
            new ConcurrentHashMap<>();
    private static final Object LOCAL_NO_OWNER = new Object();
    private final PostProcessorSettings settings;
    private final Handler uiHandler;
    private final BooleanSupplier validator;
    private final Object owner;
    private final LocalLlmRunner localRunner;
    private final long localTimeoutMs;
    private final ToLongFunction<String> modelSizeProvider;
    private final IdleUnloadCoordinator idleUnloadCoordinator;
    private final long idleUnloadDelayOverrideMs;

    public PostProcessor(SettingsManager settings) {
        this(settings, null, null, null);
    }

    public PostProcessor(SettingsManager settings, Handler uiHandler) {
        this(settings, uiHandler, null, null);
    }

    public PostProcessor(SettingsManager settings, Handler uiHandler,
                         BooleanSupplier validator) {
        this(settings, uiHandler, validator, null);
    }

    public PostProcessor(SettingsManager settings, Handler uiHandler,
                         BooleanSupplier validator, Object owner) {
        this((PostProcessorSettings) settings, uiHandler, validator, owner);
    }

    PostProcessor(PostProcessorSettings settings, Handler uiHandler,
                  BooleanSupplier validator, Object owner) {
        this(settings, uiHandler, validator, owner,
                PRODUCTION_LOCAL_RUNNER, LOCAL_INFERENCE_TIMEOUT_MS);
    }

    PostProcessor(PostProcessorSettings settings, Handler uiHandler,
                  BooleanSupplier validator, Object owner,
                  LocalLlmRunner localRunner, long localTimeoutMs) {
        this(settings, uiHandler, validator, owner, localRunner, localTimeoutMs,
                PRODUCTION_MODEL_SIZE_PROVIDER, PRODUCTION_IDLE_UNLOAD, -1L);
    }

    PostProcessor(PostProcessorSettings settings, Handler uiHandler,
                  BooleanSupplier validator, Object owner,
                  LocalLlmRunner localRunner, long localTimeoutMs,
                  ToLongFunction<String> modelSizeProvider,
                  IdleUnloadCoordinator idleUnloadCoordinator,
                  long idleUnloadDelayOverrideMs) {
        this.settings = settings;
        this.uiHandler = uiHandler;
        this.validator = validator;
        this.owner = owner;
        this.localRunner = localRunner != null ? localRunner : PRODUCTION_LOCAL_RUNNER;
        this.localTimeoutMs = localTimeoutMs > 0 ? localTimeoutMs : LOCAL_INFERENCE_TIMEOUT_MS;
        this.modelSizeProvider = modelSizeProvider != null
                ? modelSizeProvider : PRODUCTION_MODEL_SIZE_PROVIDER;
        this.idleUnloadCoordinator = idleUnloadCoordinator != null
                ? idleUnloadCoordinator : PRODUCTION_IDLE_UNLOAD;
        this.idleUnloadDelayOverrideMs = idleUnloadDelayOverrideMs;
    }

    interface PostProcessorSettings {
        boolean isPostProcessSwitchedOn();
        String getEffectiveApiUrl();
        void readApiKey(java.util.concurrent.Executor callbackExecutor,
                        java.util.function.Consumer<ApiKeyRead> callback);
        String getModelName();
        String getActivePromptBody();

        default String getPromptBodyForApp(String appPackage) { return getActivePromptBody(); }
        default boolean isVoiceEditEnabled() { return true; }
        default String getVoiceEditPrompt() { return ""; }
        default String getProviderId() { return "custom"; }
        default String getLocalModelPath() { return ""; }
        default int getLocalThreads() { return DeviceMemoryPolicy.BASELINE_THREADS; }
        default int getLocalContextSize() { return DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE; }
        default DeviceMemoryPolicy.RamTier getDeviceRamTier() {
            return DeviceMemoryPolicy.RamTier.BASELINE_4GB;
        }
        /**
         * The user's idle-unload choice for the local model, or
         * {@code UNSET} when they never chose: the per-tier policy
         * ({@code DeviceMemoryPolicy.idleUnloadDelayMs}) then decides,
         * exactly as before the setting existed.
         */
        default DeviceMemoryPolicy.IdleUnloadPreference getIdleUnloadPreference() {
            return DeviceMemoryPolicy.IdleUnloadPreference.UNSET;
        }
        /**
         * Whether the prompt resolved for {@code appPackage} is the shipped
         * default built-in prompt with its factory body unmodified. This
         * decides whether the local path may use the compact harness prompt,
         * so it must be answered from the resolved profile, never guessed
         * from the body alone (an empty or custom body is not the default).
         * Every implementation must state its own semantics.
         */
        boolean isUsingDefaultBuiltInPromptForApp(String appPackage);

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
        default String getDictationLanguage() { return null; }

        /**
         * The built-in profile id the prompt for {@code appPackage}
         * resolved to when that prompt is an <em>unmodified</em>
         * built-in — no saved override, no legacy body — or {@code null}
         * when the resolved prompt is a user profile, a user-edited
         * body, or anything else that must reach the model verbatim.
         * Only an unmodified built-in may be swapped for its localised
         * variant on the local stage.
         */
        default String getBuiltInProfileIdForApp(String appPackage) { return null; }
    }

    private static OkHttpClient getSharedClient() {
        OkHttpClient client = sharedClient;
        if (client == null) {
            synchronized (CLIENT_LOCK) {
                client = sharedClient;
                if (client == null) {
                    client = buildProductionClient();
                    sharedClient = client;
                }
            }
        }
        return client;
    }

    static OkHttpClient buildProductionClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                // A total bound for the whole call: the per-phase timeouts
                // alone let a server that drips bytes hold a dictation on
                // "Processing…" forever. No automatic retry either — a
                // re-sent POST can double the cost on a paid provider, and
                // the caller already falls back to the raw transcript.
                .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .connectionPool(new ConnectionPool(5, 5, TimeUnit.MINUTES))
                .build();
    }

    static void setSharedClientForTests(OkHttpClient client) {
        sharedClient = client;
    }

    static void resetSharedClientForTests() {
        sharedClient = null;
    }

    static boolean hasInFlightLocalRequests() {
        return !LOCAL_REQUESTS.isEmpty();
    }

    public static void cancelAll() {
        CallRegistry.cancelAll();
        for (LocalRequestHandle handle : LOCAL_REQUESTS.keySet()) handle.cancel();
    }

    public static void cancelAllFor(Object owner) {
        CallRegistry.cancelAllForOwner(owner);
        if (owner == null) return;
        for (Map.Entry<LocalRequestHandle, Object> entry : LOCAL_REQUESTS.entrySet()) {
            if (entry.getValue() == owner) entry.getKey().cancel();
        }
    }

    public void process(final String rawText, final PostProcessCallback callback) {
        process(rawText, DictationContext.EMPTY, callback);
    }

    public void process(final String rawText, final DictationContext context,
                        final PostProcessCallback callback) {
        processInternal(rawText, context != null ? context : DictationContext.EMPTY,
                callback, false);
    }

    public void testConnection(final PostProcessCallback callback) {
        processInternal(DIAGNOSTIC_INPUT, DictationContext.EMPTY, new PostProcessCallback() {
            @Override public void onSuccess(String refinedText) {
                if (DIAGNOSTIC_MARKER.equals(refinedText != null ? refinedText.trim() : "")) {
                    callback.onSuccess(refinedText);
                } else {
                    callback.onError("Provider responded, but the diagnostic marker was not returned");
                }
            }
            @Override public void onError(String error) { callback.onError(error); }
        }, true);
    }

    private void processInternal(final String rawText, final DictationContext context,
                                 final PostProcessCallback callback, boolean forceRequest) {
        if (rawText == null || rawText.trim().isEmpty()) {
            dispatchToUi(() -> callback.onSuccess(rawText != null ? rawText : ""));
            return;
        }

        final DictationContext safeContext = context != null ? context : DictationContext.EMPTY;
        runPrep(() -> startProcessInternal(rawText, safeContext, callback, forceRequest));
    }

    private void runPrep(Runnable prepTask) {
        if (uiHandler != null) {
            PP_PREP_EXECUTOR.execute(prepTask);
        } else {
            prepTask.run();
        }
    }

    private void startProcessInternal(final String rawText, final DictationContext safeContext,
                                      final PostProcessCallback callback, boolean forceRequest) {
        if (validator != null && !validator.getAsBoolean()) return;

        // The one routing point of the pipeline's refinement stage:
        // RefinementStages resolves the configured provider to the stage
        // that serves this request (on-device LLM, cloud provider, or no
        // refinement), so every surface and every local/cloud combination
        // flows through the same contract instead of branching here.
        RefinementStages.resolve(settings.getProviderId())
                .refine(this, rawText, safeContext, forceRequest, callback);
    }

    /** Stage entry point for {@link CloudRefinementStage}. */
    void runCloudStage(final String rawText, final DictationContext safeContext,
                       final PostProcessCallback callback, boolean forceRequest) {
        settings.readApiKey(continuationExecutor(), credential -> {
            if (validator != null && !validator.getAsBoolean()) return;
            boolean providerAvailable = SettingsManager.isProviderAvailable(settings.getProviderId());
            boolean usable = credential != null && credential.hasCredential();
            if (!forceRequest && !(settings.isPostProcessSwitchedOn() && providerAvailable && usable)) {
                dispatchToUi(() -> callback.onSuccess(rawText));
                return;
            }
            runRequest(rawText, safeContext, callback, forceRequest,
                    credential != null ? credential.key() : "",
                    credential != null
                            && credential.status() == ApiKeyRead.Status.UNREADABLE);
        });
    }

    /**
     * Stage entry point for {@link NoRefinementStage}: the configured
     * provider is not in the catalogue, so nothing may refine. An
     * ordinary dictation delivers the raw transcript; a forced
     * (diagnostic) run reports the provider as unavailable instead of
     * sending traffic to a provider that no longer exists. These are
     * exactly the outcomes the cloud path produced for an unavailable
     * provider before the stage routing existed.
     */
    void runUnavailableStage(final String rawText, final PostProcessCallback callback,
                             boolean forceRequest) {
        if (forceRequest) {
            dispatchToUi(() -> callback.onError(UNAVAILABLE_PROVIDER_ERROR));
        } else {
            dispatchToUi(() -> callback.onSuccess(rawText));
        }
    }

    private void runRequest(final String rawText, final DictationContext context,
                            final PostProcessCallback callback,
                            boolean forceRequest, final String apiKey,
                            final boolean credentialUnreadable) {
        if (!SettingsManager.isProviderAvailable(settings.getProviderId())) {
            dispatchToUi(() -> callback.onError(UNAVAILABLE_PROVIDER_ERROR));
            return;
        }

        final String completionUrl = ProviderEndpoint.chatCompletions(
                settings.getEffectiveApiUrl());
        if (apiKey == null || apiKey.trim().isEmpty()) {
            dispatchToUi(() -> callback.onError(credentialUnreadable
                    ? UNREADABLE_API_KEY_ERROR : MISSING_API_KEY_ERROR));
            return;
        }
        final String model = settings.getModelName();
        final RenderedMessages rendered = buildRenderedMessages(rawText, context, forceRequest);

        try {
            JSONArray messages = new JSONArray();
            if (!rendered.systemPrompt.isEmpty()) {
                messages.put(new JSONObject().put("role", "system")
                        .put("content", rendered.systemPrompt));
            }
            messages.put(new JSONObject().put("role", "user").put("content", rendered.userPrompt));
            JSONObject json = new JSONObject()
                    .put("model", model)
                    .put("stream", false)
                    .put("temperature", CLOUD_TEMPERATURE)
                    .put("messages", messages);
            RequestBody body = RequestBody.create(json.toString(), JSON);
            Request.Builder requestBuilder = new Request.Builder()
                    .url(completionUrl)
                    .addHeader("Accept", "application/json")
                    .post(body);
            if (apiKey != null && !apiKey.isEmpty()) requestBuilder.addHeader("Authorization", "Bearer " + apiKey);
            Call call = getSharedClient().newCall(requestBuilder.build());
            CallRegistry.register(call, owner);
            call.enqueue(new Callback() {
                @Override
                public void onFailure(Call call, IOException e) {
                    CallRegistry.unregister(call);
                    String message = e.getMessage() != null
                            ? e.getMessage() : "Post-processing request failed";
                    debugLog("API call failed: " + message);
                    dispatchToUi(() -> callback.onError("Network error: " + message));
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    CallRegistry.unregister(call);

                    try (Response responseResource = response) {
                        if (!forceRequest && !settings.isPostProcessSwitchedOn()) {
                            dispatchToUi(() -> callback.onSuccess(rawText));
                            return;
                        }

                        ResponseBody body = successfulBody(responseResource, callback::onError);
                        if (body == null) return;

                        try {
                            JSONArray choices = new JSONObject(
                                    readBoundedResponseBody(body))
                                    .getJSONArray("choices");
                            JSONObject message = choices.length() == 0
                                    ? null : choices.getJSONObject(0).optJSONObject("message");
                            String resultText = message != null
                                    ? message.optString("content", "").trim() : "";
                            if (resultText.isEmpty()) {
                                dispatchToUi(() -> callback.onError("Empty response from AI"));
                            } else {
                                dispatchToUi(() -> callback.onSuccess(
                                        forceRequest || settings.isPostProcessSwitchedOn()
                                                ? resultText : rawText));
                            }
                        } catch (Exception e) {
                            String error = "Invalid AI response";
                            debugLog("Failed to parse API response: " + e.getClass().getSimpleName());
                            dispatchToUi(() -> callback.onError(error));
                        }
                    }
                }
            });
        } catch (Exception e) {
            String error = e.getMessage() != null
                    ? e.getMessage() : "Failed to create post-processing request";
            debugLog("Failed to create post-processing request: " + e.getClass().getSimpleName());
            dispatchToUi(() -> callback.onError("Request setup error: " + error));
        }
    }

    private static final class RenderedMessages {
        final String systemPrompt;
        final String userPrompt;

        RenderedMessages(String systemPrompt, String userPrompt) {
            this.systemPrompt = systemPrompt;
            this.userPrompt = userPrompt;
        }
    }

    private RenderedMessages buildRenderedMessages(String rawText, DictationContext context,
                                                   boolean forceRequest) {
        // Always resolve through getPromptBodyForApp, even with no package:
        // the resolution itself degrades per-app rule -> active style
        // context -> global profile, so surfaces that dictate without a
        // package (voice popup, recognition service, file transcription)
        // still get the user's active style context.
        String resolvedPrompt = settings.getPromptBodyForApp(
                context != null ? context.getAppPackage() : "");
        String systemInstruction = PromptTemplate.select(
                resolvedPrompt,
                context,
                !forceRequest && settings.isVoiceEditEnabled(),
                settings.getVoiceEditPrompt());
        boolean injected = systemInstruction != null
                && systemInstruction.contains("${output}");
        String activeSystemInstruction = systemInstruction;
        if (forceRequest) {
            String diagnosticInstruction = "\n\nDIAGNOSTIC MODE: For this diagnostic request only, "
                    + "return exactly " + DIAGNOSTIC_MARKER + " and nothing else.";
            activeSystemInstruction = (activeSystemInstruction != null
                    ? activeSystemInstruction : "") + diagnosticInstruction;
        }
        String renderedSystem = PromptTemplate.render(activeSystemInstruction, rawText, context);
        String cleanSystem = renderedSystem != null ? renderedSystem.trim() : "";
        String userPrompt = injected
                ? "Apply the instructions to the transcript above."
                : rawText;
        return new RenderedMessages(cleanSystem, userPrompt);
    }

    /**
     * Arms the per-request watchdog BEFORE the task is queued. The
     * watchdog is the backstop for every path on which the task itself
     * cannot deliver: a task that never starts because a predecessor's
     * native call never returned, a native generation that ignores the
     * cancel flag, a native load that never returns. It is phase-aware
     * (see {@link LocalRequestHandle}): it never shortens the cooperative
     * deadlines — the load keeps its generous bound and generation keeps
     * the inference timeout, which the in-task timer enforces first via
     * the cancel flag — it only guarantees that SOME deadline resolves
     * every request, exactly once, and un-wedges the queue behind it.
     */
    private void armLocalWatchdog(final LocalRequestHandle handle) {
        scheduleLocalWatchdogCheck(handle);
    }

    private void scheduleLocalWatchdogCheck(final LocalRequestHandle handle) {
        long delayMs = Math.max(0L,
                handle.phaseDeadlineMs - System.currentTimeMillis());
        handle.watchdogFuture = LOCAL_LLM_TIMEOUT_SCHEDULER.schedule(
                () -> onLocalWatchdogFired(handle), delayMs, TimeUnit.MILLISECONDS);
    }

    private void onLocalWatchdogFired(final LocalRequestHandle handle) {
        if (handle.phase == LocalRequestHandle.PHASE_DONE) return;
        long now = System.currentTimeMillis();
        if (now < handle.phaseDeadlineMs) {
            // The request changed phase since this check was scheduled
            // (it started, or reached generation): re-check at the new
            // phase's own deadline instead of acting on the stale one.
            scheduleLocalWatchdogCheck(handle);
            return;
        }
        if (handle.phase == LocalRequestHandle.PHASE_QUEUED) {
            LocalRequestHandle active = LOCAL_WORK_QUEUE.activeHandle();
            boolean queueProgressing = active != null && active != handle
                    && now - handle.submitTimeMs < LOCAL_LOAD_WATCHDOG_MS;
            if (queueProgressing) {
                // A predecessor is legitimately busy (a long load is not
                // budgeted by the inference timeout): wait another round.
                // The predecessor's own watchdog resolves it if it is the
                // stuck one, which advances the queue to this request.
                handle.phaseDeadlineMs = now + handle.timeoutMs;
                scheduleLocalWatchdogCheck(handle);
                return;
            }
        }
        // The phase deadline passed with no delivery: ask the engine to
        // stop cooperatively first (the same cancel the in-task timer
        // issues), then resolve the request from here. If the task body
        // delivers at the same moment, tryDeliver lets exactly one side
        // through; only the side that delivered retires the queue slot.
        handle.cancel();
        if (deliverLocalFallbackOrError(handle, handle.fallbackText, handle.callback,
                handle.forceRequest, "Local post-processing cancelled or timed out")) {
            LOCAL_WORK_QUEUE.abandon(handle);
        }
    }

    /** Stage entry point for {@link LocalLlmRefinementStage}. */
    void runLocalLlmRequest(final String rawText, final DictationContext context,
                            final PostProcessCallback callback,
                            final boolean forceRequest) {
        final LocalRequestHandle handle = new LocalRequestHandle(
                localRunner, callback, forceRequest, rawText, localTimeoutMs);
        LOCAL_REQUESTS.put(handle, owner != null ? owner : LOCAL_NO_OWNER);
        armLocalWatchdog(handle);

        LOCAL_WORK_QUEUE.submit(handle, () -> {
            handle.enterRunningPhase();
            ScheduledFuture<?> timeoutFuture = null;
            boolean scheduleUnload = false;
            DeviceMemoryPolicy.RamTier ramTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB;
            String fallbackText = rawText;
            try {
                final String appPackage = context != null ? context.getAppPackage() : "";
                // Same rule as the cloud path: always resolve through
                // getPromptBodyForApp so the active style context applies
                // on surfaces that dictate without an app package too.
                final String resolvedPrompt = settings.getPromptBodyForApp(appPackage);
                final String voiceEditPrompt = settings.getVoiceEditPrompt();
                final boolean isVoiceEditMode = !forceRequest
                        && context != null
                        && !context.getSelectedText().isEmpty()
                        && (resolvedPrompt == null || !resolvedPrompt.contains("${selected_text}"))
                        && settings.isVoiceEditEnabled()
                        && voiceEditPrompt != null
                        && !voiceEditPrompt.trim().isEmpty();

                final NeuroSymbolicHarness.PreResult pre = NeuroSymbolicHarness.preProcess(
                        rawText, context, isVoiceEditMode);
                fallbackText = forceRequest ? rawText : pre.deterministicFallbackText;
                handle.fallbackText = fallbackText;

                idleUnloadCoordinator.cancelPending();

                if (handle.cancelled.get()) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            "Local post-processing cancelled");
                    return;
                }
                if (validator != null && !validator.getAsBoolean()) return;
                if (!forceRequest && !settings.isPostProcessSwitchedOn()) {
                    deliverLocalSuccess(handle, callback, fallbackText);
                    return;
                }
                if (!forceRequest && !isVoiceEditMode
                        && NeuroSymbolicHarness.exceedsLlmRefinementBudget(pre.cleanedText)) {
                    // Conservative refinement for long dictations: beyond
                    // the harness budget the generation cap forces the
                    // small local model to compress the dictation, the
                    // regime where it drops and moves whole sentences —
                    // so no LLM call at all, and the deterministic text
                    // (the same fallback every verification failure
                    // delivers) is the result. Voice-edit requests are
                    // exempt: their input is a selection, not a stream,
                    // and they bypass the faithfulness guards by design.
                    debugLog("Local LLM skipped: dictation above the refinement budget ("
                            + pre.cleanedText.length() + " chars, "
                            + NeuroSymbolicHarness.estimateTokens(pre.cleanedText)
                            + " tokens) — deterministic text delivered");
                    deliverLocalSuccess(handle, callback, fallbackText);
                    return;
                }
                if (!localRunner.isAvailable()) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            LOCAL_ENGINE_UNAVAILABLE_ERROR);
                    return;
                }
                String modelPath = settings.getLocalModelPath();
                if (modelPath == null || modelPath.trim().isEmpty()) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            MISSING_LOCAL_MODEL_ERROR);
                    return;
                }
                final String trimmedModelPath = modelPath.trim();

                ramTier = settings.getDeviceRamTier();
                long modelSizeBytes = modelSizeProvider.applyAsLong(trimmedModelPath);
                DeviceMemoryPolicy.ModelFit fit =
                        DeviceMemoryPolicy.evaluateModelFit(ramTier, modelSizeBytes);
                if (fit == DeviceMemoryPolicy.ModelFit.TOO_LARGE) {
                    debugLog("Local LLM skipped: model fit TOO_LARGE for tier " + ramTier);
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            LOCAL_MODEL_TOO_LARGE_ERROR);
                    return;
                }

                final String systemPrompt;
                final String userPrompt;
                final int maxTokens;
                final int contextSize;
                final java.util.List<LocalChunkJob> chunkJobs;
                final int configuredContextSize =
                        LocalLlmBridge.clampContextSize(settings.getLocalContextSize());
                if (forceRequest) {
                    // The local diagnostic must exercise the real dictation path:
                    // the same harness prompt a dictation builds, with the
                    // diagnostic text as its input — not the cloud rendering.
                    String diagnosticInstruction = "DIAGNOSTIC MODE: For this diagnostic "
                            + "request only, return exactly " + DIAGNOSTIC_MARKER
                            + " and nothing else.";
                    NeuroSymbolicHarness.LocalPrompt diagPrompt =
                            NeuroSymbolicHarness.buildLocalPrompt(
                                    diagnosticInstruction, false, rawText, context, false);
                    systemPrompt = diagPrompt.systemPrompt;
                    userPrompt = diagPrompt.userPrompt;
                    maxTokens = 64;
                    contextSize = NeuroSymbolicHarness.contextSizeForFit(
                            configuredContextSize,
                            NeuroSymbolicHarness.estimatePromptTokens(systemPrompt, userPrompt),
                            maxTokens);
                    chunkJobs = null;
                } else {
                    String effectivePrompt = PromptTemplate.select(
                            resolvedPrompt, context, settings.isVoiceEditEnabled(), voiceEditPrompt);
                    boolean isDefaultBuiltIn = !isVoiceEditMode
                            && settings.isUsingDefaultBuiltInPromptForApp(appPackage);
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
                    final String dictationLanguage = settings.getDictationLanguage();
                    if (!isVoiceEditMode && !isDefaultBuiltIn) {
                        String localizedBody = LocalizedRefinementPrompts.presetBody(
                                dictationLanguage,
                                settings.getBuiltInProfileIdForApp(appPackage));
                        if (localizedBody != null) effectivePrompt = localizedBody;
                    }
                    NeuroSymbolicHarness.LocalPrompt localPrompt =
                            NeuroSymbolicHarness.buildLocalPrompt(
                                    effectivePrompt,
                                    isDefaultBuiltIn,
                                    pre.cleanedText,
                                    context,
                                    isVoiceEditMode,
                                    dictationLanguage);
                    systemPrompt = localPrompt.systemPrompt;
                    userPrompt = localPrompt.userPrompt;
                    maxTokens = DeviceMemoryPolicy.computeAdaptiveMaxTokens(
                            pre.cleanedText.length(),
                            isVoiceEditMode,
                            LocalLlmBridge.DEFAULT_MAX_TOKENS);
                    int promptTokens = NeuroSymbolicHarness.estimatePromptTokens(
                            systemPrompt, userPrompt);
                    int fittedContextSize = NeuroSymbolicHarness.contextSizeForFit(
                            configuredContextSize, promptTokens, maxTokens);
                    contextSize = fittedContextSize;
                    if (isVoiceEditMode || NeuroSymbolicHarness.promptFitsContext(
                            promptTokens, maxTokens, fittedContextSize)) {
                        chunkJobs = null;
                    } else {
                        // The whole dictation does not fit even at the context
                        // ceiling: generate it in chunks that provably fit,
                        // verify each chunk against its own invariants and
                        // concatenate. Voice-edit requests keep the single-shot
                        // path above (their input is a selection, not a stream).
                        chunkJobs = buildLocalChunkJobs(effectivePrompt, isDefaultBuiltIn,
                                pre, context, fittedContextSize, dictationLanguage);
                    }
                }

                final int threads = settings.getLocalThreads();

                if (handle.cancelled.get()) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            "Local post-processing cancelled");
                    return;
                }

                scheduleUnload = true;
                long loadStartNs = System.nanoTime();
                boolean loaded = localRunner.loadModel(trimmedModelPath, threads, contextSize);
                long loadMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - loadStartNs);
                if (!loaded) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            "Failed to load on-device GGUF model");
                    return;
                }
                if (handle.cancelled.get()) {
                    deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                            "Local post-processing cancelled");
                    return;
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
                handle.enterGeneratingPhase();
                timeoutFuture = LOCAL_LLM_TIMEOUT_SCHEDULER.schedule(
                        handle::cancel, localTimeoutMs, TimeUnit.MILLISECONDS);

                long genStartNs = System.nanoTime();
                final String finalDelivered;
                if (chunkJobs != null) {
                    StringBuilder assembled = new StringBuilder();
                    int chunkFallbacks = 0;
                    for (LocalChunkJob job : chunkJobs) {
                        if (handle.cancelled.get()) {
                            deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                                    "Local post-processing cancelled or timed out");
                            return;
                        }
                        String chunkGenerated = localRunner.generate(
                                job.prompt.systemPrompt, job.prompt.userPrompt, job.maxTokens);
                        if (handle.cancelled.get()) {
                            deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                                    "Local post-processing cancelled or timed out");
                            return;
                        }
                        NeuroSymbolicHarness.VerificationResult chunkVerified =
                                NeuroSymbolicHarness.postVerify(
                                        chunkGenerated, job.pre, job.context, false);
                        if (chunkVerified.verdict()
                                != NeuroSymbolicHarness.Verdict.ACCEPTED) {
                            chunkFallbacks++;
                        }
                        if (assembled.length() > 0) assembled.append(job.separatorBefore);
                        assembled.append(chunkVerified.finalText());
                    }
                    long genMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - genStartNs);
                    infoLog("local_llm completed (chunked): loadMs=" + loadMs
                            + ", genMs=" + genMs
                            + ", chunks=" + chunkJobs.size()
                            + ", chunkFallbacks=" + chunkFallbacks
                            + ", ctx=" + contextSize
                            + ", tier=" + ramTier);
                    finalDelivered = assembled.toString();
                } else {
                    String generated = localRunner.generate(systemPrompt, userPrompt, maxTokens);
                    long genMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - genStartNs);
                    if (handle.cancelled.get()) {
                        deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                                "Local post-processing cancelled or timed out");
                        return;
                    }

                    if (forceRequest) {
                        infoLog("local_llm diagnostic completed: loadMs=" + loadMs
                                + ", genMs=" + genMs + ", tier=" + ramTier);
                        String trimmed = generated != null ? generated.trim() : "";
                        if (trimmed.isEmpty()) {
                            deliverLocalFallbackOrError(handle, fallbackText, callback, true,
                                    "Empty response from on-device LLM");
                            return;
                        }
                        deliverLocalSuccess(handle, callback, trimmed);
                        return;
                    }

                    NeuroSymbolicHarness.VerificationResult verified =
                            NeuroSymbolicHarness.postVerify(generated, pre, context, isVoiceEditMode);
                    infoLog("local_llm completed: loadMs=" + loadMs
                            + ", genMs=" + genMs
                            + ", verdict=" + verified.verdict()
                            + ", ctx=" + contextSize
                            + ", tier=" + ramTier);
                    finalDelivered = verified.finalText();
                }
                final boolean switchedOn = settings.isPostProcessSwitchedOn();
                deliverLocalSuccess(handle, callback,
                        switchedOn ? finalDelivered : fallbackText);
            } catch (Exception e) {
                debugLog("Local LLM post-processing failed: " + e.getClass().getSimpleName());
                deliverLocalFallbackOrError(handle, fallbackText, callback, forceRequest,
                        "On-device LLM failed");
            } finally {
                if (timeoutFuture != null) timeoutFuture.cancel(false);
                ScheduledFuture<?> watchdog = handle.watchdogFuture;
                if (watchdog != null) watchdog.cancel(false);
                LOCAL_REQUESTS.remove(handle);
                // An abandoned task (the watchdog resolved it and retired
                // its executor) must not schedule the idle unload: the
                // request that replaced it may be using the model now.
                if (scheduleUnload && !handle.abandoned.get()) {
                    long unloadDelay = idleUnloadDelayOverrideMs >= 0L
                            ? idleUnloadDelayOverrideMs
                            : DeviceMemoryPolicy.effectiveIdleUnloadDelayMs(
                                    settings.getIdleUnloadPreference(), ramTier);
                    // A negative delay is the NEVER choice: no idle
                    // unload is scheduled. The trim, provider-switch
                    // and model-removal unloads are separate paths and
                    // still apply.
                    if (unloadDelay >= 0L) {
                        idleUnloadCoordinator.scheduleUnload(localRunner, unloadDelay);
                    }
                }
            }
        });
    }

    /** Delivers a successful local result, claiming the request's single
     *  delivery: if the watchdog already resolved the request, this is a
     *  no-op. Returns whether this call delivered. */
    private boolean deliverLocalSuccess(LocalRequestHandle handle,
                                        PostProcessCallback callback, String text) {
        if (!handle.tryDeliver()) return false;
        dispatchToUi(() -> callback.onSuccess(text));
        return true;
    }

    /** Delivers the local fallback (the raw/deterministic text) or, for a
     *  forced diagnostic request, the error — claiming the request's
     *  single delivery exactly as {@link #deliverLocalSuccess} does.
     *  Returns whether this call delivered. */
    private boolean deliverLocalFallbackOrError(LocalRequestHandle handle, String rawText,
                                                PostProcessCallback callback,
                                                boolean forceRequest, String error) {
        if (!handle.tryDeliver()) return false;
        if (forceRequest) {
            dispatchToUi(() -> callback.onError(error));
        } else {
            dispatchToUi(() -> callback.onSuccess(rawText));
        }
        return true;
    }

    private static String readBoundedResponseBody(okhttp3.ResponseBody body) throws IOException {
        if (body == null) throw new IOException("Empty response body");
        java.io.InputStream in = body.byteStream();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        int read;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > MAX_RESPONSE_BODY_BYTES) {
                throw new IOException("Response body exceeds " + MAX_RESPONSE_BODY_BYTES + " bytes");
            }
            out.write(buffer, 0, read);
        }
        java.nio.charset.Charset charset = java.nio.charset.StandardCharsets.UTF_8;
        okhttp3.MediaType contentType = body.contentType();
        if (contentType != null) {
            java.nio.charset.Charset parsed = contentType.charset(charset);
            if (parsed != null) charset = parsed;
        }
        return new String(out.toByteArray(), charset);
    }

    private static String describeHttpError(Response response) throws IOException {
        int code = response.code();
        String message = HttpErrorText.statusMessage(code);

        if (BuildConfig.DEBUG && response.body() != null) {
            try {
                String body = readBoundedResponseBody(response.body());
                String providerMessage = extractProviderErrorMessage(body);
                message = HttpErrorText.withDetail(message, providerMessage);
            } catch (IOException e) {
                debugLog("Could not read provider error body: "
                        + e.getClass().getSimpleName());
            }
        }
        return HttpErrorText.format(code, message);
    }

    private static String extractProviderErrorMessage(String body) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            JSONObject root = new JSONObject(body);
            JSONObject error = root.optJSONObject("error");
            String message = error != null ? error.optString("message", "") : "";
            return CredentialRedaction.redact(message);
        } catch (Exception ignored) {
            return "";
        }
    }

    private static void infoLog(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
        }
    }

    private static void debugLog(String message) {
        if (!BuildConfig.DEBUG) return;
        try {
            Log.d(TAG, message);
        } catch (Throwable ignored) {
        }
    }

    private java.util.concurrent.Executor continuationExecutor() {
        return uiHandler != null ? PP_PREP_EXECUTOR : Runnable::run;
    }

    private void dispatchToUi(Runnable action) {
        Runnable guarded = () -> {
            if (validator != null && !validator.getAsBoolean()) return;
            action.run();
        };
        if (uiHandler != null) {
            uiHandler.post(guarded);
        } else {
            guarded.run();
        }
    }

    public void fetchModels(final ModelsCallback callback) {
        runPrep(() -> startFetchModels(callback));
    }

    private void startFetchModels(final ModelsCallback callback) {
        if (validator != null && !validator.getAsBoolean()) return;
        // The model list belongs to the cloud stage; the local stage has
        // no remote list to fetch. The provider-to-backend mapping is the
        // resolver's, here as everywhere else.
        if (RefinementStages.resolve(settings.getProviderId()).kind()
                == RefinementStage.Kind.LOCAL_LLM) {
            dispatchToUi(() -> callback.onError(MISSING_LOCAL_MODEL_ERROR));
            return;
        }
        final String resolvedModelsUrl = ProviderEndpoint.models(
                settings.getEffectiveApiUrl());

        settings.readApiKey(continuationExecutor(), credential -> {
            if (validator != null && !validator.getAsBoolean()) return;
            String apiKey = credential != null ? credential.key() : "";
            boolean unreadable = credential != null
                    && credential.status() == ApiKeyRead.Status.UNREADABLE;
            if (apiKey.trim().isEmpty()) {
                dispatchToUi(() -> callback.onError(unreadable
                        ? UNREADABLE_API_KEY_ERROR : MISSING_API_KEY_ERROR));
                return;
            }
            runFetchModels(resolvedModelsUrl, callback, apiKey);
        });
    }

    private void runFetchModels(final String modelsUrl, final ModelsCallback callback,
                                final String apiKey) {
        final Request request;
        try {
            Request.Builder requestBuilder = new Request.Builder().url(modelsUrl).get();
            if (apiKey != null && !apiKey.isEmpty()) requestBuilder.addHeader("Authorization", "Bearer " + apiKey);
            request = requestBuilder.build();
        } catch (Exception e) {
            debugLog("Failed to create model-list request: " + e.getClass().getSimpleName());
            dispatchToUi(() -> callback.onError("Invalid provider URL"));
            return;
        }

        Call call = getSharedClient().newCall(request);
        CallRegistry.register(call, owner);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                CallRegistry.unregister(call);
                String message = e.getMessage() != null ? e.getMessage() : "Request failed";
                dispatchToUi(() -> callback.onError(message));
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException {
                CallRegistry.unregister(call);
                try (Response responseResource = response) {
                    ResponseBody body = successfulBody(responseResource, callback::onError);
                    if (body == null) return;
                    try {
                        String data = readBoundedResponseBody(body);
                        JSONObject json = new JSONObject(data);
                        JSONArray array = json.getJSONArray("data");
                        java.util.List<String> models = new java.util.ArrayList<>();
                        for (int i = 0; i < array.length(); i++) models.add(array.getJSONObject(i).getString("id"));
                        Collections.sort(models);
                        dispatchToUi(() -> callback.onSuccess(models));
                    } catch (Exception e) {
                        debugLog("Failed to parse model list: " + e.getClass().getSimpleName());
                        dispatchToUi(() -> callback.onError("Invalid model-list response"));
                    }
                }
            }
        });
    }

    private ResponseBody successfulBody(Response response, java.util.function.Consumer<String> onError)
            throws IOException {
        if (!response.isSuccessful()) {
            String error = describeHttpError(response);
            debugLog(error);
            dispatchToUi(() -> onError.accept(error));
            return null;
        }
        ResponseBody body = response.body();
        if (body == null) dispatchToUi(() -> onError.accept("Empty response body"));
        return body;
    }

    public interface PostProcessCallback {
        void onSuccess(String refinedText);
        void onError(String error);
    }

    public interface ModelsCallback {
        void onSuccess(java.util.List<String> models);
        void onError(String error);
    }

    static final class CallRegistry {
        private static final Map<Call, Object> OWNERS = new ConcurrentHashMap<>();
        private static final Object NO_OWNER = new Object();

        private CallRegistry() {
        }

        static void register(Call call, Object owner) {
            if (call != null) OWNERS.put(call, owner != null ? owner : NO_OWNER);
        }

        static void unregister(Call call) {
            if (call != null) OWNERS.remove(call);
        }

        static void cancelAll() {
            for (Call call : OWNERS.keySet()) if (!call.isCanceled()) call.cancel();
        }

        static void cancelAllForOwner(Object owner) {
            if (owner == null) return;
            for (Map.Entry<Call, Object> entry : OWNERS.entrySet()) {
                if (entry.getValue() == owner) cancelQuietly(entry.getKey());
            }
        }

        private static void cancelQuietly(Call call) {
            if (!call.isCanceled()) call.cancel();
        }
    }
}
