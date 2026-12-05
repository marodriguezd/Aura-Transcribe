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

public class PostProcessor {
    private static final String TAG = "PostProcessor";
    private static final String DIAGNOSTIC_INPUT =
            "This is a diagnostic post-processing test.";
    private static final String DIAGNOSTIC_MARKER = "POSTPROCESS_DIAGNOSTIC_OK";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile(
            "\\$\\{(output|app_package|text_before|selected_text)\\}");
    public static final String CANCEL_ACTION = "dev.notune.transcribe.CANCEL_PP";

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
    private static final int CONNECT_TIMEOUT_SECONDS = 30;
    private static final int READ_TIMEOUT_SECONDS = 60;
    private static final int WRITE_TIMEOUT_SECONDS = 60;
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
                    }
                }, delayMs, TimeUnit.MILLISECONDS);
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

        default String getPromptBodyForApp(String appPackage) {
            return getActivePromptBody();
        }

        default boolean isVoiceEditEnabled() {
            return true;
        }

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
        for (LocalRequestHandle handle : LOCAL_REQUESTS.keySet()) {
            handle.cancel();
        }
    }

    public static void cancelAllFor(Object owner) {
        CallRegistry.cancelAllForOwner(owner);
        if (owner == null) return;
        for (Map.Entry<LocalRequestHandle, Object> entry : LOCAL_REQUESTS.entrySet()) {
            if (entry.getValue() == owner) {
                entry.getKey().cancel();
            }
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
            runLocalLlmRequest(rawText, safeContext, callback, forceRequest);
            return;
        }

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
            dispatchToUi(() -> callback.onError(credentialUnreadable
                    ? UNREADABLE_API_KEY_ERROR : MISSING_API_KEY_ERROR));
            return;
        }
        final String model = settings.getModelName();
        final RenderedMessages rendered = buildRenderedMessages(rawText, context, forceRequest);

        try {
            JSONObject json = new JSONObject();
            json.put("model", model);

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

                    try (Response responseResource = response) {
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
                debugLog("Could not read provider error body: "
                        + e.getClass().getSimpleName());
            }
        }
        return "API Error " + code + ": " + message;
    }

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

    private static void infoLog(String message) {
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
        }
    }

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

    private java.util.concurrent.Executor continuationExecutor() {
        return uiHandler != null ? PP_PREP_EXECUTOR : Runnable::run;
    }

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

    static final class CallRegistry {
        private static final Map<Call, Object> OWNERS = new ConcurrentHashMap<>();

        private CallRegistry() {
        }

        private static final Object NO_OWNER = new Object();

        static void register(Call call, Object owner) {
            if (call != null) OWNERS.put(call, owner != null ? owner : NO_OWNER);
        }

        static void unregister(Call call) {
            if (call != null) OWNERS.remove(call);
        }

        static void cancelAll() {
            for (Call call : OWNERS.keySet()) {
                if (!call.isCanceled()) call.cancel();
            }
        }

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
