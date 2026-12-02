package dev.notune.transcribe;

import android.os.Handler;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.ToLongFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.ConnectionPool;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * AI post-processing over an OpenAI-compatible /chat/completions endpoint.
 *
 * <p>The speech model owns the real-time experience: its partial hypotheses
 * remain visual-only and its final transcript arrives through
 * {@code onTextTranscribed}. Post-processing deliberately uses one complete
 * response request after that final transcript is available. This keeps the
 * editor atomic: it receives either the refined transcript once, or the raw
 * transcript once if the optional network step fails.</p>
 *
 * <p>A shared OkHttpClient reuses connections across dictations. In-flight
 * calls are tracked so they can be cancelled when the feature is disabled or
 * an owning Activity/Service is destroyed.</p>
 */
public class PostProcessor {
    private static final String TAG = "PostProcessor";
    private static final String DIAGNOSTIC_INPUT =
            "This is a diagnostic post-processing test.";
    private static final String DIAGNOSTIC_MARKER = "POSTPROCESS_DIAGNOSTIC_OK";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile(
            "\\$\\{(output|app_package|text_before|selected_text)\\}");

    /** Broadcast action used to cancel in-flight post-processing calls across components. */
    public static final String CANCEL_ACTION = "dev.notune.transcribe.CANCEL_PP";
    /** Stable callback error used by settings UI to show a localized fix. */
    public static final String MISSING_API_KEY_ERROR =
            "API key required; open post-processing settings";

    /**
     * Stable callback error for a credential that exists on disk but could not be
     * read (corrupt or tampered ciphertext, unavailable Keystore key, undecodable
     * legacy marker). Distinct from {@link #MISSING_API_KEY_ERROR} so callers
     * can tell "not configured" from "configured but unreadable"; no network
     * call is made in either case.
     */
    public static final String UNREADABLE_API_KEY_ERROR =
            "Stored API key could not be read; re-enter it in post-processing settings";

    /**
     * Stable callback error when the stored provider id does not match any
     * supported preset (for example a removed legacy provider).
     */
    public static final String UNAVAILABLE_PROVIDER_ERROR =
            "Selected post-processing provider is unavailable";

    /** Stable callback error when {@code local_llm} is selected without a valid GGUF model. */
    public static final String MISSING_LOCAL_MODEL_ERROR =
            "On-device GGUF model required; open post-processing settings";

    /** Stable callback error when {@code libaura_llm.so} is unavailable on this device. */
    public static final String LOCAL_ENGINE_UNAVAILABLE_ERROR =
            "On-device LLM engine is unavailable on this device";

    /** Stable callback error when the selected GGUF exceeds the device's RAM OOM threshold. */
    public static final String LOCAL_MODEL_TOO_LARGE_ERROR =
            "Selected GGUF model is too large for this device's RAM";

    /** Bounded timeout for a single on-device LLM inference request (30 seconds). */
    static final long LOCAL_INFERENCE_TIMEOUT_MS = 30_000L;

    /**
     * Timeouts for the shared production client: 30 s to reach a provider
     * (DNS + TLS on mobile networks) and 60 s to read/write the complete
     * non-streaming response, which for long transcripts on slow links can
     * legitimately take a while. Kept as named constants so the applied
     * values are asserted by the plain-JVM tests (the wall-clock durations
     * themselves are too long to wait out inside the harness).
     */
    private static final int CONNECT_TIMEOUT_SECONDS = 30;
    private static final int READ_TIMEOUT_SECONDS = 60;
    private static final int WRITE_TIMEOUT_SECONDS = 60;

    /**
     * Hard upper bound on a single post-processing response body. Refined
     * transcripts are short; a larger payload is either a misbehaving or
     * hostile endpoint and must never be buffered into memory (or committed to
     * the editor). The cap is enforced by streaming, never by trusting
     * {@code Content-Length}: exactly this many bytes succeed, one byte more
     * fails without using the partial data.
     */
    public static final int MAX_RESPONSE_BODY_BYTES = 1024 * 1024;

    private static volatile OkHttpClient sharedClient;
    private static final Object CLIENT_LOCK = new Object();

    private static final ExecutorService LOCAL_LLM_EXECUTOR =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "local-llm-exec");
                t.setDaemon(true);
                return t;
            });

    private static final ScheduledExecutorService LOCAL_LLM_TIMEOUT_SCHEDULER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "local-llm-timeout");
                t.setDaemon(true);
                return t;
            });

    private static final ScheduledExecutorService LOCAL_LLM_IDLE_UNLOAD_SCHEDULER =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "local-llm-idle-unload");
                t.setDaemon(true);
                return t;
            });

    private static final ExecutorService PP_PREP_EXECUTOR =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "pp-prep");
                t.setDaemon(true);
                return t;
            });

    /**
     * Coordinates idle auto-unloading of the native local LLM singleton.
     * Cancels any pending unload before each inference starts and schedules a
     * fresh unload when inference finishes, fails, or cancels.
     */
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
            if (runner == null) {
                return;
            }
            if (delayMs <= 0L) {
                cancelPending();
                try {
                    runner.unloadIfLoaded();
                } catch (Exception ignored) {
                    // Never crash worker thread during immediate post-inference unload.
                }
                return;
            }
            synchronized (lock) {
                final long expectedGen = ++generation;
                if (pending != null) {
                    pending.cancel(false);
                }
                pending = scheduler.schedule(() -> {
                    synchronized (lock) {
                        if (generation != expectedGen) {
                            return;
                        }
                        pending = null;
                    }
                    try {
                        runner.unloadIfLoaded();
                    } catch (Exception ignored) {
                        // Never crash daemon scheduler thread.
                    }
                }, delayMs, TimeUnit.MILLISECONDS);
            }
        }
    }

    private static final IdleUnloadCoordinator PRODUCTION_IDLE_UNLOAD =
            new IdleUnloadCoordinator(LOCAL_LLM_IDLE_UNLOAD_SCHEDULER);

    private static final ToLongFunction<String> PRODUCTION_MODEL_SIZE_PROVIDER =
            path -> path != null && !path.isEmpty() ? new File(path).length() : 0L;

    /**
     * Seam for on-device LLM execution: delegates to {@link LocalLlmBridge} in
     * production and can be faked in plain-JVM unit tests.
     */
    interface LocalLlmRunner {
        boolean isAvailable();
        boolean loadModel(String modelPath, int threads, int contextSize);
        String generate(String systemPrompt, String userPrompt, int maxTokens);
        void cancel();
        default void unloadIfLoaded() {
        }
    }

    private static final LocalLlmRunner PRODUCTION_LOCAL_RUNNER = new LocalLlmRunner() {
        @Override
        public boolean isAvailable() {
            return LocalLlmBridge.isNativeAvailable();
        }

        @Override
        public boolean loadModel(String modelPath, int threads, int contextSize) {
            return LocalLlmBridge.loadModel(modelPath, threads, contextSize);
        }

        @Override
        public String generate(String systemPrompt, String userPrompt, int maxTokens) {
            return LocalLlmBridge.generate(systemPrompt, userPrompt, maxTokens);
        }

        @Override
        public void cancel() {
            LocalLlmBridge.cancel();
        }

        @Override
        public void unloadIfLoaded() {
            LocalLlmBridge.unloadIfLoaded();
        }
    };

    private static final class LocalRequestHandle {
        final LocalLlmRunner runner;
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        LocalRequestHandle(LocalLlmRunner runner) {
            this.runner = runner;
        }

        void cancel() {
            if (cancelled.compareAndSet(false, true)) {
                runner.cancel();
            }
        }
    }

    private static final Map<LocalRequestHandle, Object> LOCAL_REQUESTS =
            new ConcurrentHashMap<>();
    private static final Object LOCAL_NO_OWNER = new Object();

    private final PostProcessorSettings settings;
    private final Handler uiHandler;
    private final BooleanSupplier validator;
    /**
     * The surface (Activity/Service) that owns this processor's calls.
     * Cancellation is scoped to the owner so destroying one surface never
     * cancels another surface's in-flight post-processing (P0.1).
     */
    private final Object owner;
    private final LocalLlmRunner localRunner;
    private final long localTimeoutMs;
    private final ToLongFunction<String> modelSizeProvider;
    private final IdleUnloadCoordinator idleUnloadCoordinator;
    private final long idleUnloadDelayOverrideMs;

    /** Creates a processor that delivers callbacks on the caller's thread. */
    public PostProcessor(SettingsManager settings) {
        this(settings, null, null, null);
    }

    /** Creates a processor that delivers callbacks on {@code uiHandler}. */
    public PostProcessor(SettingsManager settings, Handler uiHandler) {
        this(settings, uiHandler, null, null);
    }

    /**
     * Creates a processor that delivers callbacks on {@code uiHandler} only
     * while {@code validator} returns true.
     */
    public PostProcessor(SettingsManager settings, Handler uiHandler,
                         BooleanSupplier validator) {
        this(settings, uiHandler, validator, null);
    }

    /**
     * Creates a processor whose in-flight calls are owned by {@code owner}:
     * {@link #cancelAllFor(Object)} only cancels that owner's calls, so a
     * destroyed Activity/Service cannot interrupt another surface's request.
     */
    public PostProcessor(SettingsManager settings, Handler uiHandler,
                         BooleanSupplier validator, Object owner) {
        this((PostProcessorSettings) settings, uiHandler, validator, owner);
    }

    /**
     * Package-private seam for plain-JVM tests (P1.3): accepts any
     * {@link PostProcessorSettings} implementation, so the payload/fallback
     * contract of {@link #process} can be verified against a controlled
     * HTTP server without an Android Context.
     */
    PostProcessor(PostProcessorSettings settings, Handler uiHandler,
                  BooleanSupplier validator, Object owner) {
        this(settings, uiHandler, validator, owner,
                PRODUCTION_LOCAL_RUNNER, LOCAL_INFERENCE_TIMEOUT_MS);
    }

    /** Package-private seam for plain-JVM tests exercising the {@code local_llm} pipeline. */
    PostProcessor(PostProcessorSettings settings, Handler uiHandler,
                  BooleanSupplier validator, Object owner,
                  LocalLlmRunner localRunner, long localTimeoutMs) {
        this(settings, uiHandler, validator, owner, localRunner, localTimeoutMs,
                PRODUCTION_MODEL_SIZE_PROVIDER, PRODUCTION_IDLE_UNLOAD, -1L);
    }

    /** Full package-private seam for JVM tests covering model-size OOM guards & idle auto-unload. */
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

    /**
     * The settings surface {@link PostProcessor} reads. Implemented by
     * {@link SettingsManager} in production; a fake implements it in the
     * plain-JVM HTTP tests.
     */
    interface PostProcessorSettings {
        /**
         * Cheap switch state (the enabled marker plus whether the provider can run
         * at all in this build). Deliberately performs <b>no</b> credential I/O, so
         * it is safe to call from a UI thread and from the mid-flight re-checks.
         */
        boolean isPostProcessSwitchedOn();

        String getEffectiveApiUrl();

        /**
         * Ordered, off-main credential read (production: the credential lane). The
         * callback is invoked exactly once, on {@code callbackExecutor}, with a
         * non-null outcome whose {@code ABSENT}/{@code UNREADABLE} distinction the
         * caller must respect.
         */
        void readApiKey(java.util.concurrent.Executor callbackExecutor,
                        java.util.function.Consumer<ApiKeyRead> callback);

        String getModelName();

        String getActivePromptBody();

        /**
         * Resolves the prompt template for {@code appPackage} (per-app rule if
         * present and valid, otherwise {@link #getActivePromptBody()}).
         */
        default String getPromptBodyForApp(String appPackage) {
            return getActivePromptBody();
        }

        /**
         * Whether selection-aware Voice Edit Mode is enabled when
         * {@code selectedText} is non-empty and the resolved prompt does not
         * explicitly reference {@code ${selected_text}}.
         */
        default boolean isVoiceEditEnabled() {
            return true;
        }

        /**
         * Built-in Voice Edit Mode prompt template used when Voice Edit Mode
         * activates. Empty disables activation in plain-JVM fakes that do not
         * explicitly configure it.
         */
        default String getVoiceEditPrompt() {
            return "";
        }

        default String getProviderId() {
            return "custom";
        }

        default String getLocalModelPath() {
            return "";
        }

        default int getLocalThreads() {
            return DeviceMemoryPolicy.BASELINE_THREADS;
        }

        default int getLocalContextSize() {
            return DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE;
        }

        default DeviceMemoryPolicy.RamTier getDeviceRamTier() {
            return DeviceMemoryPolicy.RamTier.BASELINE_4GB;
        }

        default boolean isUsingDefaultBuiltInPromptForApp(String appPackage) {
            String body = getPromptBodyForApp(appPackage);
            return body == null || body.trim().isEmpty();
        }

        // "Configured" is deliberately no longer a method here: it depends on
        // the credential, which is only knowable through the ordered read above,
        // so the rule lives in one place — SettingsManager.resolvePostProcessEnabled
        // — and callers that need it combine isPostProcessSwitchedOn() with the
        // read's outcome.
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

    /**
     * Builds the production client: generous timeouts for real dictations
     * (30 s to connect, 60 s read/write for the complete response) and a
     * small connection pool so consecutive dictations reuse connections.
     *
     * <p>Package-private so the plain-JVM tests can assert the exact applied
     * values — the guarantee users actually get on device — without having
     * to wait for the 30 s/60 s wall-clock timeouts themselves.</p>
     */
    static OkHttpClient buildProductionClient() {
        return new OkHttpClient.Builder()
                .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .connectionPool(new ConnectionPool(5, 5, TimeUnit.MINUTES))
                .build();
    }

    /**
     * Test-only seam (plain-JVM harness): installs a client with test-scaled
     * timeouts so {@link #process} exercises the real OkHttp timeout path
     * (socket read timeout → {@code onFailure} → onError) without waiting for
     * the production 30 s/60 s values. Not for production use — restore with
     * {@link #resetSharedClientForTests()} (or leave null to recreate the
     * production client lazily).
     */
    static void setSharedClientForTests(OkHttpClient client) {
        sharedClient = client;
    }

    /** Test-only seam: restores lazy production-client creation. */
    static void resetSharedClientForTests() {
        sharedClient = null;
    }

    /** Returns {@code true} while at least one local LLM request is in flight. */
    static boolean hasInFlightLocalRequests() {
        return !LOCAL_REQUESTS.isEmpty();
    }

    /**
     * Cancels every in-flight OkHttp call created by any processor instance.
     * Reserved for real process-global shutdown events: the IME service being
     * destroyed and the "post-processing disabled" toggle, which also
     * broadcasts to the IME component.
     */
    public static void cancelAll() {
        CallRegistry.cancelAll();
        for (LocalRequestHandle handle : LOCAL_REQUESTS.keySet()) {
            handle.cancel();
        }
    }

    /**
     * Cancels only the in-flight calls owned by {@code owner} (by identity).
     * Used by surfaces on destroy/cancel so one surface's teardown never
     * cancels a legitimate request from another surface.
     */
    public static void cancelAllFor(Object owner) {
        CallRegistry.cancelAllForOwner(owner);
        if (owner == null) return;
        for (Map.Entry<LocalRequestHandle, Object> entry : LOCAL_REQUESTS.entrySet()) {
            if (entry.getValue() == owner) {
                entry.getKey().cancel();
            }
        }
    }

    /**
     * Sends exactly one non-streaming completion request for the final ASR
     * transcript. The callback receives either the complete refined response
     * or an error so each caller can deliver the raw transcript as fallback.
     */
    public void process(final String rawText, final PostProcessCallback callback) {
        process(rawText, DictationContext.EMPTY, callback);
    }

    /**
     * Sends exactly one non-streaming completion request for the final ASR
     * transcript with optional screen/cursor {@link DictationContext} available
     * to prompt template placeholders ({@code ${app_package}},
     * {@code ${text_before}}, {@code ${selected_text}}) alongside
     * {@code ${output}}.
     */
    public void process(final String rawText, final DictationContext context,
                        final PostProcessCallback callback) {
        processInternal(rawText, context != null ? context : DictationContext.EMPTY,
                callback, false);
    }

    /**
     * Runs the real configured endpoint with a fixed, non-user diagnostic
     * sentence. This deliberately bypasses the enabled marker so the settings
     * screen can distinguish "disabled" from "configured but broken" without
     * sending any user transcript.
     */
    public void testConnection(final PostProcessCallback callback) {
        processInternal(DIAGNOSTIC_INPUT, DictationContext.EMPTY, new PostProcessCallback() {
            @Override
            public void onSuccess(String refinedText) {
                if (DIAGNOSTIC_MARKER.equals(refinedText != null
                        ? refinedText.trim() : "")) {
                    callback.onSuccess(refinedText);
                } else {
                    callback.onError("Provider responded, but the diagnostic marker was not returned");
                }
            }

            @Override
            public void onError(String error) {
                callback.onError(error);
            }
        }, true);
    }

    private void processInternal(final String rawText, final DictationContext context,
                                 final PostProcessCallback callback, boolean forceRequest) {
        if (rawText == null || rawText.trim().isEmpty()) {
            dispatchToUi(() -> callback.onSuccess(rawText != null ? rawText : ""));
            return;
        }

        final DictationContext safeContext = context != null ? context : DictationContext.EMPTY;
        Runnable prepTask = () -> startProcessInternal(rawText, safeContext, callback, forceRequest);
        if (uiHandler != null) {
            PP_PREP_EXECUTOR.execute(prepTask);
        } else {
            prepTask.run();
        }
    }

    private void startProcessInternal(final String rawText, final DictationContext safeContext,
                                      final PostProcessCallback callback, boolean forceRequest) {
        if (validator != null && !validator.getAsBoolean()) return;

        if (SettingsManager.PROVIDER_LOCAL_LLM.equals(settings.getProviderId())) {
            // On-device LLM requires no API key and must never touch SecureCredentialStore.
            runLocalLlmRequest(rawText, safeContext, callback, forceRequest);
            return;
        }

        // One ordered credential read on the credential lane, and only then the
        // request. The gate used to be a synchronous credential read on the
        // caller's thread — the Android main thread for every UI surface — which
        // also paid for file I/O and a Keystore decrypt there. The read is queued
        // behind every pending mutation, the start-up legacy import included, so a
        // migration that has not finished yet is never mistaken for a missing
        // credential; and it is queued *before* the request, so no network call is
        // ever made with a credential from a different queue state.
        settings.readApiKey(continuationExecutor(), credential -> {
            // The read is asynchronous, so the owning surface can be destroyed
            // between the submission and its answer. Do not start a request whose
            // result could only be dropped: no credential, quota or battery spent on
            // a dead surface. (A destroy landing after this check is still covered by
            // cancelAllFor(owner) — the call is registered before it is enqueued.)
            if (validator != null && !validator.getAsBoolean()) return;
            boolean providerAvailable = SettingsManager.isProviderAvailable(settings.getProviderId());
            boolean usable = credential != null && credential.hasCredential();
            if (!forceRequest && !(settings.isPostProcessSwitchedOn() && providerAvailable && usable)) {
                // No usable credential, unavailable provider, or switch off: the
                // raw transcript wins, delivered exactly once.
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
     * Runs the request. Only ever called after the ordered credential read, on the
     * continuation executor — never with a credential gathered elsewhere.
     */
    private void runRequest(final String rawText, final DictationContext context,
                            final PostProcessCallback callback,
                            boolean forceRequest, final String apiKey,
                            final boolean credentialUnreadable) {
        if (!SettingsManager.isProviderAvailable(settings.getProviderId())) {
            dispatchToUi(() -> callback.onError(UNAVAILABLE_PROVIDER_ERROR));
            return;
        }

        final String completionUrl = buildCompletionUrl(settings.getEffectiveApiUrl());
        if (apiKey == null || apiKey.trim().isEmpty()) {
            // An upgraded installation can legitimately have lost the legacy
            // Keystore key, and an unreadable store is reported as UNREADABLE
            // rather than as "absent" by the read. Either way: fail before
            // touching the network so release builds do not look like a broken
            // provider and the raw transcript is delivered immediately by every
            // caller. The diagnostic button uses the same guard, so it never sends
            // an unauthenticated probe. Distinguish the two cases so a corrupt
            // store is not misreported as "not configured".
            dispatchToUi(() -> callback.onError(credentialUnreadable
                    ? UNREADABLE_API_KEY_ERROR : MISSING_API_KEY_ERROR));
            return;
        }
        final String model = settings.getModelName();
        final RenderedMessages rendered = buildRenderedMessages(rawText, context, forceRequest);

        try {
            JSONObject json = new JSONObject();
            json.put("model", model);
            // Be explicit: this is the single complete-response path. Some
            // OpenAI-compatible providers otherwise apply their own default.
            json.put("stream", false);

            JSONArray messages = new JSONArray();
            if (!rendered.systemPrompt.isEmpty()) {
                JSONObject systemMessage = new JSONObject();
                systemMessage.put("role", "system");
                systemMessage.put("content", rendered.systemPrompt);
                messages.put(systemMessage);
            }

            JSONObject userMessage = new JSONObject();
            userMessage.put("role", "user");
            // A ${output} prompt already contains the transcript in the system
            // message. Do not send it a second time: duplicate input makes some
            // providers echo the transcript instead of editing it.
            userMessage.put("content", rendered.userPrompt);
            messages.put(userMessage);
            json.put("messages", messages);

            RequestBody body = RequestBody.create(json.toString(), JSON);
            Request.Builder requestBuilder = new Request.Builder()
                    .url(completionUrl)
                    .addHeader("Accept", "application/json")
                    .post(body);
            if (apiKey != null && !apiKey.isEmpty()) {
                requestBuilder.addHeader("Authorization", "Bearer " + apiKey);
            }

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
                    // Always close responses, including HTTP errors and parse
                    // failures, so repeated dictations do not exhaust OkHttp.
                    try (Response responseResource = response) {
                        // If the user disabled post-processing while the request
                        // was in flight, the raw transcript wins. This is the cheap
                        // switch check on purpose: it runs on the HTTP thread but
                        // needs no credential I/O, and turning the switch off is
                        // what the settings screen persists alongside a deleted or
                        // unusable key.
                        if (!forceRequest && !settings.isPostProcessSwitchedOn()) {
                            dispatchToUi(() -> callback.onSuccess(rawText));
                            return;
                        }

                        if (!responseResource.isSuccessful()) {
                            String error = describeHttpError(responseResource);
                            debugLog(error);
                            dispatchToUi(() -> callback.onError(error));
                            return;
                        }

                        try {
                            if (responseResource.body() == null) {
                                dispatchToUi(() -> callback.onError("Empty response body"));
                                return;
                            }
                            String responseData = readBoundedResponseBody(responseResource.body());
                            JSONObject responseJson = new JSONObject(responseData);
                            JSONArray choices = responseJson.getJSONArray("choices");
                            if (choices.length() == 0) {
                                dispatchToUi(() -> callback.onError("Empty response from AI"));
                                return;
                            }

                            JSONObject message = choices.getJSONObject(0)
                                    .optJSONObject("message");
                            String resultText = message != null
                                    ? message.optString("content", "").trim()
                                    : "";
                            if (resultText.isEmpty()) {
                                dispatchToUi(() -> callback.onError("Empty response from AI"));
                            } else {
                                // Re-check on the UI thread immediately before delivery.
                                // If the user disabled PP after the HTTP thread parsed the
                                // response, the raw ASR transcript still wins.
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

    /**
     * Builds the {@code (systemPrompt, userPrompt)} pair using the shared
     * Phase 1 / Phase 3 pipeline (per-app prompt routing, Voice Edit Mode
     * precedence, single-pass placeholder substitution, and {@code ${output}}
     * single-injection guard). Used identically by cloud and {@code local_llm}.
     */
    private RenderedMessages buildRenderedMessages(String rawText, DictationContext context,
                                                   boolean forceRequest) {
        String resolvedPrompt = (context != null && !context.getAppPackage().isEmpty())
                ? settings.getPromptBodyForApp(context.getAppPackage())
                : settings.getActivePromptBody();
        String systemInstruction = resolveEffectivePrompt(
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
        String renderedSystem = renderPromptTemplate(activeSystemInstruction, rawText, context);
        String cleanSystem = renderedSystem != null ? renderedSystem.trim() : "";
        String userPrompt = injected
                ? "Apply the instructions to the transcript above."
                : rawText;
        return new RenderedMessages(cleanSystem, userPrompt);
    }

    /**
     * Runs on-device GGUF post-processing on {@link #LOCAL_LLM_EXECUTOR} wrapped
     * in {@link NeuroSymbolicHarness}, {@link DeviceMemoryPolicy} OOM guarding,
     * adaptive token budgeting, owner-scoped cancellation, bounded timeout, and
     * idle auto-unloading.
     */
    private void runLocalLlmRequest(final String rawText, final DictationContext context,
                                    final PostProcessCallback callback,
                                    final boolean forceRequest) {
        final LocalRequestHandle handle = new LocalRequestHandle(localRunner);
        LOCAL_REQUESTS.put(handle, owner != null ? owner : LOCAL_NO_OWNER);

        LOCAL_LLM_EXECUTOR.execute(() -> {
            ScheduledFuture<?> timeoutFuture = null;
            boolean scheduleUnload = false;
            DeviceMemoryPolicy.RamTier ramTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB;
            String fallbackText = rawText;
            try {
                final String appPackage = context != null ? context.getAppPackage() : "";
                final String resolvedPrompt = !appPackage.isEmpty()
                        ? settings.getPromptBodyForApp(appPackage)
                        : settings.getActivePromptBody();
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

                idleUnloadCoordinator.cancelPending();

                if (handle.cancelled.get()) {
                    deliverLocalFallbackOrError(fallbackText, callback, forceRequest,
                            "Local post-processing cancelled");
                    return;
                }
                if (validator != null && !validator.getAsBoolean()) {
                    return;
                }
                if (!forceRequest && !settings.isPostProcessSwitchedOn()) {
                    final String delivered = fallbackText;
                    dispatchToUi(() -> callback.onSuccess(delivered));
                    return;
                }
                if (!localRunner.isAvailable()) {
                    deliverLocalFallbackOrError(fallbackText, callback, forceRequest,
                            LOCAL_ENGINE_UNAVAILABLE_ERROR);
                    return;
                }
                String modelPath = settings.getLocalModelPath();
                if (modelPath == null || modelPath.trim().isEmpty()) {
                    deliverLocalFallbackOrError(fallbackText, callback, forceRequest,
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
                    deliverLocalFallbackOrError(fallbackText, callback, forceRequest,
                            LOCAL_MODEL_TOO_LARGE_ERROR);
                    return;
                }

                final String systemPrompt;
                final String userPrompt;
                final int maxTokens;
                if (forceRequest) {
                    RenderedMessages diag = buildRenderedMessages(rawText, context, true);
                    systemPrompt = diag.systemPrompt;
                    userPrompt = diag.userPrompt;
                    maxTokens = 64;
                } else {
                    String effectivePrompt = resolveEffectivePrompt(
                            resolvedPrompt, context, settings.isVoiceEditEnabled(), voiceEditPrompt);
                    boolean isDefaultBuiltIn = !isVoiceEditMode
                            && settings.isUsingDefaultBuiltInPromptForApp(appPackage);
                    NeuroSymbolicHarness.LocalPrompt localPrompt =
                            NeuroSymbolicHarness.buildLocalPrompt(
                                    effectivePrompt,
                                    isDefaultBuiltIn,
                                    pre.cleanedText,
                                    context,
                                    isVoiceEditMode);
                    systemPrompt = localPrompt.systemPrompt;
                    userPrompt = localPrompt.userPrompt;
                    maxTokens = DeviceMemoryPolicy.computeAdaptiveMaxTokens(
                            pre.cleanedText.length(),
                            isVoiceEditMode,
                            LocalLlmBridge.DEFAULT_MAX_TOKENS);
                }

                final int threads = settings.getLocalThreads();
                final int contextSize = settings.getLocalContextSize();

                timeoutFuture = LOCAL_LLM_TIMEOUT_SCHEDULER.schedule(
                        handle::cancel, localTimeoutMs, TimeUnit.MILLISECONDS);

                if (handle.cancelled.get()) {
                    deliverLocalFallbackOrError(fallbackText, callback, forceRequest,
                            "Local post-processing cancelled");
                    return;
                }

                scheduleUnload = true;
                long loadStartNs = System.nanoTime();
                boolean loaded = localRunner.loadModel(trimmedModelPath, threads, contextSize);
                long loadMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - loadStartNs);
                if (!loaded || handle.cancelled.get()) {
                    deliverLocalFallbackOrError(fallbackText, callback, forceRequest,
                            "Failed to load on-device GGUF model");
                    return;
                }

                long genStartNs = System.nanoTime();
                String generated = localRunner.generate(systemPrompt, userPrompt, maxTokens);
                long genMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - genStartNs);
                if (handle.cancelled.get()) {
                    deliverLocalFallbackOrError(fallbackText, callback, forceRequest,
                            "Local post-processing cancelled or timed out");
                    return;
                }

                if (forceRequest) {
                    infoLog("local_llm diagnostic completed: loadMs=" + loadMs
                            + ", genMs=" + genMs + ", tier=" + ramTier);
                    String trimmed = generated != null ? generated.trim() : "";
                    if (trimmed.isEmpty()) {
                        deliverLocalFallbackOrError(fallbackText, callback, true,
                                "Empty response from on-device LLM");
                        return;
                    }
                    dispatchToUi(() -> callback.onSuccess(trimmed));
                    return;
                }

                NeuroSymbolicHarness.VerificationResult verified =
                        NeuroSymbolicHarness.postVerify(generated, pre, context, isVoiceEditMode);
                infoLog("local_llm completed: loadMs=" + loadMs
                        + ", genMs=" + genMs
                        + ", verdict=" + verified.verdict()
                        + ", tier=" + ramTier);
                final String finalDelivered = verified.finalText();
                final String offFallback = fallbackText;
                final boolean switchedOn = settings.isPostProcessSwitchedOn();
                dispatchToUi(() -> callback.onSuccess(
                        switchedOn ? finalDelivered : offFallback));
            } catch (Exception e) {
                debugLog("Local LLM post-processing failed: " + e.getClass().getSimpleName());
                deliverLocalFallbackOrError(fallbackText, callback, forceRequest,
                        "On-device LLM failed");
            } finally {
                if (timeoutFuture != null) {
                    timeoutFuture.cancel(false);
                }
                LOCAL_REQUESTS.remove(handle);
                if (scheduleUnload) {
                    long unloadDelay = idleUnloadDelayOverrideMs >= 0L
                            ? idleUnloadDelayOverrideMs
                            : DeviceMemoryPolicy.idleUnloadDelayMs(ramTier);
                    idleUnloadCoordinator.scheduleUnload(localRunner, unloadDelay);
                }
            }
        });
    }

    private void deliverLocalFallbackOrError(String rawText, PostProcessCallback callback,
                                             boolean forceRequest, String error) {
        if (forceRequest) {
            dispatchToUi(() -> callback.onError(error));
        } else {
            dispatchToUi(() -> callback.onSuccess(rawText));
        }
    }

    /**
     * Resolves the final system prompt template according to Voice Edit Mode
     * precedence when {@code context.selectedText} is non-empty:
     * <ol>
     *   <li>If {@code resolvedPrompt} already contains {@code ${selected_text}},
     *       the user's resolved template always wins.</li>
     *   <li>Else if {@code voiceEditEnabled} is true and
     *       {@code voiceEditPrompt} is non-empty, use {@code voiceEditPrompt}.</li>
     *   <li>Otherwise keep {@code resolvedPrompt} unchanged.</li>
     * </ol>
     */
    static String resolveEffectivePrompt(String resolvedPrompt,
                                         DictationContext context,
                                         boolean voiceEditEnabled,
                                         String voiceEditPrompt) {
        if (context != null && !context.getSelectedText().isEmpty()) {
            if (resolvedPrompt != null && resolvedPrompt.contains("${selected_text}")) {
                return resolvedPrompt;
            }
            if (voiceEditEnabled && voiceEditPrompt != null && !voiceEditPrompt.trim().isEmpty()) {
                return voiceEditPrompt;
            }
        }
        return resolvedPrompt;
    }

    /**
     * Replaces supported prompt placeholders ({@code ${output}},
     * {@code ${app_package}}, {@code ${text_before}}, {@code ${selected_text}})
     * in a single left-to-right pass so values substituted from speech or screen
     * context are never re-expanded if they contain literal placeholder tokens.
     *
     * <p>Uses {@link StringBuffer} with {@link Matcher#appendReplacement} for
     * minSdk 26 compatibility ({@code StringBuilder} overloads require API 34+).</p>
     */
    static String renderPromptTemplate(String template, String rawText,
                                       DictationContext context) {
        if (template == null) return null;
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(template);
        if (!matcher.find()) {
            return template;
        }
        DictationContext safeContext = context != null ? context : DictationContext.EMPTY;
        String safeRawText = rawText != null ? rawText : "";
        StringBuffer out = new StringBuffer(template.length() + safeRawText.length());
        do {
            String key = matcher.group(1);
            String replacement;
            if ("output".equals(key)) {
                replacement = safeRawText;
            } else if ("app_package".equals(key)) {
                replacement = safeContext.getAppPackage();
            } else if ("text_before".equals(key)) {
                replacement = safeContext.getTextBeforeCursor();
            } else if ("selected_text".equals(key)) {
                replacement = safeContext.getSelectedText();
            } else {
                replacement = matcher.group(0);
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        } while (matcher.find());
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * Reads a response body into memory with a hard upper bound. Never trusts
     * {@code Content-Length}; streams the bytes and fails as soon as the cap is
     * exceeded, so an oversized (or chunked, length-less) payload is never
     * buffered in full and never reaches the parser/commit path. Exactly
     * {@link #MAX_RESPONSE_BODY_BYTES} bytes succeed; one byte more throws.
     */
    private static String readBoundedResponseBody(okhttp3.ResponseBody body) throws IOException {
        if (body == null) {
            throw new IOException("Empty response body");
        }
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

    /** Returns a release-safe explanation for common provider failures. */
    private static String describeHttpError(Response response) throws IOException {
        int code = response.code();
        String message;
        switch (code) {
            case 400:
                message = "bad request (check the model and provider)";
                break;
            case 401:
                message = "unauthorized (check the API key)";
                break;
            case 403:
                message = "forbidden (check the API key or account)";
                break;
            case 404:
                message = "endpoint or model not found";
                break;
            case 408:
                message = "provider timed out";
                break;
            case 429:
                message = "provider rate limit or quota exceeded";
                break;
            default:
                message = "provider rejected the request";
                break;
        }

        if (BuildConfig.DEBUG && response.body() != null) {
            try {
                String body = readBoundedResponseBody(response.body());
                String providerMessage = extractProviderErrorMessage(body);
                if (!providerMessage.isEmpty()) {
                    message += ": " + providerMessage;
                }
            } catch (IOException e) {
                // Preserve the callback contract even when an error body cannot
                // be read; never let diagnostics turn into a silent callback loss.
                debugLog("Could not read provider error body: "
                        + e.getClass().getSimpleName());
            }
        }
        return "API Error " + code + ": " + message;
    }

    /** Extracts only a short, sanitized provider message; never logs the body. */
    private static String extractProviderErrorMessage(String body) {
        if (body == null || body.trim().isEmpty()) return "";
        try {
            JSONObject root = new JSONObject(body);
            JSONObject error = root.optJSONObject("error");
            String message = error != null ? error.optString("message", "") : "";
            if (message == null || message.trim().isEmpty()) return "";
            message = message.replaceAll("\\s+", " ").trim();
            message = message.replaceAll("(?i)bearer\\s+\\S+", "Bearer [redacted]");
            message = message.replaceAll("(?i)sk-[A-Za-z0-9_-]+", "[redacted]");
            if (message.length() > 180) message = message.substring(0, 180) + "…";
            return message;
        } catch (Exception ignored) {
            return "";
        }
    }

    /** Logs privacy-safe operational telemetry (never user text or credentials). */
    private static void infoLog(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
        }
    }

    /** Keeps diagnostic details out of release logs, including transcript data. */
    private static void debugLog(String message) {
        if (BuildConfig.DEBUG) {
            try {
                Log.d(TAG, message);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String buildCompletionUrl(String configuredUrl) {
        String apiUrl = configuredUrl != null ? configuredUrl.trim() : "";
        while (apiUrl.endsWith("/")) {
            apiUrl = apiUrl.substring(0, apiUrl.length() - 1);
        }
        if (!apiUrl.endsWith("/chat/completions")) {
            apiUrl += "/chat/completions";
        }
        return apiUrl;
    }

    /**
     * Where the continuation after the ordered credential read runs.
     *
     * <p>With a UI handler (production): on {@link #PP_PREP_EXECUTOR} so reading
     * prompt profiles, app rules, model, and URL markers stays off the Android
     * main thread (final callbacks still deliver via {@link #dispatchToUi}).
     * Without one (plain-JVM tests): inline on the lane thread the read
     * completed on so test latches remain deterministic.</p>
     */
    private java.util.concurrent.Executor continuationExecutor() {
        return uiHandler != null ? PP_PREP_EXECUTOR : Runnable::run;
    }

    /** Runs {@code action} on the configured handler, if the owner is valid. */
    private void dispatchToUi(Runnable action) {
        if (uiHandler != null) {
            uiHandler.post(() -> {
                if (validator != null && !validator.getAsBoolean()) return;
                action.run();
            });
        } else {
            if (validator != null && !validator.getAsBoolean()) return;
            action.run();
        }
    }

    /** Fetches model IDs from the provider's OpenAI-compatible /models endpoint. */
    public void fetchModels(final ModelsCallback callback) {
        Runnable prepTask = () -> startFetchModels(callback);
        if (uiHandler != null) {
            PP_PREP_EXECUTOR.execute(prepTask);
        } else {
            prepTask.run();
        }
    }

    private void startFetchModels(final ModelsCallback callback) {
        if (validator != null && !validator.getAsBoolean()) return;
        if (SettingsManager.PROVIDER_LOCAL_LLM.equals(settings.getProviderId())) {
            dispatchToUi(() -> callback.onError(MISSING_LOCAL_MODEL_ERROR));
            return;
        }
        String baseUrl = settings.getEffectiveApiUrl() != null
                ? settings.getEffectiveApiUrl().trim() : "";
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        String modelsUrl = baseUrl;
        if (!modelsUrl.endsWith("/models")) {
            modelsUrl += "/models";
        }
        final String resolvedModelsUrl = modelsUrl;

        // Ordered credential read first: the list request must not be sent with a
        // credential read on the caller's thread, and must observe the same queue
        // state as the request it feeds.
        settings.readApiKey(continuationExecutor(), credential -> {
            // Same rule as processInternal: a dead surface does not get to spend a
            // model-list request either.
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

    /** Runs the model-list request; only called after the ordered credential read. */
    private void runFetchModels(final String modelsUrl, final ModelsCallback callback,
                                final String apiKey) {
        final Request request;
        try {
            Request.Builder requestBuilder = new Request.Builder().url(modelsUrl).get();
            if (apiKey != null && !apiKey.isEmpty()) {
                requestBuilder.addHeader("Authorization", "Bearer " + apiKey);
            }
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
                    if (!responseResource.isSuccessful()) {
                        String error = describeHttpError(responseResource);
                        debugLog(error);
                        dispatchToUi(() -> callback.onError(error));
                        return;
                    }
                    try {
                        if (responseResource.body() == null) {
                            dispatchToUi(() -> callback.onError("Empty response body"));
                            return;
                        }
                        String data = readBoundedResponseBody(responseResource.body());
                        JSONObject json = new JSONObject(data);
                        JSONArray array = json.getJSONArray("data");
                        java.util.List<String> models = new java.util.ArrayList<>();
                        for (int i = 0; i < array.length(); i++) {
                            models.add(array.getJSONObject(i).getString("id"));
                        }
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

    public interface PostProcessCallback {
        void onSuccess(String refinedText);
        void onError(String error);
    }

    public interface ModelsCallback {
        void onSuccess(java.util.List<String> models);
        void onError(String error);
    }

    /**
     * Registry of in-flight OkHttp calls and their owning surface.
     *
     * <p>Calls are keyed in a concurrent map so cancellation can be scoped:
     * {@link #cancelAll()} is the process-global shutdown path (feature
     * disabled, IME death), while {@link #cancelAllForOwner(Object)} only
     * cancels one owner's calls by identity — destroying the popup or the
     * settings screen must never interrupt a dictation from another surface.</p>
     *
     * <p>Kept as a separate, package-visible unit so the isolation semantics
     * are covered by plain-JVM tests (see CallRegistryTest) without touching
     * Android framework classes.</p>
     */
    static final class CallRegistry {
        private static final Map<Call, Object> OWNERS = new ConcurrentHashMap<>();

        private CallRegistry() {
        }

        /** Sentinel for ownerless calls: still globally cancellable, never
         *  matched by an owner-scoped cancel (ConcurrentHashMap forbids null
         *  values, and legacy constructors pass a null owner). */
        private static final Object NO_OWNER = new Object();

        static void register(Call call, Object owner) {
            if (call != null) OWNERS.put(call, owner != null ? owner : NO_OWNER);
        }

        static void unregister(Call call) {
            if (call != null) OWNERS.remove(call);
        }

        /** Cancels every registered call (global shutdown). */
        static void cancelAll() {
            for (Call call : OWNERS.keySet()) {
                if (!call.isCanceled()) call.cancel();
            }
        }

        /**
         * Cancels only the calls registered with exactly {@code owner}
         * (identity comparison — surfaces pass {@code this}).
         */
        static void cancelAllForOwner(Object owner) {
            if (owner == null) return;
            for (Map.Entry<Call, Object> entry : OWNERS.entrySet()) {
                if (entry.getValue() == owner) {
                    Call call = entry.getKey();
                    if (!call.isCanceled()) call.cancel();
                }
            }
        }
    }
}
