package com.marodriguezd.auratranscribe

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.ThinkingConfig
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.runBlocking

/**
 * The LiteRT-LM engine behind the local-LLM seam (piece M2), the
 * counterpart of [LocalLlmBridge] for `.litertlm` models. The two
 * engines coexist behind [PostProcessor.LocalLlmRunner] —
 * [LocalLlmRouter] routes by model file — until M4 retires the
 * llama.cpp path.
 *
 * Runtime facts this class is built on, verified against the pinned
 * 0.20.1 artifact itself (AAR + sources, M2): the class/member names
 * are the AAR's, not the web guide's — the Flow entry point is
 * `sendMessageAsync` (the guide's `sendMessageStream` does not exist
 * in 0.20.1); `Backend.CPU` takes the thread count as `threadCount`
 * (`numOfThreads` is deprecated); the sampler is intrinsically top-k;
 * thinking is a native [ThinkingConfig] (enabled flag + token
 * budget); and the runtime can report its own generation counters
 * through the experimental `Conversation.getBenchmarkInfo()`.
 *
 * Threading follows the runtime's own mandate (and the vendored
 * litert-lm skill's): one single-thread executor owns the [Engine]
 * and every [Conversation] — creation, streaming, cancellation and
 * closing all run on it. The seam's calls are synchronous, so the
 * caller's thread blocks on the owner task; that thread is always
 * one of PostProcessor's own executors, never the owner itself and
 * never the main thread. The one exception is [cancel], which the
 * runtime's own sample also issues across threads: it only calls
 * `cancelProcess()` on the live conversation.
 */
@OptIn(ExperimentalApi::class)
class LiteRtLlmBridge private constructor() {

    companion object {
        private const val TAG = "LiteRtLlmBridge"
        private const val MODEL_EXTENSION = ".litertlm"

        /** Whether this bridge serves the given model file: the
         *  router's whole dispatch rule. */
        fun isLiteRtModel(modelPath: String?): Boolean =
            modelPath != null &&
                modelPath.trim().endsWith(MODEL_EXTENSION, ignoreCase = true)

        private val OWNER_EXECUTOR = Executors.newSingleThreadExecutor { runnable ->
            val thread = Thread(runnable, "litert-llm")
            thread.isDaemon = true
            thread
        }

        // Owner-thread state: written only on the owner thread, read
        // from caller threads for the cheap state checks, hence
        // volatile. The engine reference is stored only AFTER
        // initialize() returns — closing an engine whose initialize
        // threw is itself an error in this runtime.
        @Volatile
        private var engine: Engine? = null

        @Volatile
        private var loadedPath: String? = null

        @Volatile
        private var loadedSettings: LiteRtEngineSettings? = null

        @Volatile
        private var loadedModelBytes: Long = 0L

        @Volatile
        private var gpuBacked: Boolean = false

        @Volatile
        private var activeConversation: Conversation? = null

        @Volatile
        private var lastStats: String? = null

        /**
         * Whether the LiteRT-LM runtime is on the classpath. The AAR
         * is a compiled dependency, so this is true in every built
         * app; the probe exists so a future build that strips the
         * runtime reports unavailable instead of failing at load.
         * Whether a given model actually loads is [loadModel]'s
         * answer, as with the native bridge.
         */
        @JvmStatic
        fun isAvailable(): Boolean {
            return try {
                Class.forName("com.google.ai.edge.litertlm.Engine")
                true
            } catch (ignored: Throwable) {
                false
            }
        }

        @JvmStatic
        fun loadModel(modelPath: String?, threads: Int, contextSize: Int): Boolean {
            val path = modelPath?.trim()?.takeIf { it.isNotEmpty() } ?: return false
            if (!isLiteRtModel(path)) return false
            val settings = LiteRtEngineSettings.forLoad(threads, contextSize)
            return submit(Callable { loadOnOwner(path, settings) }) ?: false
        }

        /**
         * One stateless turn: a fresh conversation per call, as the
         * seam's contract is (system prompt, user prompt) → reply
         * with no history between dictations — a resident
         * conversation would accumulate every dictation's turns and
         * the runtime has a known state-leak report between
         * conversations (M1 file §5). Returns the reply text, or
         * null on any failure; the seam's caller turns null into its
         * deterministic fallback, exactly as on the GGUF path.
         */
        @JvmStatic
        fun generate(systemPrompt: String?, userPrompt: String?, maxTokens: Int): String? {
            if (userPrompt.isNullOrEmpty()) return null
            val cappedTokens = LocalLlmBridge.clampMaxTokens(maxTokens)
            return submit(
                Callable { generateOnOwner(systemPrompt ?: "", userPrompt, cappedTokens) }
            )
        }

        /** The last completed generation's measurements, in the
         *  native engine's key=value shape ([LiteRtGenerationStats]);
         *  null when this engine has not generated in this process. */
        @JvmStatic
        fun lastGenerationStats(): String? = lastStats

        @JvmStatic
        fun cancel() {
            val conversation = activeConversation ?: return
            try {
                conversation.cancelProcess()
            } catch (ignored: Throwable) {
                // Not alive or already closed: nothing to cancel.
            }
        }

        @JvmStatic
        fun unload() {
            submit(Callable { closeOnOwner(); true })
        }

        @JvmStatic
        fun unloadIfLoaded() {
            if (engine == null) return
            unload()
        }

        @JvmStatic
        fun isEngineLoadedForTest(): Boolean = engine != null

        // ---- owner-thread internals ----

        private fun loadOnOwner(path: String, requested: LiteRtEngineSettings): Boolean {
            val current = engine
            val loaded = loadedSettings
            if (current != null && current.isInitialized() && loadedPath == path &&
                loaded != null && loaded.backend == requested.backend &&
                loaded.threadCount == requested.threadCount &&
                requested.maxNumTokens <= loaded.maxNumTokens
            ) {
                // Already resident with a window at least as large
                // as this request's fitted context: the seam refits
                // the context per request (NeuroSymbolicHarness), and
                // recreating the engine for every smaller fit would
                // cost seconds per dictation. A larger fit than the
                // resident window falls through and reloads — the
                // window only ever grows, up to the clamped ceiling.
                return true
            }
            closeOnOwner()
            val file = File(path)
            if (!file.isFile) {
                Log.w(TAG, "LiteRT-LM model file not found: $path")
                return false
            }
            val candidates: List<Backend> = when (requested.backend) {
                LiteRtEngineSettings.BackendPreference.GPU ->
                    listOf(
                        Backend.GPU(),
                        Backend.CPU(threadCount = requested.threadCount)
                    )
                LiteRtEngineSettings.BackendPreference.CPU ->
                    listOf(Backend.CPU(threadCount = requested.threadCount))
            }
            for (backend in candidates) {
                try {
                    val created = Engine(
                        EngineConfig(
                            modelPath = path,
                            backend = backend,
                            maxNumTokens = requested.maxNumTokens,
                            cacheDir = LiteRtEngineSettings.cacheDirFor(path)
                        )
                    )
                    created.initialize()
                    engine = created
                    loadedPath = path
                    loadedSettings = requested
                    loadedModelBytes = file.length()
                    gpuBacked = backend is Backend.GPU
                    return true
                } catch (t: Throwable) {
                    Log.w(TAG, "LiteRT-LM init failed on " + backend.name + ": " + t.message)
                }
            }
            return false
        }

        private fun generateOnOwner(
            systemPrompt: String,
            userPrompt: String,
            maxTokens: Int
        ): String? {
            val activeEngine = engine ?: return null
            val settings = loadedSettings ?: LiteRtEngineSettings.DEFAULT
            val conversation = try {
                activeEngine.createConversation(
                    ConversationConfig(
                        systemInstruction =
                            systemPrompt.takeIf { it.isNotEmpty() }?.let { Contents.of(it) },
                        samplerConfig = SamplerConfig(
                            topK = settings.topK,
                            topP = settings.topP,
                            temperature = settings.temperature
                        )
                    )
                )
            } catch (t: Throwable) {
                Log.w(TAG, "LiteRT-LM createConversation failed: " + t.message)
                return null
            }
            activeConversation = conversation
            val startedNs = System.nanoTime()
            val text = StringBuilder()
            var chunks = 0
            var failure: Throwable? = null
            try {
                runBlocking {
                    conversation.sendMessageAsync(
                        userPrompt,
                        extraContext = settings.thinkingExtraContext(),
                        maxOutputToken = maxTokens,
                        thinkingConfig = ThinkingConfig(
                            enableThinking = settings.thinkingEnabled,
                            thinkingTokenBudget = settings.thinkingBudgetTokens
                        )
                    ).collect { message ->
                        text.append(message.toString())
                        chunks++
                    }
                }
            } catch (t: Throwable) {
                failure = t
            }
            val wallMs = (System.nanoTime() - startedNs) / 1_000_000L
            activeConversation = null
            if (failure != null) {
                Log.w(TAG, "LiteRT-LM generation failed: " + failure.message)
                closeQuietly(conversation)
                return null
            }
            recordStats(conversation, chunks, wallMs)
            closeQuietly(conversation)
            return text.toString()
        }

        /** Records the completed generation's stats BEFORE the
         *  conversation closes (the benchmark counters need it
         *  alive). The runtime's own counters win; the own-clock /
         *  own-counting fallback covers a runtime that does not
         *  expose them for this generation. */
        private fun recordStats(conversation: Conversation, chunks: Int, wallMs: Long) {
            val stats = try {
                val info = conversation.getBenchmarkInfo()
                LiteRtGenerationStats.fromBenchmark(
                    decodeTokens = info.lastDecodeTokenCount,
                    prefillTokens = info.lastPrefillTokenCount,
                    decodeTokensPerSecond = info.lastDecodeTokensPerSecond,
                    wallMs = wallMs,
                    gpuBacked = gpuBacked,
                    modelBytes = loadedModelBytes
                )
            } catch (t: Throwable) {
                LiteRtGenerationStats.fromOwnCounting(
                    streamedChunks = chunks,
                    wallMs = wallMs,
                    gpuBacked = gpuBacked,
                    modelBytes = loadedModelBytes
                )
            }
            lastStats = stats.format()
        }

        private fun closeOnOwner() {
            activeConversation?.let { closeQuietly(it) }
            activeConversation = null
            val current = engine
            engine = null
            loadedPath = null
            loadedSettings = null
            loadedModelBytes = 0L
            gpuBacked = false
            if (current != null) {
                try {
                    current.close()
                } catch (t: Throwable) {
                    Log.w(TAG, "LiteRT-LM engine close failed: " + t.message)
                }
            }
        }

        private fun closeQuietly(conversation: Conversation) {
            try {
                conversation.close()
            } catch (t: Throwable) {
                Log.w(TAG, "LiteRT-LM conversation close failed: " + t.message)
            }
        }

        private fun <T> submit(task: Callable<T>): T? {
            return try {
                OWNER_EXECUTOR.submit(task).get()
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            } catch (e: ExecutionException) {
                Log.w(TAG, "LiteRT-LM owner task failed: " + e.cause?.message)
                null
            }
        }
    }
}
