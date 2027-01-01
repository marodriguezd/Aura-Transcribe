package com.marodriguezd.auratranscribe;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import okhttp3.Dns;
import okhttp3.OkHttpClient;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Plain-JVM coverage for {@link PostProcessor#process(String, PostProcessCallback)}
 * against a controlled HTTP server (P1.3): exactly one non-streaming request
 * with {@code stream:false}, the transcript injected at most once, correct
 * handling of success/empty/HTTP-error responses and of the toggle-off
 * during-flight fallback to the raw transcript.
 *
 * <p>Since 2026-08-04 the harness also closes the two remaining network
 * scenarios that do not need hardware (P1.5): a real DNS failure against
 * the RFC 6761 reserved {@code .invalid} host, and a real OkHttp connect
 * timeout against the TEST-NET address {@code 192.0.2.1} with a
 * test-scaled client. Both exercise genuine network/OkHttp mechanisms on
 * the JVM and assert the caller-facing {@code onError} contract (the
 * surfaces then deliver the raw transcript).</p>
 *
 * <p>Uses the package-private {@link PostProcessor.PostProcessorSettings}
 * seam with a fake settings object, so no Android Context or framework
 * classes are involved — matching the Guantelette JVM-test harness.</p>
 *
 * <p><strong>Timeout coverage:</strong> the real OkHttp timeout path
 * (socket read timeout → {@code onFailure} → onError) is exercised with a
 * test-scaled client (100 ms read timeout against a stalled MockWebServer
 * body), and the production values (30 s connect, 60 s read/write) are
 * asserted via {@link PostProcessor#buildProductionClient()}. The wall-clock
 * durations themselves are <em>not</em> waited out here — a 60 s read
 * timeout would stall CI for a minute per run — so that part of the
 * guarantee stays with device/network smoke tests.</p>
 */
public class PostProcessorTest {

    private MockWebServer server;

    /** Fake settings source for the processor under test. */
    static class FakeSettings implements PostProcessor.PostProcessorSettings {
        boolean enabled = true;
        String url;
        String key = "test-key";
        String model = "test-model";
        String prompt = "";
        String defaultBuiltInBody = "";
        java.util.Map<String, String> appPrompts = new java.util.HashMap<>();
        boolean voiceEditEnabled = true;
        String voiceEditPrompt = "";
        String providerId = "custom";
        String dictationLanguage = null;
        String builtInProfileId = null;
        String localModelPath = "";
        int localThreads = DeviceMemoryPolicy.BASELINE_THREADS;
        int localContextSize = DeviceMemoryPolicy.BASELINE_CONTEXT_SIZE;
        DeviceMemoryPolicy.RamTier ramTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB;
        DeviceMemoryPolicy.IdleUnloadPreference idleUnloadPreference =
                DeviceMemoryPolicy.IdleUnloadPreference.UNSET;
        AtomicBoolean readApiKeyCalled = new AtomicBoolean(false);

        @Override
        public boolean isPostProcessSwitchedOn() {
            return enabled;
        }

        @Override
        public String getEffectiveApiUrl() {
            return url;
        }

        @Override
        public void readApiKey(java.util.concurrent.Executor callbackExecutor,
                               java.util.function.Consumer<ApiKeyRead> callback) {
            readApiKeyCalled.set(true);
            // Handed straight through the executor the processor passes in: the
            // ordering guarantee itself belongs to the credential lane
            // (SettingsManager), which CredentialOperationsTest drives with real
            // latches. Every assertion in this suite is about the request the
            // credential produces, not about the queue.
            callbackExecutor.execute(() -> callback.accept(ApiKeyRead.loaded(key)));
        }

        @Override
        public String getModelName() {
            return model;
        }

        @Override
        public String getActivePromptBody() {
            return prompt;
        }

        @Override
        public String getPromptBodyForApp(String appPackage) {
            if (appPackage != null && appPrompts.containsKey(appPackage)) {
                return appPrompts.get(appPackage);
            }
            return prompt;
        }

        @Override
        public boolean isUsingDefaultBuiltInPromptForApp(String appPackage) {
            // The fake's factory body is defaultBuiltInBody: the resolved
            // body counts as the default built-in only while unmodified.
            String body = getPromptBodyForApp(appPackage);
            return body != null && body.trim().equals(defaultBuiltInBody.trim());
        }

        @Override
        public String getDictationLanguage() {
            return dictationLanguage;
        }

        @Override
        public String getBuiltInProfileIdForApp(String appPackage) {
            return builtInProfileId;
        }

        @Override
        public boolean isVoiceEditEnabled() {
            return voiceEditEnabled;
        }

        @Override
        public String getVoiceEditPrompt() {
            return voiceEditPrompt;
        }

        @Override
        public String getProviderId() {
            return providerId;
        }

        @Override
        public String getLocalModelPath() {
            return localModelPath;
        }

        @Override
        public int getLocalThreads() {
            return localThreads;
        }

        @Override
        public int getLocalContextSize() {
            return localContextSize;
        }

        @Override
        public DeviceMemoryPolicy.RamTier getDeviceRamTier() {
            return ramTier;
        }

        @Override
        public DeviceMemoryPolicy.IdleUnloadPreference getIdleUnloadPreference() {
            return idleUnloadPreference;
        }
    }

    @Before
    public void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
    }

    @After
    public void tearDown() throws Exception {
        // Never leak a test-scaled client into the next test: restore the
        // lazy production client regardless of which test ran.
        PostProcessor.resetSharedClientForTests();
        server.close();
    }

    private static String completionJson(String content) {
        return "{\"choices\":[{\"message\":{\"content\":\"" + content + "\"}}]}";
    }

    private PostProcessor newProcessor(FakeSettings settings, Object owner) {
        return new PostProcessor(settings, null, null, owner);
    }

    @Test
    public void aMissingApiKeyNeverReachesTheNetwork() throws Exception {
        // Ordinary dictation path: the switch is on but the ordered credential read
        // finds no usable credential, so the raw transcript is delivered exactly
        // once and no request is made — what every surface did in its `else` branch.
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        settings.key = "";

        CountDownLatch raw = new CountDownLatch(1);
        AtomicReference<String> rawOutcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw",
                callback("ok:", "err:", rawOutcome, raw));

        assertTrue("the raw transcript must still be delivered", raw.await(2, TimeUnit.SECONDS));
        assertEquals("ok:raw", rawOutcome.get());
        assertEquals("a missing key must not make an HTTP request", null,
                server.takeRequest(200, TimeUnit.MILLISECONDS));

        // Forced path (the settings screen's diagnostic button): the same missing
        // credential is reported as an error before the network is touched, so the
        // screen can say "API key required" instead of looking like a broken
        // provider — and an unreadable store is reported the same way rather than as
        // a successful request.
        CountDownLatch failed = new CountDownLatch(1);
        AtomicReference<String> errorOutcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).testConnection(
                callback("ok:", "err:", errorOutcome, failed));

        assertTrue("the diagnostic must report the missing key",
                failed.await(2, TimeUnit.SECONDS));
        assertEquals("err:" + PostProcessor.MISSING_API_KEY_ERROR, errorOutcome.get());
        assertEquals("the diagnostic must not make an HTTP request either", null,
                server.takeRequest(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void singleNonStreamingRequestWithInjectedOutputOnce() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "Edit this: ${output}\nFix grammar.";

        // A delayed response keeps the request observable in-flight; the
        // server-side recording lets us assert the exact payload.
        server.enqueue(new MockResponse.Builder().bodyDelay(1, TimeUnit.SECONDS)
                .body(completionJson("texto refinado")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("hola mundo",
                new PostProcessor.PostProcessCallback() {
                    @Override
                    public void onSuccess(String refinedText) {
                        outcome.set("ok:" + refinedText);
                        done.countDown();
                    }

                    @Override
                    public void onError(String error) {
                        outcome.set("err:" + error);
                        done.countDown();
                    }
                });

        assertTrue("callback must fire", done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:texto refinado", outcome.get());

        RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(request);
        assertEquals("/v1/chat/completions", request.getTarget());
        assertEquals("Bearer test-key", request.getHeaders().get("Authorization"));

        JSONObject body = new JSONObject(request.getBody().utf8());
        assertFalse("stream must be explicitly false", body.getBoolean("stream"));
        assertEquals("test-model", body.getString("model"));

        JSONArray messages = body.getJSONArray("messages");
        assertEquals(2, messages.length());
        String system = messages.getJSONObject(0).getString("content");
        assertTrue("system prompt must embed the transcript at ${output}",
                system.contains("Edit this: hola mundo"));
        assertEquals("Apply the instructions to the transcript above.",
                messages.getJSONObject(1).getString("content"));

        // The raw transcript must appear exactly once in the whole payload
        // (in the system message), never duplicated as a user message.
        String full = body.toString();
        assertEquals(1, countOccurrences(full, "hola mundo"));
    }

    @Test
    public void cloudRequestCarriesTheSharedTemperatureAndNoLocalDirective() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        settings.prompt = "Just fix grammar.";
        server.enqueue(new MockResponse.Builder().body(completionJson("fixed")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw text",
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:fixed", outcome.get());

        RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(request);
        JSONObject body = new JSONObject(request.getBody().utf8());
        // One temperature standard on both refinement paths: the cloud
        // payload pins the same low value the local sampler uses,
        // instead of inheriting the provider's default.
        assertEquals(PostProcessor.CLOUD_TEMPERATURE,
                body.getDouble("temperature"), 0.0001);
        assertEquals(0.2, body.getDouble("temperature"), 0.0001);
        // The /no_think directive belongs to the local engine path
        // only; a cloud request must never carry it.
        assertFalse(body.toString().contains("/no_think"));
    }

    @Test
    public void withoutOutputMarkerTranscriptGoesAsUserMessage() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        settings.prompt = "Just fix grammar.";
        server.enqueue(new MockResponse.Builder().body(completionJson("fixed")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw text",
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:fixed", outcome.get());

        RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
        JSONObject body = new JSONObject(request.getBody().utf8());
        JSONArray messages = body.getJSONArray("messages");
        assertEquals("raw text", messages.getJSONObject(messages.length() - 1).getString("content"));
    }

    @Test
    public void emptyResultTextReportsError() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().body(completionJson("   ")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw", callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("err:Empty response from AI", outcome.get());
    }

    @Test
    public void nullContentReportsEmptyResponseInsteadOfParseFailure() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().body(
                "{\"choices\":[{\"message\":{\"content\":null}}]}").build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw", callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("err:Empty response from AI", outcome.get());
    }

    @Test
    public void diagnosticConnectionTestRunsWhenFeatureIsDisabled() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.enabled = false;
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().body(completionJson("POSTPROCESS_DIAGNOSTIC_OK")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).testConnection(
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:POSTPROCESS_DIAGNOSTIC_OK", outcome.get());
        RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(request);
        JSONObject body = new JSONObject(request.getBody().utf8());
        assertFalse("diagnostic request must remain non-streaming", body.getBoolean("stream"));
        String payload = body.toString();
        assertTrue("diagnostic marker instruction must be sent",
                payload.contains("POSTPROCESS_DIAGNOSTIC_OK"));
        assertTrue("diagnostic request must not contain a user transcript",
                payload.contains("This is a diagnostic post-processing test."));
    }

    @Test
    public void providerErrorMessageRedactsCredentialLikeValues() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().code(401).body(
                "{\"error\":{\"message\":\"invalid Bearer sk-secret-token\"}}").build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw",
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertTrue(outcome.get().contains("API Error 401"));
        assertFalse("credential must not reach the caller-facing diagnostic",
                outcome.get().contains("sk-secret-token"));
        assertFalse("bearer value must not reach the caller-facing diagnostic",
                outcome.get().contains("Bearer sk-secret-token"));
        assertTrue(outcome.get().contains("[redacted]"));
    }

    @Test
    public void productionClientAppliesTimeoutGuarantees() {
        // The exact guarantee users get on device: 30 s to connect, 60 s
        // read/write per phase, and a 90 s bound for the whole call — the
        // per-phase timeouts alone let a byte-dripping server hold a
        // dictation forever. No automatic retry: a re-sent POST can double
        // the cost on a paid provider. Asserting the applied values is
        // cheap in the harness; waiting out 90 s is not.
        OkHttpClient client = PostProcessor.buildProductionClient();
        assertEquals(30_000, client.connectTimeoutMillis());
        assertEquals(60_000, client.readTimeoutMillis());
        assertEquals(60_000, client.writeTimeoutMillis());
        assertEquals(90_000, client.callTimeoutMillis());
        assertFalse("a failed post-processing POST must not be re-sent",
                client.retryOnConnectionFailure());
    }

    @Test
    public void stalledResponseHitsReadTimeoutAndReportsError() throws Exception {
        // Real OkHttp timeout behavior, scaled down for CI: a 100 ms read
        // timeout against a 5 s-delayed body must abort the call and surface
        // onError (the caller then delivers the raw transcript as fallback).
        // The production 60 s read timeout would need a minute to verify the
        // same path — that wall-clock duration stays out of the harness.
        PostProcessor.setSharedClientForTests(new OkHttpClient.Builder()
                .connectTimeout(100, TimeUnit.MILLISECONDS)
                .readTimeout(100, TimeUnit.MILLISECONDS)
                .writeTimeout(100, TimeUnit.MILLISECONDS)
                .build());
        try {
            FakeSettings settings = new FakeSettings();
            settings.url = server.url("/").toString();
            server.enqueue(new MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS)
                    .body(completionJson("late")).build());

            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<String> outcome = new AtomicReference<>("pending");
            newProcessor(settings, new Object()).process("raw",
                    callback("ok:", "err:", outcome, done));

            // 6 s > the 5 s body delay: if the timeout mechanism were broken,
            // the delayed body would arrive and the assertion below would fail
            // with the more diagnostic "expected an error, got ok:late".
            assertTrue("timeout callback must fire", done.await(6, TimeUnit.SECONDS));
            assertTrue("expected an error, got " + outcome.get(),
                    outcome.get().startsWith("err:"));
            assertTrue("expected socket timeout message, got " + outcome.get(),
                    outcome.get().toLowerCase().contains("timed out") || outcome.get().toLowerCase().contains("timeout"));
        } finally {
            PostProcessor.resetSharedClientForTests();
        }
    }

    @Test
    public void dnsFailureReportsError() throws Exception {
        // Deterministic DNS failure: inject an OkHttp Dns that always throws
        // UnknownHostException, so the test exercises the real onFailure
        // contract without depending on the runner's resolver/proxy. The
        // .invalid-style host name is what a real failure produces.
        PostProcessor.setSharedClientForTests(new OkHttpClient.Builder()
                .dns(new Dns() {
                    @Override
                    public java.util.List<InetAddress> lookup(String hostname)
                            throws java.net.UnknownHostException {
                        throw new java.net.UnknownHostException(hostname);
                    }
                })
                .proxy(java.net.Proxy.NO_PROXY)
                .connectTimeout(2, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .build());
        try {
            FakeSettings settings = new FakeSettings();
            settings.url = "https://no-such-host.invalid/v1";

            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<String> outcome = new AtomicReference<>("pending");
            newProcessor(settings, new Object()).process("raw",
                    callback("ok:", "err:", outcome, done));

            assertTrue("DNS failure callback must fire", done.await(10, TimeUnit.SECONDS));
            // The contract surfaces onError; the caller (IME/popup/...) then
            // delivers the raw transcript as fallback.
            assertTrue("expected a DNS/connect error, got " + outcome.get(),
                    outcome.get().startsWith("err:"));
        } finally {
            PostProcessor.resetSharedClientForTests();
        }
    }

    @Test
    public void connectTimeoutReportsError() throws Exception {
        // TEST-NET (RFC 5737) 192.0.2.1 is guaranteed unroutable; with a
        // 500 ms connect timeout the OkHttp connect phase must time out
        // instead of succeeding, exercising the real SocketTimeoutException
        // path (the production connect timeout is 30 s — see
        // productionClientAppliesTimeoutGuarantees; waiting it out would
        // stall CI, so this uses a scaled client via the seam).
        PostProcessor.setSharedClientForTests(new OkHttpClient.Builder()
                // Bypass any runner proxy so the connect attempt goes to the
                // TEST-NET address directly and reliably times out.
                .proxy(java.net.Proxy.NO_PROXY)
                .connectTimeout(500, TimeUnit.MILLISECONDS)
                .readTimeout(2, TimeUnit.SECONDS)
                .writeTimeout(2, TimeUnit.SECONDS)
                .build());
        try {
            FakeSettings settings = new FakeSettings();
            settings.url = "http://192.0.2.1/v1";

            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<String> outcome = new AtomicReference<>("pending");
            newProcessor(settings, new Object()).process("raw",
                    callback("ok:", "err:", outcome, done));

            assertTrue("connect timeout callback must fire", done.await(10, TimeUnit.SECONDS));
            assertTrue("expected a connect timeout error, got " + outcome.get(),
                    outcome.get().startsWith("err:"));
        } finally {
            PostProcessor.resetSharedClientForTests();
        }
    }

    @Test
    public void httpErrorReportsApiError() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().code(500).body(
                "{\"error\":{\"message\":\"provider says model is unavailable\"}}").build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw", callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("err:API Error 500: provider rejected the request: provider says model is unavailable",
                outcome.get());
    }

    @Test
    public void malformedJsonReportsParseError() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().body("this is not json").build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw", callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertTrue("expected parse error, got " + outcome.get(), outcome.get().startsWith("err:"));
    }

    @Test
    public void toggleOffDuringFlightDeliversRawTranscript() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        // Slow response so we can flip the toggle while the request flies.
        server.enqueue(new MockResponse.Builder().bodyDelay(1, TimeUnit.SECONDS)
                .body(completionJson("refined")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw", callback("ok:", "err:", outcome, done));

        // The user disabled post-processing while the request was in flight.
        settings.enabled = false;

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:raw", outcome.get());
    }

    @Test
    public void exactlyOneFinalDeliveryPerRequest() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().body(completionJson("once")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicInteger deliveries = new AtomicInteger(0);
        newProcessor(settings, new Object()).process("raw",
                new PostProcessor.PostProcessCallback() {
                    @Override
                    public void onSuccess(String refinedText) {
                        deliveries.incrementAndGet();
                        done.countDown();
                    }

                    @Override
                    public void onError(String error) {
                        deliveries.incrementAndGet();
                        done.countDown();
                    }
                });

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("exactly one final delivery", 1, deliveries.get());
    }

    @Test
    public void removedLocalS1ProviderDeliversRawTextWithoutNetworkTraffic() throws Exception {
        FakeSettings settings = new FakeSettings() {
            @Override
            public String getProviderId() {
                return "local_s1";
            }
        };
        settings.url = server.url("/").toString();

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> resultRef = new AtomicReference<>();

        newProcessor(settings, new Object()).process("hello world", new PostProcessor.PostProcessCallback() {
            @Override
            public void onSuccess(String refinedText) {
                resultRef.set(refinedText);
                done.countDown();
            }

            @Override
            public void onError(String error) {
                done.countDown();
            }
        });

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("hello world", resultRef.get());
        assertEquals("unavailable provider must never hit network", null,
                server.takeRequest(200, TimeUnit.MILLISECONDS));
    }

    /**
     * A credential source that answers from another thread, counts the reads and
     * can be parked mid-flight. The ordering guarantee itself belongs to the
     * credential lane (driven with real latches in {@link CredentialOperationsTest});
     * what these tests pin is the consumer side: one read per call, no request and
     * no callback when the read has no usable answer, and no UI update once the
     * surface is gone.
     */
    static class AsyncCredentialSettings extends FakeSettings {
        private final Executor deliverOn;
        final AtomicInteger reads = new AtomicInteger();
        ApiKeyRead outcome = ApiKeyRead.loaded("test-key");
        /** When set, the answer is held until the test releases it. */
        CountDownLatch gate;
        /** Counts down after the processor's continuation has run. */
        CountDownLatch continuationRan;

        AsyncCredentialSettings(Executor deliverOn) {
            this.deliverOn = deliverOn;
        }

        @Override
        public void readApiKey(Executor callbackExecutor, java.util.function.Consumer<ApiKeyRead> callback) {
            reads.incrementAndGet();
            deliverOn.execute(() -> callbackExecutor.execute(() -> {
                CountDownLatch held = gate;
                if (held != null) {
                    try {
                        if (!held.await(5, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("the credential read was never released");
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
                callback.accept(outcome);
                CountDownLatch ran = continuationRan;
                if (ran != null) ran.countDown();
            }));
        }
    }

    /** Credential source whose storage cannot be read. */
    static class UnreadableCredentialSettings extends FakeSettings {
        final AtomicInteger reads = new AtomicInteger();

        @Override
        public void readApiKey(Executor callbackExecutor, java.util.function.Consumer<ApiKeyRead> callback) {
            reads.incrementAndGet();
            callbackExecutor.execute(() -> callback.accept(ApiKeyRead.unreadable()));
        }
    }

    /** Counts every final delivery, whatever its kind. */
    private static final class CountingCallback implements PostProcessor.PostProcessCallback {
        final AtomicInteger deliveries = new AtomicInteger();
        final AtomicReference<String> outcome = new AtomicReference<>("pending");
        private final CountDownLatch done;

        CountingCallback(CountDownLatch done) {
            this.done = done;
        }

        @Override
        public void onSuccess(String refinedText) {
            outcome.set("ok:" + refinedText);
            deliveries.incrementAndGet();
            done.countDown();
        }

        @Override
        public void onError(String error) {
            outcome.set("err:" + error);
            deliveries.incrementAndGet();
            done.countDown();
        }
    }

    @Test
    public void anUnreadableCredentialIsNeverAnsweredWithARefinedTranscript() throws Exception {
        // Storage that exists but cannot be read is not "not configured": either way
        // no request may be sent, and the ordinary dictation path must still deliver
        // the raw transcript exactly once.
        UnreadableCredentialSettings settings = new UnreadableCredentialSettings();
        settings.url = server.url("/").toString();

        CountDownLatch raw = new CountDownLatch(1);
        CountingCallback dictation = new CountingCallback(raw);
        newProcessor(settings, new Object()).process("raw", dictation);

        assertTrue("the raw transcript must still be delivered", raw.await(2, TimeUnit.SECONDS));
        assertEquals("ok:raw", dictation.outcome.get());
        assertEquals(1, dictation.deliveries.get());
        assertEquals("one ordered read per call", 1, settings.reads.get());
        assertEquals("an unreadable credential must not reach the network", null,
                server.takeRequest(200, TimeUnit.MILLISECONDS));

        // The settings screen's diagnostic button: reported as a configuration
        // problem, so the screen can say "API key required" instead of showing a
        // provider error or a fake refinement.
        CountDownLatch failed = new CountDownLatch(1);
        CountingCallback diagnostic = new CountingCallback(failed);
        newProcessor(settings, new Object()).testConnection(diagnostic);

        assertTrue(failed.await(2, TimeUnit.SECONDS));
        assertEquals("err:" + PostProcessor.UNREADABLE_API_KEY_ERROR, diagnostic.outcome.get());
        assertEquals(1, diagnostic.deliveries.get());
        assertEquals("one ordered read per call", 2, settings.reads.get());
        assertEquals("the diagnostic must not probe without a credential", null,
                server.takeRequest(200, TimeUnit.MILLISECONDS));
    }

    @Test
    public void anAsynchronousCredentialReadMakesExactlyOneRequestAndOneDelivery()
            throws Exception {
        ExecutorService credentialThread = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "pp-credential-read");
            thread.setDaemon(true);
            return thread;
        });
        try {
            AsyncCredentialSettings settings = new AsyncCredentialSettings(credentialThread);
            settings.url = server.url("/").toString();
            server.enqueue(new MockResponse.Builder().body(completionJson("refined")).build());

            CountDownLatch done = new CountDownLatch(1);
            CountingCallback callback = new CountingCallback(done);
            newProcessor(settings, new Object()).process("raw", callback);

            assertTrue("callback must fire", done.await(5, TimeUnit.SECONDS));
            assertEquals("ok:refined", callback.outcome.get());
            assertEquals("exactly one delivery", 1, callback.deliveries.get());
            assertEquals("exactly one ordered read", 1, settings.reads.get());

            RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull("the request is sent once the read answers", request);
            assertEquals("Bearer test-key", request.getHeaders().get("Authorization"));
            assertEquals("no second request", null,
                    server.takeRequest(200, TimeUnit.MILLISECONDS));
        } finally {
            credentialThread.shutdownNow();
        }
    }

    @Test
    public void aDestroyedConsumerGetsNoCallbackWhileTheReadStillCompletes() throws Exception {
        ExecutorService credentialThread = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "pp-credential-read");
            thread.setDaemon(true);
            return thread;
        });
        try {
            AsyncCredentialSettings settings = new AsyncCredentialSettings(credentialThread);
            settings.url = server.url("/").toString();
            // Park the read so the surface can be destroyed while it is in flight.
            settings.gate = new CountDownLatch(1);
            settings.continuationRan = new CountDownLatch(1);
            AtomicBoolean alive = new AtomicBoolean(true);
            PostProcessor processor = new PostProcessor(settings, null, alive::get, new Object());

            CountDownLatch done = new CountDownLatch(1);
            CountingCallback callback = new CountingCallback(done);
            processor.process("raw", callback);

            alive.set(false); // the Activity/Service goes away mid-read
            settings.gate.countDown();

            assertTrue("the read must still complete",
                    settings.continuationRan.await(5, TimeUnit.SECONDS));
            assertEquals("the read is submitted once and not reordered",
                    1, settings.reads.get());
            assertEquals("a destroyed consumer receives no update", 0, callback.deliveries.get());
            assertEquals("and no request is made on its behalf", null,
                    server.takeRequest(200, TimeUnit.MILLISECONDS));

            // A live surface afterwards is served normally: the dropped callback did
            // not poison the processor or the credential source.
            server.enqueue(new MockResponse.Builder().body(completionJson("refined")).build());
            settings.gate = null;
            settings.continuationRan = null;
            alive.set(true);
            CountDownLatch second = new CountDownLatch(1);
            CountingCallback live = new CountingCallback(second);
            processor.process("raw again", live);

            assertTrue(second.await(5, TimeUnit.SECONDS));
            assertEquals("ok:refined", live.outcome.get());
            assertEquals(1, live.deliveries.get());
            assertEquals(2, settings.reads.get());
        } finally {
            credentialThread.shutdownNow();
        }
    }

    @Test
    public void aReadCompletingAfterTheOperationWasCancelledSendsNoRequest() throws Exception {
        ExecutorService credentialThread = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "pp-credential-read");
            thread.setDaemon(true);
            return thread;
        });
        try {
            AsyncCredentialSettings settings = new AsyncCredentialSettings(credentialThread);
            settings.url = server.url("/").toString();
            settings.gate = new CountDownLatch(1);
            settings.continuationRan = new CountDownLatch(1);

            AtomicInteger currentOpId = new AtomicInteger(1);
            final int opId = 1;
            PostProcessor processor = new PostProcessor(settings, null,
                    () -> opId == currentOpId.get(), new Object());

            CountDownLatch done = new CountDownLatch(1);
            CountingCallback callback = new CountingCallback(done);
            processor.process("raw", callback);

            currentOpId.set(2);
            settings.gate.countDown();

            assertTrue("the read must still complete",
                    settings.continuationRan.await(5, TimeUnit.SECONDS));
            assertEquals("a cancelled operation must not reach the network", null,
                    server.takeRequest(200, TimeUnit.MILLISECONDS));
            assertEquals("and must not deliver a callback", 0, callback.deliveries.get());
        } finally {
            credentialThread.shutdownNow();
        }
    }

    @Test
    public void aSupersededOperationSendsNoRequestWhileTheNewerOneIsServed() throws Exception {
        ExecutorService credentialThread = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "pp-credential-read");
            thread.setDaemon(true);
            return thread;
        });
        try {
            AsyncCredentialSettings settings = new AsyncCredentialSettings(credentialThread);
            settings.url = server.url("/").toString();
            settings.gate = new CountDownLatch(1);
            server.enqueue(new MockResponse.Builder().body(completionJson("refined")).build());

            AtomicInteger currentOpId = new AtomicInteger(1);
            PostProcessor first = new PostProcessor(settings, null,
                    () -> 1 == currentOpId.get(), new Object());
            PostProcessor second = new PostProcessor(settings, null,
                    () -> 2 == currentOpId.get(), new Object());

            CountDownLatch stale = new CountDownLatch(1);
            CountingCallback staleCallback = new CountingCallback(stale);
            first.process("stale", staleCallback);

            currentOpId.set(2);

            CountDownLatch fresh = new CountDownLatch(1);
            CountingCallback freshCallback = new CountingCallback(fresh);
            second.process("fresh", freshCallback);

            settings.gate.countDown();

            assertTrue("the newer operation must be served", fresh.await(5, TimeUnit.SECONDS));
            assertEquals("ok:refined", freshCallback.outcome.get());
            assertEquals("the superseded operation must not deliver", 0,
                    staleCallback.deliveries.get());
            RecordedRequest request = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull("exactly one request, for the newer transcript", request);
            assertTrue("the request must carry the newer transcript",
                    request.getBody().utf8().contains("fresh"));
            assertEquals("no request for the superseded transcript", null,
                    server.takeRequest(200, TimeUnit.MILLISECONDS));
        } finally {
            credentialThread.shutdownNow();
        }
    }

    @Test
    public void aStaleResponseForACancelledOperationIsDeliveredToNoOne() throws Exception {
        ExecutorService credentialThread = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "pp-credential-read");
            thread.setDaemon(true);
            return thread;
        });
        try {
            AsyncCredentialSettings settings = new AsyncCredentialSettings(credentialThread);
            settings.url = server.url("/").toString();
            server.enqueue(new MockResponse.Builder().bodyDelay(500, TimeUnit.MILLISECONDS)
                    .body(completionJson("refined")).build());

            AtomicInteger currentOpId = new AtomicInteger(1);
            final int opId = 1;
            PostProcessor processor = new PostProcessor(settings, null,
                    () -> opId == currentOpId.get(), new Object());

            CountDownLatch done = new CountDownLatch(1);
            CountingCallback callback = new CountingCallback(done);
            processor.process("raw", callback);

            assertNotNull("the request was dispatched", server.takeRequest(2, TimeUnit.SECONDS));
            currentOpId.set(2);

            assertFalse("a cancelled operation must not receive its response",
                    done.await(2, TimeUnit.SECONDS));
            assertEquals("no callback", 0, callback.deliveries.get());
        } finally {
            credentialThread.shutdownNow();
        }
    }

    private static PostProcessor.PostProcessCallback callback(
            final String okPrefix, final String errPrefix,
            final AtomicReference<String> outcome, final CountDownLatch done) {
        return new PostProcessor.PostProcessCallback() {
            @Override
            public void onSuccess(String refinedText) {
                outcome.set(okPrefix + refinedText);
                done.countDown();
            }

            @Override
            public void onError(String error) {
                outcome.set(errPrefix + error);
                done.countDown();
            }
        };
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int from = 0;
        while ((from = haystack.indexOf(needle, from)) != -1) {
            count++;
            from += needle.length();
        }
        return count;
    }
    @Test
    public void aResponseBodyAtExactlyTheCapIsAccepted() throws Exception {
        int cap = PostProcessor.MAX_RESPONSE_BODY_BYTES;
        String prefix = "{\"choices\":[{\"message\":{\"content\":\"";
        String suffix = "\"}}]}";
        int contentLen = cap - prefix.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                - suffix.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        assertTrue(contentLen > 0);
        StringBuilder body = new StringBuilder(cap);
        body.append(prefix);
        for (int i = 0; i < contentLen; i++) body.append('x');
        body.append(suffix);
        byte[] bytes = body.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertEquals("body must be exactly the cap", cap, bytes.length);

        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().body(body.toString()).build());

        CountDownLatch done = new CountDownLatch(1);
        CountingCallback callback = new CountingCallback(done);
        newProcessor(settings, new Object()).process("raw", callback);

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:" + new String(new char[contentLen]).replace('\0', 'x'), callback.outcome.get());
        assertEquals(1, callback.deliveries.get());
    }

    @Test
    public void aResponseBodyOneByteOverTheCapFailsAndDeliversRawOnce() throws Exception {
        int cap = PostProcessor.MAX_RESPONSE_BODY_BYTES;
        // cap + 1 bytes of 'a' (not valid JSON): the read must fail before parse.
        StringBuilder body = new StringBuilder(cap + 1);
        for (int i = 0; i < cap + 1; i++) body.append('a');
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        server.enqueue(new MockResponse.Builder().body(body.toString()).build());

        CountDownLatch done = new CountDownLatch(1);
        CountingCallback callback = new CountingCallback(done);
        newProcessor(settings, new Object()).process("raw", callback);

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertTrue("oversized body must not be committed as refined text",
                callback.outcome.get().startsWith("err:"));
        assertEquals(1, callback.deliveries.get());
    }

    @Test
    public void aChunkedBodyWithNoContentLengthOverTheCapFails() throws Exception {
        int cap = PostProcessor.MAX_RESPONSE_BODY_BYTES;
        StringBuilder body = new StringBuilder(cap + 1);
        for (int i = 0; i < cap + 1; i++) body.append('b');
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();
        // Chunked transfer: no Content-Length header.
        server.enqueue(new MockResponse.Builder().chunkedBody(body.toString(), 4096).build());

        CountDownLatch done = new CountDownLatch(1);
        CountingCallback callback = new CountingCallback(done);
        newProcessor(settings, new Object()).process("raw", callback);

        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertTrue("chunked oversized body must fail", callback.outcome.get().startsWith("err:"));
        assertEquals(1, callback.deliveries.get());
    }

    // Redirect policy (2026-10 corrective audit, Phase 6F)

    @Test
    public void crossHostRedirectDropsTheAuthorizationHeader() throws Exception {
        // A provider that redirects to a DIFFERENT host must never receive the
        // bearer credential. OkHttp's RetryAndFollowUpInterceptor strips
        // Authorization on cross-host redirects; this test pins that guarantee
        // so a client-configuration change (or a future OkHttp regression)
        // cannot silently start leaking the key to another origin.
        MockWebServer target = new MockWebServer();
        target.start();
        try {
            final String otherHost = "redirect.test";
            PostProcessor.setSharedClientForTests(new OkHttpClient.Builder()
                    .dns(host -> {
                        if (otherHost.equals(host)) {
                            return java.util.Collections.singletonList(
                                    InetAddress.getByName("127.0.0.1"));
                        }
                        return Dns.SYSTEM.lookup(host);
                    })
                    .build());

            // Same IP, different host name: OkHttp treats it as another origin.
            java.net.URL targetUrl = target.url("/")
                    .newBuilder().host(otherHost).build().url();
            target.enqueue(new MockResponse.Builder()
                    .body(completionJson("refined elsewhere")).build());
            server.enqueue(new MockResponse.Builder()
                    .code(307)
                    .setHeader("Location", targetUrl.toString()).build());

            FakeSettings settings = new FakeSettings();
            settings.url = server.url("/").toString();

            CountDownLatch done = new CountDownLatch(1);
            AtomicReference<String> outcome = new AtomicReference<>("pending");
            newProcessor(settings, new Object()).process("raw",
                    callback("ok:", "err:", outcome, done));

            assertTrue("the redirect must still deliver the refined text",
                    done.await(5, TimeUnit.SECONDS));
            assertEquals("ok:refined elsewhere", outcome.get());

            RecordedRequest original = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull(original);
            assertEquals("Bearer test-key", original.getHeaders().get("Authorization"));

            RecordedRequest followed = target.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull("the redirect must be followed", followed);
            assertNull("the credential must NOT cross the origin boundary",
                    followed.getHeaders().get("Authorization"));
        } finally {
            target.close();
            PostProcessor.resetSharedClientForTests();
        }
    }

    @Test
    public void sameHostRedirectKeepsTheAuthorizationHeader() throws Exception {
        // Documents the deliberate policy: redirects within the SAME host keep
        // the credential (common behind provider gateways); only cross-host
        // redirects drop it. Both tests together pin the exact policy.
        server.enqueue(new MockResponse.Builder()
                .code(307)
                .setHeader("Location", server.url("/internal").toString()).build());
        server.enqueue(new MockResponse.Builder().body(completionJson("same origin")).build());

        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/").toString();

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("raw",
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:same origin", outcome.get());

        RecordedRequest original = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(original);
        RecordedRequest followed = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(followed);
        assertEquals("Bearer test-key", followed.getHeaders().get("Authorization"));
    }

    // DictationContext placeholders & single-pass substitution

    @Test
    public void promptWithoutContextPlaceholdersProducesIdenticalPayloadToLegacy()
            throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "Edit this: ${output}\nFix grammar.";

        DictationContext ctx = DictationContext.of(
                "com.example.mail", "Hi team, ", "old draft");

        server.enqueue(new MockResponse.Builder().body(completionJson("refined one")).build());
        CountDownLatch firstDone = new CountDownLatch(1);
        AtomicReference<String> firstOutcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("hello world",
                callback("ok:", "err:", firstOutcome, firstDone));
        assertTrue(firstDone.await(5, TimeUnit.SECONDS));
        RecordedRequest legacyReq = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(legacyReq);
        String legacyBody = legacyReq.getBody().utf8();

        server.enqueue(new MockResponse.Builder().body(completionJson("refined two")).build());
        CountDownLatch secondDone = new CountDownLatch(1);
        AtomicReference<String> secondOutcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("hello world", ctx,
                callback("ok:", "err:", secondOutcome, secondDone));
        assertTrue(secondDone.await(5, TimeUnit.SECONDS));
        RecordedRequest contextReq = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(contextReq);
        String contextBody = contextReq.getBody().utf8();

        assertEquals("payload must be byte-for-byte identical when new placeholders are unused",
                legacyBody, contextBody);
    }

    @Test
    public void contextPlaceholdersAndOutputAreSubstitutedAccurately() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "App: ${app_package}\nBefore: ${text_before}\nSelected: ${selected_text}\nTranscript: ${output}";

        DictationContext ctx = DictationContext.of(
                "com.whatsapp", "See you at ", "noon");
        server.enqueue(new MockResponse.Builder().body(completionJson("3pm")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("three pm", ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:3pm", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        JSONObject body = new JSONObject(req.getBody().utf8());
        JSONArray messages = body.getJSONArray("messages");
        assertEquals(2, messages.length());
        assertEquals("App: com.whatsapp\nBefore: See you at \nSelected: noon\nTranscript: three pm",
                messages.getJSONObject(0).getString("content"));
        assertEquals("Apply the instructions to the transcript above.",
                messages.getJSONObject(1).getString("content"));
    }

    @Test
    public void contextPlaceholdersWithoutOutputStillSendTranscriptAsUserMessage()
            throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "App=${app_package} Before=${text_before} Selected=${selected_text}";

        DictationContext ctx = DictationContext.of("com.example.notes", "Intro: ", "old");
        server.enqueue(new MockResponse.Builder().body(completionJson("new text")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("spoken words", ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:new text", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        JSONObject body = new JSONObject(req.getBody().utf8());
        JSONArray messages = body.getJSONArray("messages");
        assertEquals(2, messages.length());
        assertEquals("App=com.example.notes Before=Intro:  Selected=old",
                messages.getJSONObject(0).getString("content"));
        assertEquals("spoken words", messages.getJSONObject(1).getString("content"));
    }

    @Test
    public void singlePassSubstitutionPreventsCrossPlaceholderExpansion() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "Before=[${text_before}] Selected=[${selected_text}] Output=[${output}]";

        DictationContext ctx = DictationContext.of(
                "com.example.app",
                "literal ${output} and ${selected_text}",
                "literal ${text_before} and ${app_package}");
        String transcript = "say ${text_before} and ${selected_text} and ${output}";
        server.enqueue(new MockResponse.Builder().body(completionJson("ok")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process(transcript, ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:ok", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        JSONObject body = new JSONObject(req.getBody().utf8());
        String system = body.getJSONArray("messages").getJSONObject(0).getString("content");
        assertEquals(
                "Before=[literal ${output} and ${selected_text}] "
                        + "Selected=[literal ${text_before} and ${app_package}] "
                        + "Output=[say ${text_before} and ${selected_text} and ${output}]",
                system);
    }

    @Test
    public void regexSpecialCharsInTranscriptAndContextDoNotThrowOrCorrupt() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "Pkg=${app_package}|Before=${text_before}|Sel=${selected_text}|Out=${output}";

        DictationContext ctx = DictationContext.of(
                "com.example.app",
                "Price is $100 \\ $0 \\1",
                "C:\\Users\\$1\\file");
        String transcript = "Total $99.50 \\ $1 \\\\ end";
        server.enqueue(new MockResponse.Builder().body(completionJson("cleaned")).build());

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process(transcript, ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:cleaned", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        JSONObject body = new JSONObject(req.getBody().utf8());
        String system = body.getJSONArray("messages").getJSONObject(0).getString("content");
        assertEquals(
                "Pkg=com.example.app|Before=Price is $100 \\ $0 \\1|"
                        + "Sel=C:\\Users\\$1\\file|Out=Total $99.50 \\ $1 \\\\ end",
                system);
    }

    // Per-app prompt routing & selection-aware Voice Edit Mode (Phase 3)

    @Test
    public void perAppRuleSelectsMappedProfileInsteadOfGlobalDefault() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "Global prompt: ${output}";
        settings.appPrompts.put("com.google.android.gm", "Email prompt: ${output}");

        server.enqueue(new MockResponse.Builder().body(completionJson("Dear team,")).build());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        DictationContext ctx = DictationContext.of("com.google.android.gm", "", "");
        newProcessor(settings, new Object()).process("dear team", ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:Dear team,", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        JSONObject body = new JSONObject(req.getBody().utf8());
        String system = body.getJSONArray("messages").getJSONObject(0).getString("content");
        assertEquals("Email prompt: dear team", system);
    }

    @Test
    public void fallsBackToGlobalProfileWhenNoAppRuleOrMappedProfileMissing() throws Exception {
        java.io.File tempDir = java.nio.file.Files.createTempDirectory("pp-routing").toFile();
        try {
            assertTrue(PromptProfiles.write(tempDir, "Work", "Work prompt: ${output}"));
            AppProfileRules appRules = new AppProfileRules(tempDir);
            assertTrue(appRules.putRule("com.deleted.target", "MissingProfile"));
            assertTrue(appRules.putRule("com.work.app", "Work"));

            FakeSettings settings = new FakeSettings() {
                @Override
                public String getPromptBodyForApp(String appPackage) {
                    java.util.Set<String> ids = new java.util.HashSet<>(
                            PromptProfiles.customIds(tempDir));
                    ids.add(PromptProfiles.DEFAULT_ID);
                    String resolved = appRules.resolveProfileId(
                            appPackage, PromptProfiles.DEFAULT_ID, ids);
                    if (PromptProfiles.DEFAULT_ID.equals(resolved)) {
                        return prompt;
                    }
                    String body = PromptProfiles.read(tempDir, resolved);
                    return body != null ? body : prompt;
                }
            };
            settings.url = server.url("/v1").toString();
            settings.prompt = "Global prompt: ${output}";

            // Case 1: unmapped package -> global fallback.
            server.enqueue(new MockResponse.Builder().body(completionJson("one")).build());
            CountDownLatch done1 = new CountDownLatch(1);
            AtomicReference<String> out1 = new AtomicReference<>("pending");
            newProcessor(settings, new Object()).process("hello",
                    DictationContext.of("com.other.app", "", ""),
                    callback("ok:", "err:", out1, done1));
            assertTrue(done1.await(5, TimeUnit.SECONDS));
            RecordedRequest req1 = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull(req1);
            assertEquals("Global prompt: hello",
                    new JSONObject(req1.getBody().utf8())
                            .getJSONArray("messages").getJSONObject(0).getString("content"));

            // Case 2: mapped profile deleted -> global fallback.
            server.enqueue(new MockResponse.Builder().body(completionJson("two")).build());
            CountDownLatch done2 = new CountDownLatch(1);
            AtomicReference<String> out2 = new AtomicReference<>("pending");
            newProcessor(settings, new Object()).process("world",
                    DictationContext.of("com.deleted.target", "", ""),
                    callback("ok:", "err:", out2, done2));
            assertTrue(done2.await(5, TimeUnit.SECONDS));
            RecordedRequest req2 = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull(req2);
            assertEquals("Global prompt: world",
                    new JSONObject(req2.getBody().utf8())
                            .getJSONArray("messages").getJSONObject(0).getString("content"));

            // Case 3: mapped profile exists -> mapped profile wins.
            server.enqueue(new MockResponse.Builder().body(completionJson("three")).build());
            CountDownLatch done3 = new CountDownLatch(1);
            AtomicReference<String> out3 = new AtomicReference<>("pending");
            newProcessor(settings, new Object()).process("status",
                    DictationContext.of("com.work.app", "", ""),
                    callback("ok:", "err:", out3, done3));
            assertTrue(done3.await(5, TimeUnit.SECONDS));
            RecordedRequest req3 = server.takeRequest(2, TimeUnit.SECONDS);
            assertNotNull(req3);
            assertEquals("Work prompt: status",
                    new JSONObject(req3.getBody().utf8())
                            .getJSONArray("messages").getJSONObject(0).getString("content"));
        } finally {
            for (java.io.File f : tempDir.listFiles() != null ? tempDir.listFiles() : new java.io.File[0]) {
                if (f.isDirectory()) {
                    for (java.io.File c : f.listFiles() != null ? f.listFiles() : new java.io.File[0]) {
                        c.delete();
                    }
                }
                f.delete();
            }
            tempDir.delete();
        }
    }

    @Test
    public void voiceEditModeActivatesWhenSelectedTextNonEmptyAndEnabled() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "Normal prompt: ${output}";
        settings.voiceEditEnabled = true;
        settings.voiceEditPrompt = "VOICE_EDIT Selected=[${selected_text}] Command=[${output}]";

        server.enqueue(new MockResponse.Builder().body(completionJson("Hello world")).build());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        DictationContext ctx = DictationContext.of("com.example.notes", "", "Hola mundo");
        newProcessor(settings, new Object()).process("translate to English", ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:Hello world", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        JSONObject body = new JSONObject(req.getBody().utf8());
        JSONArray messages = body.getJSONArray("messages");
        assertEquals("VOICE_EDIT Selected=[Hola mundo] Command=[translate to English]",
                messages.getJSONObject(0).getString("content"));
        assertEquals("Apply the instructions to the transcript above.",
                messages.getJSONObject(1).getString("content"));
    }

    @Test
    public void userProfileContainingSelectedTextTakesPrecedenceOverVoiceEditPrompt()
            throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "CUSTOM_SEL Selected=[${selected_text}] Out=[${output}]";
        settings.voiceEditEnabled = true;
        settings.voiceEditPrompt = "VOICE_EDIT Selected=[${selected_text}] Command=[${output}]";

        server.enqueue(new MockResponse.Builder().body(completionJson("custom result")).build());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        DictationContext ctx = DictationContext.of("com.example.notes", "", "original");
        newProcessor(settings, new Object()).process("make shorter", ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:custom result", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        String system = new JSONObject(req.getBody().utf8())
                .getJSONArray("messages").getJSONObject(0).getString("content");
        assertEquals("CUSTOM_SEL Selected=[original] Out=[make shorter]", system);
    }

    @Test
    public void disablingVoiceEditModeUsesNormalPromptEvenWithSelectedText() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "Normal prompt: ${output}";
        settings.voiceEditEnabled = false;
        settings.voiceEditPrompt = "VOICE_EDIT Selected=[${selected_text}] Command=[${output}]";

        server.enqueue(new MockResponse.Builder().body(completionJson("normal result")).build());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        DictationContext ctx = DictationContext.of("com.example.notes", "", "selected words");
        newProcessor(settings, new Object()).process("dictated words", ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:normal result", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        String system = new JSONObject(req.getBody().utf8())
                .getJSONArray("messages").getJSONObject(0).getString("content");
        assertEquals("Normal prompt: dictated words", system);
    }

    @Test
    public void voiceEditPromptPreservesSinglePassAntiInjection() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.voiceEditEnabled = true;
        settings.voiceEditPrompt = "Sel=[${selected_text}] Cmd=[${output}]";

        server.enqueue(new MockResponse.Builder().body(completionJson("safe")).build());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        DictationContext ctx = DictationContext.of(
                "com.example.app", "", "literal ${output} token");
        newProcessor(settings, new Object()).process("keep ${selected_text} literal", ctx,
                callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:safe", outcome.get());

        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        String system = new JSONObject(req.getBody().utf8())
                .getJSONArray("messages").getJSONObject(0).getString("content");
        assertEquals("Sel=[literal ${output} token] Cmd=[keep ${selected_text} literal]",
                system);
    }

    @Test
    public void cloudPathAppliesActiveStyleContextWhenNoAppPackage() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.url = server.url("/v1").toString();
        settings.prompt = "Global prompt: ${output}";
        // What SettingsManager.getPromptBodyForApp("") returns while a
        // style context is active: the context's profile body. The fake's
        // map stands in for that resolution.
        settings.appPrompts.put("", "Context prompt: ${output}");

        // The no-context overload is what RecognizeActivity,
        // VoiceRecognitionService and TranscribeFileActivity call: the
        // active style context must still reach the provider.
        server.enqueue(new MockResponse.Builder().body(completionJson("refined")).build());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("hello",
                callback("ok:", "err:", outcome, done));
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:refined", outcome.get());
        RecordedRequest req = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req);
        String system = new JSONObject(req.getBody().utf8())
                .getJSONArray("messages").getJSONObject(0).getString("content");
        assertEquals("Context prompt: hello", system);

        // With nothing resolved for the empty package, the same call falls
        // back to the global profile, exactly as the resolution contract
        // promises.
        settings.appPrompts.remove("");
        server.enqueue(new MockResponse.Builder().body(completionJson("refined")).build());
        CountDownLatch done2 = new CountDownLatch(1);
        AtomicReference<String> outcome2 = new AtomicReference<>("pending");
        newProcessor(settings, new Object()).process("hello",
                callback("ok:", "err:", outcome2, done2));
        assertTrue(done2.await(5, TimeUnit.SECONDS));
        RecordedRequest req2 = server.takeRequest(2, TimeUnit.SECONDS);
        assertNotNull(req2);
        String system2 = new JSONObject(req2.getBody().utf8())
                .getJSONArray("messages").getJSONObject(0).getString("content");
        assertEquals("Global prompt: hello", system2);
    }

    @Test
    public void localPathAppliesActiveStyleContextWhenNoAppPackage() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen.gguf";
        settings.prompt = "Global=${output}";
        settings.appPrompts.put("", "Ctx=${output}");

        AtomicReference<String> capturedSystem = new AtomicReference<>();
        AtomicReference<String> capturedUser = new AtomicReference<>();
        PostProcessor.LocalLlmRunner runner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                capturedSystem.set(systemPrompt);
                capturedUser.set(userPrompt);
                return "Refined locally.";
            }

            @Override
            public void cancel() {
            }
        };

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process("hola mundo", callback("ok:", "err:", outcome, done));
        assertTrue(done.await(5, TimeUnit.SECONDS));
        // Every local system prompt ends with the /no_think directive
        // (buildLocalPrompt appends it for the local engine only).
        assertEquals("Ctx=hola mundo\n/no_think", capturedSystem.get());
        assertEquals("Apply the instructions to the transcript above.", capturedUser.get());
        assertEquals("ok:Refined locally.", outcome.get());
    }

    /** Runner that records the prompts it is handed and answers with a
     *  fixed refinement, for the localised-prompt wiring tests. */
    private static final class CapturingLocalRunner implements PostProcessor.LocalLlmRunner {
        final AtomicReference<String> systemPrompt = new AtomicReference<>();
        final AtomicReference<String> userPrompt = new AtomicReference<>();

        @Override public boolean isAvailable() { return true; }

        @Override
        public boolean loadModel(String modelPath, int threads, int contextSize) {
            return true;
        }

        @Override
        public String generate(String system, String user, int maxTokens) {
            systemPrompt.set(system);
            userPrompt.set(user);
            return "Texto refinado.";
        }

        @Override public void cancel() { }
    }

    private String runLocalDictation(FakeSettings settings, CapturingLocalRunner runner,
                                     String text) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process(text, callback("ok:", "err:", outcome, done));
        assertTrue(done.await(5, TimeUnit.SECONDS));
        return outcome.get();
    }

    @Test
    public void localPathSwapsAnUnmodifiedPresetForItsLocalizedVariant() throws Exception {
        FakeSettings settings = localSettings();
        settings.prompt = "EN BASE ${output}";
        settings.defaultBuiltInBody = "factory default";
        settings.builtInProfileId = PromptProfiles.FORMAL_ID;
        settings.dictationLanguage = "es";
        CapturingLocalRunner runner = new CapturingLocalRunner();

        String outcome = runLocalDictation(settings, runner, "quiero ir el jueves");

        assertEquals("ok:Texto refinado.", outcome);
        // The Spanish formal body reached the engine, not the English one.
        assertTrue(runner.systemPrompt.get().startsWith("Eres un postprocesador"));
        assertTrue(runner.systemPrompt.get().contains("quiero ir el jueves"));
        assertTrue(runner.systemPrompt.get().contains("**Estilo - Formal:**"));
        assertFalse(runner.systemPrompt.get().contains("EN BASE"));
        assertEquals("Apply the instructions to the transcript above.", runner.userPrompt.get());
    }

    @Test
    public void localPathLocalizesTheDefaultCompactPrompt() throws Exception {
        FakeSettings settings = localSettings();
        settings.prompt = "factory default";
        settings.defaultBuiltInBody = "factory default";
        settings.dictationLanguage = "de";
        CapturingLocalRunner runner = new CapturingLocalRunner();

        String outcome = runLocalDictation(settings, runner, "wir treffen uns morgen");

        assertEquals("ok:Texto refinado.", outcome);
        assertTrue(runner.systemPrompt.get().startsWith("Bereinige das diktierte Transkript"));
        assertTrue(runner.systemPrompt.get().endsWith("/no_think"));
        assertEquals("wir treffen uns morgen", runner.userPrompt.get());
    }

    @Test
    public void localPathNeverSwapsACustomPrompt() throws Exception {
        FakeSettings settings = localSettings();
        settings.prompt = "Custom=${output}";
        settings.defaultBuiltInBody = "factory default";
        settings.builtInProfileId = null; // custom profile: nothing may be swapped
        settings.dictationLanguage = "es";
        CapturingLocalRunner runner = new CapturingLocalRunner();

        String outcome = runLocalDictation(settings, runner, "hola mundo");

        assertEquals("ok:Texto refinado.", outcome);
        assertEquals("Custom=hola mundo\n/no_think", runner.systemPrompt.get());
    }

    @Test
    public void localLlmReusesAppRulesContextPlaceholdersAndVoiceEditWithoutReadingApiKey()
            throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.key = "";
        settings.localModelPath = "/data/llm_models/qwen2.5-1.5b.gguf";
        settings.appPrompts.put("com.whatsapp",
                "App=${app_package} Before=${text_before} Out=${output}");
        settings.voiceEditEnabled = true;
        settings.voiceEditPrompt = "VOICE_EDIT Sel=${selected_text} Cmd=${output}";

        AtomicReference<String> capturedSystem = new AtomicReference<>();
        AtomicReference<String> capturedUser = new AtomicReference<>();
        PostProcessor.LocalLlmRunner fakeRunner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return "/data/llm_models/qwen2.5-1.5b.gguf".equals(modelPath);
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                capturedSystem.set(systemPrompt);
                capturedUser.set(userPrompt);
                return "Refined locally.";
            }

            @Override
            public void cancel() {
            }
        };

        // 1. Per-app prompt + single-pass context placeholders (no selected text).
        //    ctx1.textBeforeCursor ("Hello ${output}") ends mid-sentence, so
        //    NeuroSymbolicHarness cursor-continuation alignment lowercases "Refined" -> "refined".
        CountDownLatch done1 = new CountDownLatch(1);
        AtomicReference<String> out1 = new AtomicReference<>();
        PostProcessor p1 = new PostProcessor(settings, null, null, new Object(), fakeRunner, 5_000L);
        DictationContext ctx1 = DictationContext.of("com.whatsapp", "Hello ${output}", "");
        p1.process("hola mundo", ctx1, callback("ok:", "err:", out1, done1));

        assertTrue(done1.await(5, TimeUnit.SECONDS));
        assertEquals("ok:refined locally.", out1.get());
        assertFalse("local_llm must never touch readApiKey()", settings.readApiKeyCalled.get());
        assertEquals("App=com.whatsapp Before=Hello ${output} Out=hola mundo\n/no_think",
                capturedSystem.get());
        assertEquals("Apply the instructions to the transcript above.", capturedUser.get());

        // 2. Voice Edit Mode activates when selectedText is non-empty and app prompt omits ${selected_text}.
        CountDownLatch done2 = new CountDownLatch(1);
        AtomicReference<String> out2 = new AtomicReference<>();
        DictationContext ctx2 = DictationContext.of("com.whatsapp", "", "make this better");
        p1.process("translate to Spanish", ctx2, callback("ok:", "err:", out2, done2));

        assertTrue(done2.await(5, TimeUnit.SECONDS));
        assertEquals("ok:Refined locally.", out2.get());
        assertEquals("VOICE_EDIT Sel=make this better Cmd=translate to Spanish\n/no_think",
                capturedSystem.get());
    }

    @Test
    public void localLlmOwnerCancelInvokesRunnerCancelAndFallsBackToRaw() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen.gguf";

        CountDownLatch enteredGenerate = new CountDownLatch(1);
        CountDownLatch cancelInvoked = new CountDownLatch(1);
        PostProcessor.LocalLlmRunner blockingRunner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                enteredGenerate.countDown();
                try {
                    cancelInvoked.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
                return null;
            }

            @Override
            public void cancel() {
                cancelInvoked.countDown();
            }
        };

        Object owner = new Object();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        PostProcessor processor = new PostProcessor(
                settings, null, null, owner, blockingRunner, 30_000L);
        processor.process("raw transcript fallback", callback("ok:", "err:", outcome, done));

        assertTrue(enteredGenerate.await(5, TimeUnit.SECONDS));
        PostProcessor.cancelAllFor(owner);

        assertTrue("runner.cancel() must be invoked", cancelInvoked.await(5, TimeUnit.SECONDS));
        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:raw transcript fallback", outcome.get());
    }

    @Test
    public void localLlmBlankOrFailedGenerationFallsBackToRawTranscript() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen.gguf";

        PostProcessor.LocalLlmRunner blankRunner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                return "   ";
            }

            @Override
            public void cancel() {
            }
        };

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), blankRunner, 5_000L)
                .process("raw fallback text", callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:raw fallback text", outcome.get());
    }

    // Phase 5 — NeuroSymbolicHarness, OOM guard & idle auto-unload

    @Test
    public void localLlmAppliesHarnessCasingRestoreAndFallsBackOnNegationDrop() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen2.5-0.5b-q4_k_m.gguf";
        settings.ramTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB;

        AtomicReference<String> scriptedOutput = new AtomicReference<>(
                "Corrected text: Run postprocessor with q4_k_m.");
        AtomicInteger capturedMaxTokens = new AtomicInteger();
        PostProcessor.LocalLlmRunner runner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                capturedMaxTokens.set(maxTokens);
                return scriptedOutput.get();
            }

            @Override
            public void cancel() {
            }
        };

        PostProcessor processor = new PostProcessor(
                settings, null, null, new Object(), runner, 5_000L,
                path -> 400L * DeviceMemoryPolicy.MIB, null, -1L);

        // 1. Good output: preamble stripped, protected casing restored, adaptive maxTokens tight.
        CountDownLatch done1 = new CountDownLatch(1);
        AtomicReference<String> out1 = new AtomicReference<>();
        processor.process("run PostProcessor with Q4_K_M", DictationContext.EMPTY,
                callback("ok:", "err:", out1, done1));
        assertTrue(done1.await(5, TimeUnit.SECONDS));
        assertEquals("ok:Run PostProcessor with Q4_K_M.", out1.get());
        assertTrue("short dictation must use tight adaptive token budget",
                capturedMaxTokens.get() >= 48 && capturedMaxTokens.get() < 128);

        // 2. Hallucinated / negation-dropped output -> clean deterministicFallbackText.
        scriptedOutput.set("Quiero desplegar hoy.");
        CountDownLatch done2 = new CountDownLatch(1);
        AtomicReference<String> out2 = new AtomicReference<>();
        processor.process("no   no quiero desplegar hoy", DictationContext.EMPTY,
                callback("ok:", "err:", out2, done2));
        assertTrue(done2.await(5, TimeUnit.SECONDS));
        assertEquals("ok:no quiero desplegar hoy", out2.get());
    }

    @Test
    public void localLlmTooLargeModelSkipsLoadAndGenerateAndReturnsFallback() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen2.5-3b-q4_k_m.gguf";
        settings.ramTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB;

        AtomicInteger loadCalls = new AtomicInteger(0);
        AtomicInteger generateCalls = new AtomicInteger(0);
        PostProcessor.LocalLlmRunner runner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                loadCalls.incrementAndGet();
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                generateCalls.incrementAndGet();
                return "should not run";
            }

            @Override
            public void cancel() {
            }
        };

        // 2.0 GiB model on 4 GB baseline -> TOO_LARGE (> 950 MiB).
        PostProcessor processor = new PostProcessor(
                settings, null, null, new Object(), runner, 5_000L,
                path -> 2_000L * DeviceMemoryPolicy.MIB, null, -1L);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> out = new AtomicReference<>();
        processor.process("el el archivo final", DictationContext.EMPTY,
                callback("ok:", "err:", out, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:el archivo final", out.get());
        assertEquals("loadModel must be skipped for TOO_LARGE", 0, loadCalls.get());
        assertEquals("generate must be skipped for TOO_LARGE", 0, generateCalls.get());
    }

    @Test
    public void localLlmIdleAutoUnloadTriggersAfterDelayAndResetsOnNewRequest() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen2.5-0.5b-q4_k_m.gguf";
        settings.ramTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB;

        AtomicInteger unloadCount = new AtomicInteger(0);
        CountDownLatch unloadLatch = new CountDownLatch(1);
        PostProcessor.LocalLlmRunner runner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                return "Hola mundo.";
            }

            @Override
            public void cancel() {
            }

            @Override
            public void unloadIfLoaded() {
                unloadCount.incrementAndGet();
                unloadLatch.countDown();
            }
        };

        java.util.concurrent.ScheduledExecutorService testScheduler =
                Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread t = new Thread(r, "test-idle-unload");
                    t.setDaemon(true);
                    return t;
                });
        try {
            PostProcessor.IdleUnloadCoordinator coordinator =
                    new PostProcessor.IdleUnloadCoordinator(testScheduler);
            PostProcessor processor = new PostProcessor(
                    settings, null, null, new Object(), runner, 5_000L,
                    path -> 400L * DeviceMemoryPolicy.MIB, coordinator, 250L);

            // First request schedules unload in 250 ms.
            CountDownLatch done1 = new CountDownLatch(1);
            AtomicReference<String> out1 = new AtomicReference<>();
            processor.process("hola mundo", DictationContext.EMPTY,
                    callback("ok:", "err:", out1, done1));
            assertTrue(done1.await(5, TimeUnit.SECONDS));
            assertEquals("ok:Hola mundo.", out1.get());

            // Second request arrives after 80 ms (before expiry) -> resets timer!
            Thread.sleep(80L);
            assertEquals("must not have unloaded before expiry", 0, unloadCount.get());

            CountDownLatch done2 = new CountDownLatch(1);
            AtomicReference<String> out2 = new AtomicReference<>();
            processor.process("hola mundo", DictationContext.EMPTY,
                    callback("ok:", "err:", out2, done2));
            assertTrue(done2.await(5, TimeUnit.SECONDS));
            assertEquals("ok:Hola mundo.", out2.get());

            // After full idle window, unloadIfLoaded() fires exactly once.
            assertTrue("idle auto-unload must fire after delay",
                    unloadLatch.await(3, TimeUnit.SECONDS));
            Thread.sleep(100L);
            assertEquals("unload should fire once after reset", 1, unloadCount.get());
        } finally {
            testScheduler.shutdownNow();
        }
    }

    @Test
    public void localLlmBaseline4GbUnloadsImmediatelyAfterInference() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen2.5-0.5b-q4_k_m.gguf";
        settings.ramTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB;

        AtomicInteger unloadCount = new AtomicInteger(0);
        CountDownLatch unloadLatch = new CountDownLatch(1);
        PostProcessor.LocalLlmRunner runner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                return "Hola mundo.";
            }

            @Override
            public void cancel() {
            }

            @Override
            public void unloadIfLoaded() {
                unloadCount.incrementAndGet();
                unloadLatch.countDown();
            }
        };

        PostProcessor processor = new PostProcessor(
                settings, null, null, new Object(), runner, 5_000L,
                path -> 400L * DeviceMemoryPolicy.MIB, null, -1L);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> out = new AtomicReference<>();
        processor.process("hola mundo", DictationContext.EMPTY,
                callback("ok:", "err:", out, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:Hola mundo.", out.get());
        assertTrue("BASELINE_4GB must unload immediately after inference",
                unloadLatch.await(2, TimeUnit.SECONDS));
        assertEquals(1, unloadCount.get());
    }

    private static PostProcessor.LocalLlmRunner unloadCountingRunner(
            AtomicInteger unloadCount, CountDownLatch unloadLatch) {
        return new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                return "Hola mundo.";
            }

            @Override
            public void cancel() {
            }

            @Override
            public void unloadIfLoaded() {
                unloadCount.incrementAndGet();
                unloadLatch.countDown();
            }
        };
    }

    @Test
    public void localLlmNeverPreferenceKeepsTheModelLoadedOnTheBaselineTier() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen2.5-0.5b-q4_k_m.gguf";
        // BASELINE would unload immediately under the tier policy; the
        // user's NEVER choice must win and schedule nothing at all.
        settings.ramTier = DeviceMemoryPolicy.RamTier.BASELINE_4GB;
        settings.idleUnloadPreference = DeviceMemoryPolicy.IdleUnloadPreference.NEVER;

        AtomicInteger unloadCount = new AtomicInteger(0);
        CountDownLatch unloadLatch = new CountDownLatch(1);
        PostProcessor processor = new PostProcessor(
                settings, null, null, new Object(),
                unloadCountingRunner(unloadCount, unloadLatch), 5_000L,
                path -> 400L * DeviceMemoryPolicy.MIB, null, -1L);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> out = new AtomicReference<>();
        processor.process("hola mundo", DictationContext.EMPTY,
                callback("ok:", "err:", out, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:Hola mundo.", out.get());
        assertFalse("NEVER must not unload after inference",
                unloadLatch.await(700, TimeUnit.MILLISECONDS));
        assertEquals(0, unloadCount.get());
    }

    @Test
    public void localLlmImmediatePreferenceOverridesTheHighTierWindow() throws Exception {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen2.5-0.5b-q4_k_m.gguf";
        // HIGH would keep the model for 180 s under the tier policy;
        // the user's IMMEDIATE choice must win.
        settings.ramTier = DeviceMemoryPolicy.RamTier.HIGH_8GB_PLUS;
        settings.idleUnloadPreference = DeviceMemoryPolicy.IdleUnloadPreference.IMMEDIATE;

        AtomicInteger unloadCount = new AtomicInteger(0);
        CountDownLatch unloadLatch = new CountDownLatch(1);
        PostProcessor processor = new PostProcessor(
                settings, null, null, new Object(),
                unloadCountingRunner(unloadCount, unloadLatch), 5_000L,
                path -> 400L * DeviceMemoryPolicy.MIB, null, -1L);

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> out = new AtomicReference<>();
        processor.process("hola mundo", DictationContext.EMPTY,
                callback("ok:", "err:", out, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:Hola mundo.", out.get());
        assertTrue("IMMEDIATE must unload at once even on the HIGH tier",
                unloadLatch.await(2, TimeUnit.SECONDS));
        assertEquals(1, unloadCount.get());
    }

    // Audit branch 4 — local context fit: raise to the ceiling; the
    // dictation budget and the stored-body bound make a split path
    // unnecessary, so generation is always a single pass.

    /** Runner that echoes its user prompt back, so postVerify accepts it,
     *  and records the context size it was loaded with plus every prompt. */
    private static final class EchoLocalRunner implements PostProcessor.LocalLlmRunner {
        final AtomicInteger loadContextSize = new AtomicInteger(-1);
        final java.util.List<String> generatedUserPrompts =
                new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public boolean loadModel(String modelPath, int threads, int contextSize) {
            loadContextSize.set(contextSize);
            return true;
        }

        @Override
        public String generate(String systemPrompt, String userPrompt, int maxTokens) {
            generatedUserPrompts.add(userPrompt);
            return userPrompt;
        }

        @Override
        public void cancel() {
        }
    }

    private static FakeSettings localSettings() {
        FakeSettings settings = new FakeSettings();
        settings.providerId = SettingsManager.PROVIDER_LOCAL_LLM;
        settings.localModelPath = "/data/llm_models/qwen.gguf";
        return settings;
    }

    @Test
    public void localLlmRaisesContextSizeWhenPromptOverflowsConfiguredSize() throws Exception {
        FakeSettings settings = localSettings();
        settings.localContextSize = LocalLlmRouter.MIN_CONTEXT_SIZE;

        String[] sentences = {
                "El zorro marron salta sobre el perro perezoso del parque",
                "La reunion del equipo sera manana a primera hora del dia",
                "El informe trimestral recoge las ventas de todas las regiones",
                "La nueva version del programa incluye mejoras de rendimiento",
                "El tren de la tarde llega a la estacion central del barrio",
                "Las flores del jardin lucen preciosas durante la primavera",
                "El cocinero prepara la cena con ingredientes frescos del mercado",
                "La biblioteca abre sus puertas a los lectores cada manana",
                "El rio atraviesa el valle entre montanas cubiertas de nieve",
                "Los alumnos estudian la leccion antes del examen final",
                "La orquesta interpreta una sinfonia clasica en el teatro",
                "El faro guia a los barcos durante las noches de tormenta",
        };
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sentences.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(sentences[i]).append('.');
        }
        String dictation = sb.toString();

        EchoLocalRunner runner = new EchoLocalRunner();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process(dictation, DictationContext.EMPTY,
                        callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:" + dictation, outcome.get());
        assertEquals("one generation for a prompt that fits once raised",
                1, runner.generatedUserPrompts.size());
        assertTrue("context must be raised above the configured "
                        + settings.localContextSize + ", was " + runner.loadContextSize.get(),
                runner.loadContextSize.get() > settings.localContextSize);
        assertTrue("raised context must stay within the bridge ceiling",
                runner.loadContextSize.get() <= LocalLlmRouter.MAX_CONTEXT_SIZE);
    }

    /** Runner that counts its loads and generations and echoes its user
     *  prompt back, for the refinement-budget boundary tests. */
    private static final class CountingLocalRunner implements PostProcessor.LocalLlmRunner {
        final AtomicInteger loadCalls = new AtomicInteger();
        final AtomicInteger generateCalls = new AtomicInteger();

        @Override public boolean isAvailable() { return true; }

        @Override
        public boolean loadModel(String modelPath, int threads, int contextSize) {
            loadCalls.incrementAndGet();
            return true;
        }

        @Override
        public String generate(String systemPrompt, String userPrompt, int maxTokens) {
            generateCalls.incrementAndGet();
            return userPrompt;
        }

        @Override public void cancel() { }
    }

    private static String longDictation(int sentences) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < sentences; i++) {
            if (i > 0) sb.append(' ');
            sb.append("La frase ").append(i)
                    .append(" del dictado largo contiene palabras suficientes"
                            + " para sumar volumen.");
        }
        return sb.toString();
    }

    @Test
    public void localLlmRefinesAnOverBudgetDictationSegmentBySegment()
            throws Exception {
        FakeSettings settings = localSettings();
        // ~8,500 characters: beyond the refinement budget and beyond
        // every context size. This test REPLACES
        // localLlmDeliversDeterministicTextAboveTheRefinementBudget,
        // which pinned the budget gate's delivery of the deterministic
        // text with no model call at all: the maintainer abolished
        // that behaviour expressly (2026-12-28 — with the switch on,
        // the LLM is always attempted), so the characterisation is
        // substituted, not weakened. The new pin is stricter than the
        // old one: where the old test demanded zero generations, this
        // one demands a load and one generation per refinement
        // window, none of them carrying the whole text.
        String dictation = longDictation(110);
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation));
        int windows = NeuroSymbolicHarness
                .splitIntoRefinementSegments(dictation).size();
        assertTrue("the fixture must actually segment", windows > 1);

        EchoLocalRunner runner = new EchoLocalRunner();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process(dictation, DictationContext.EMPTY,
                        callback("ok:", "err:", outcome, done));

        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals("the full dictation is delivered, refined window by window",
                "ok:" + dictation, outcome.get());
        assertTrue("the model loaded for the segmented route",
                runner.loadContextSize.get() > 0);
        assertEquals("one generation per refinement window",
                windows, runner.generatedUserPrompts.size());
        for (String prompt : runner.generatedUserPrompts) {
            assertTrue("no generation ever carries the whole text",
                    prompt.length() < dictation.length());
            assertTrue("each generation is one window at the retry scale",
                    prompt.length()
                            <= NeuroSymbolicHarness.ECHO_RETRY_SEGMENT_MAX_CHARS);
        }
    }

    /** Runner whose second generation reproduces the D1 device leak
     *  (2027-01-01, draft 1.5.0): it opens by echoing the tail of its
     *  own system prompt — the reading context the prompt carries —
     *  with the echoed sentence's close softened to a comma, then the
     *  prompt's no-think directive itself, then the window's own text
     *  refined. Every other generation echoes its user prompt, which
     *  postVerify accepts. */
    private static final class DirectiveEchoRunner
            implements PostProcessor.LocalLlmRunner {
        final java.util.List<String> systemPrompts =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        final java.util.List<String> userPrompts =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        final AtomicInteger generateCalls = new AtomicInteger();

        @Override public boolean isAvailable() { return true; }

        @Override
        public boolean loadModel(String modelPath, int threads, int contextSize) {
            return true;
        }

        @Override
        public String generate(String systemPrompt, String userPrompt, int maxTokens) {
            systemPrompts.add(systemPrompt);
            userPrompts.add(userPrompt);
            if (generateCalls.incrementAndGet() != 2) {
                return userPrompt;
            }
            String source = null;
            int label = systemPrompt.indexOf("Text before cursor: ");
            if (label >= 0) {
                source = systemPrompt.substring(
                        label + "Text before cursor: ".length());
                int directive = source.lastIndexOf("\n/no_think");
                if (directive >= 0) source = source.substring(0, directive);
            }
            if (source == null || source.trim().isEmpty()) {
                source = userPrompts.get(0);
            }
            String tail = source.trim();
            int cut = tail.lastIndexOf(' ', Math.max(0, tail.length() - 60));
            if (cut > 0) tail = tail.substring(cut + 1);
            String echo = Character.toUpperCase(tail.charAt(0)) + tail.substring(1);
            String own = Character.toUpperCase(userPrompt.charAt(0))
                    + userPrompt.substring(1);
            return echo + ", / no_think " + own + ".";
        }

        @Override public void cancel() { }
    }

    @Test
    public void localLlmSegmentedRouteNeverDeliversThePromptDirective()
            throws Exception {
        FakeSettings settings = localSettings();
        // Over the refinement budget, so the segmented route runs;
        // unpunctuated raw text, so the windows are word cuts of the
        // retry scale — the Unamuno geometry of the device leak,
        // where the directive the local prompt ends with reached the
        // delivered text at a seam.
        String dictation = String.join(" ", new String[] {
                "salimos de casa antes del amanecer con las mochilas ligeras y la "
                        + "cantimplora llena hasta arriba de agua fresca del "
                        + "manantial de la sierra alta",
                "la carretera estaba vacía y el aire olía a pino y a tierra mojada "
                        + "de la lluvia del día anterior sobre la pista ancha que "
                        + "bordea el embalse quieto",
                "guardé la cuerda y las provisiones en el bolsillo lateral porque "
                        + "la idea era llegar al refugio antes de que cayera la "
                        + "primera luz del día",
                "la primera hora es la más fácil y el cuerpo va fresco mientras la "
                        + "cabeza todavía anda medio dormida y el camino se hace "
                        + "suave bajo las botas",
                "paramos junto a la fuente de piedra para beber y mirar el valle "
                        + "entero cubierto por una niebla baja que se deshacía "
                        + "despacio con el sol nuevo",
                "el sendero subía entre robles viejos y zarzas cargadas de moras "
                        + "maduras que manchaban los dedos y la boca de quien paraba "
                        + "a probarlas al pasar",
                "al llegar al collado el viento soplaba fuerte y frío y tuvimos "
                        + "que sujetar las gorras y abrocharnos las chaquetas hasta "
                        + "arriba del todo bien",
                "desde arriba se veía el pueblo entero con sus tejados rojos y la "
                        + "torre de la iglesia y el río brillando como una cinta de "
                        + "plata entre los campos",
                "bajamos por la ladera norte con cuidado porque las piedras "
                        + "sueltas rodaban bajo las botas y el musgo hacía resbalar "
                        + "cada paso sobre la roca",
                "comimos a la sombra de un castaño grande el pan y el queso y las "
                        + "nueces que traíamos envueltos en un paño de lino dentro "
                        + "de la mochila pequeña",
                "la vuelta se hizo larga y las piernas pesaban pero la luz de la "
                        + "tarde doraba los campos y el aire traía olor a leña y a "
                        + "cena temprana del pueblo",
                "guardamos las botas junto a la puerta y pusimos la ropa mojada a "
                        + "secar cerca de la estufa mientras hervía el agua para la "
                        + "sopa de la noche",
                "antes de dormir repasamos el mapa y marcamos con un lápiz la "
                        + "ruta del día siguiente que subía al pico alto por la cara "
                        + "este entre las peñas",
                "el silencio de la casa de piedra y el cansancio bueno del camino "
                        + "hicieron que el sueño llegara pronto y profundo hasta el "
                        + "canto del gallo ronco",
                "y al despertar el cielo estaba limpio y el aire quieto y supimos "
                        + "que el día sería largo y bueno para caminar hasta el "
                        + "puerto y volver con luz",
        });
        assertTrue(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation));
        java.util.List<String> windows =
                NeuroSymbolicHarness.splitIntoRefinementSegments(dictation);
        assertTrue("the fixture must actually segment", windows.size() > 2);

        DirectiveEchoRunner runner = new DirectiveEchoRunner();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process(dictation, DictationContext.EMPTY,
                        callback("ok:", "err:", outcome, done));

        assertTrue(done.await(10, TimeUnit.SECONDS));
        String delivered = outcome.get();
        assertTrue(delivered, delivered.startsWith("ok:"));
        assertTrue("every local system prompt ends with the directive",
                runner.systemPrompts.get(1).endsWith("/no_think"));
        assertFalse("the prompt directive must never reach the delivered text",
                delivered.contains("no_think"));
        // The contaminated window floors to its deterministic text:
        // its own words are delivered, the echo and the directive
        // are not.
        String secondWindow = windows.get(1);
        String probe = secondWindow.substring(
                30, Math.min(90, secondWindow.length()));
        assertTrue("the contaminated window contributes its deterministic text",
                delivered.contains(probe));
    }

    @Test
    public void localLlmStillRefinesJustBelowTheRefinementBudget() throws Exception {
        FakeSettings settings = localSettings();
        // ~1,550 characters ≈ 775 estimated tokens: below the budget, so
        // the LLM path runs and its (echoed) refinement is delivered.
        String dictation = longDictation(20);
        assertFalse(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation));

        CountingLocalRunner runner = new CountingLocalRunner();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process(dictation, DictationContext.EMPTY,
                        callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:" + dictation, outcome.get());
        assertEquals(1, runner.loadCalls.get());
        assertEquals("one single-pass generation below the budget",
                1, runner.generateCalls.get());
    }

    @Test
    public void localLlmSkipsGenerationWhenTheStoredBodyExceedsTheContextBound()
            throws Exception {
        FakeSettings settings = localSettings();
        // The D3 first-pass witness, inverted: a ~5,300-character
        // stored body (no placeholder) and a dictation below the
        // refinement budget. The budget guard measures the dictation
        // and lets this through, but the assembled prompt overflows
        // the bridge ceiling — on the pre-bound code the model loaded
        // at 4,096 and generate() ran twice, once per chunk. With the
        // bound, a body like this can no longer be stored, and a
        // legacy one that still reaches the local stage is refused
        // here: deterministic text, no load, no generation.
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 5300; i++) body.append('a');
        settings.prompt = body.toString();
        assertFalse(NeuroSymbolicHarness.promptBodyFitsLocalContext(settings.prompt));

        String dictation = longDictation(25);
        assertFalse(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation));

        CountingLocalRunner runner = new CountingLocalRunner();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process(dictation, DictationContext.EMPTY,
                        callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:" + dictation, outcome.get());
        assertEquals("no model load for an over-bound stored body",
                0, runner.loadCalls.get());
        assertEquals("no generation for an over-bound stored body",
                0, runner.generateCalls.get());
    }

    @Test
    public void localLlmRefinesInOnePassWithTheLargestStorableBody() throws Exception {
        FakeSettings settings = localSettings();
        // 5,062 alphabetic characters: the largest plain body whose
        // assembled worst case still fits the bound exactly.
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 5062; i++) body.append('a');
        settings.prompt = body.toString();
        assertTrue(NeuroSymbolicHarness.promptBodyFitsLocalContext(settings.prompt));

        String dictation = longDictation(25);
        assertFalse(NeuroSymbolicHarness.exceedsLlmRefinementBudget(dictation));

        EchoLocalRunner runner = new EchoLocalRunner();
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process(dictation, DictationContext.EMPTY,
                        callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:" + dictation, outcome.get());
        assertEquals("the whole dictation is generated in a single pass",
                1, runner.generatedUserPrompts.size());
        assertEquals("the fitted context rises to the bridge ceiling",
                LocalLlmRouter.MAX_CONTEXT_SIZE, runner.loadContextSize.get());
    }

    @Test
    public void localLlmFallsBackWhenTheRefinementPermutesSentences() throws Exception {
        FakeSettings settings = localSettings();
        String dictation = "primero reviso el correo de la mañana. "
                + "después preparo el informe de ventas.";

        PostProcessor.LocalLlmRunner runner = new PostProcessor.LocalLlmRunner() {
            @Override public boolean isAvailable() { return true; }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                return "Después preparo el informe de ventas. "
                        + "Primero reviso el correo de la mañana.";
            }

            @Override public void cancel() { }
        };

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .process(dictation, DictationContext.EMPTY,
                        callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("a permuted refinement is discarded for the deterministic text",
                "ok:" + dictation, outcome.get());
    }

    @Test
    public void localLlmInferenceTimeoutStartsAfterModelLoad() throws Exception {
        FakeSettings settings = localSettings();

        PostProcessor.LocalLlmRunner slowLoadRunner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                try {
                    Thread.sleep(600L);
                } catch (InterruptedException ignored) {
                }
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                return "Texto refinado.";
            }

            @Override
            public void cancel() {
            }
        };

        // Timeout (300 ms) shorter than the load (600 ms): the request must
        // still succeed, because the timeout budgets generation only — the
        // native load is not cancelable.
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), slowLoadRunner, 300L)
                .process("texto de prueba", DictationContext.EMPTY,
                        callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:Texto refinado.", outcome.get());
    }

    @Test
    public void localLlmHungGenerationIsResolvedByWatchdogAndQueueRecovers() throws Exception {
        FakeSettings settings = localSettings();

        CountDownLatch generationEntered = new CountDownLatch(1);
        CountDownLatch releaseGeneration = new CountDownLatch(1);
        AtomicInteger hungDeliveries = new AtomicInteger();
        PostProcessor.LocalLlmRunner hungRunner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                generationEntered.countDown();
                try {
                    releaseGeneration.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
                return "Too late.";
            }

            @Override
            public void cancel() {
                // A native generation that ignores the cancel flag: that
                // is exactly the failure this test exists for.
            }
        };

        CountDownLatch hungDone = new CountDownLatch(1);
        AtomicReference<String> hungOutcome = new AtomicReference<>();
        PostProcessor.PostProcessCallback hungCallback = new PostProcessor.PostProcessCallback() {
            @Override public void onSuccess(String text) {
                hungDeliveries.incrementAndGet();
                hungOutcome.set("ok:" + text);
                hungDone.countDown();
            }

            @Override public void onError(String error) {
                hungDeliveries.incrementAndGet();
                hungOutcome.set("err:" + error);
                hungDone.countDown();
            }
        };
        new PostProcessor(settings, null, null, new Object(), hungRunner, 500L)
                .process("dictado colgado", hungCallback);

        assertTrue(generationEntered.await(5, TimeUnit.SECONDS));
        // The in-task inference timer can only set the cancel flag, which
        // this runner ignores, and the task thread never returns: the
        // watchdog armed before the task was queued must deliver the
        // fallback itself, within its phase deadline.
        assertTrue("watchdog must resolve a hung generation",
                hungDone.await(10, TimeUnit.SECONDS));
        assertEquals("ok:dictado colgado", hungOutcome.get());
        assertFalse("a watchdog-resolved request must not stay in flight",
                PostProcessor.hasInFlightLocalRequests());

        // The poisoned executor was retired and recreated: a later
        // request on a healthy runner runs and refines normally instead
        // of queueing behind the stuck thread forever.
        CapturingLocalRunner healthyRunner = new CapturingLocalRunner();
        String outcome = runLocalDictation(settings, healthyRunner, "dictado sano");
        assertEquals("ok:Texto refinado.", outcome);

        // When the stuck native call finally returns, its late result
        // must not deliver a second callback.
        releaseGeneration.countDown();
        Thread.sleep(500L);
        assertEquals(1, hungDeliveries.get());
    }

    @Test
    public void localLlmDiagnosticExercisesTheLocalPromptPath() throws Exception {
        FakeSettings settings = localSettings();
        settings.prompt = "Custom prompt: ${output}";

        AtomicReference<String> capturedSystem = new AtomicReference<>();
        AtomicReference<String> capturedUser = new AtomicReference<>();
        PostProcessor.LocalLlmRunner runner = new PostProcessor.LocalLlmRunner() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean loadModel(String modelPath, int threads, int contextSize) {
                return true;
            }

            @Override
            public String generate(String systemPrompt, String userPrompt, int maxTokens) {
                capturedSystem.set(systemPrompt);
                capturedUser.set(userPrompt);
                return "POSTPROCESS_DIAGNOSTIC_OK";
            }

            @Override
            public void cancel() {
            }
        };

        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> outcome = new AtomicReference<>();
        new PostProcessor(settings, null, null, new Object(), runner, 5_000L)
                .testConnection(callback("ok:", "err:", outcome, done));

        assertTrue(done.await(5, TimeUnit.SECONDS));
        assertEquals("ok:POSTPROCESS_DIAGNOSTIC_OK", outcome.get());
        // The cloud rendering would inject the transcript into the custom
        // prompt and replace the user message; the local path must instead
        // carry the diagnostic instruction as the system prompt and the
        // diagnostic text itself as the user prompt.
        assertFalse("diagnostic must not use the cloud-rendered custom prompt",
                capturedSystem.get().contains("Custom prompt"));
        assertTrue(capturedSystem.get().contains("POSTPROCESS_DIAGNOSTIC_OK"));
        assertEquals("This is a diagnostic post-processing test.", capturedUser.get());
    }

}
