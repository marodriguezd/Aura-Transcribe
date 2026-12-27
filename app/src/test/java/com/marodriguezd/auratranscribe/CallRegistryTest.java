package com.marodriguezd.auratranscribe;

import kotlin.jvm.functions.Function0;
import kotlin.reflect.KClass;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.EventListener;
import okhttp3.Request;
import okhttp3.Response;
import okio.Timeout;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class CallRegistryTest {

    private static final class FakeCall implements Call {
        private final Request request = new Request.Builder().url("https://example.com/call").build();
        private int cancels;

        int cancels() {
            return cancels;
        }

        @Override
        public Request request() {
            return request;
        }

        @Override
        public Response execute() {
            throw new UnsupportedOperationException("fake call");
        }

        @Override
        public void enqueue(Callback responseCallback) {
            throw new UnsupportedOperationException("fake call");
        }

        @Override
        public void cancel() {
            cancels++;
        }

        @Override
        public boolean isExecuted() {
            return false;
        }

        @Override
        public boolean isCanceled() {
            return cancels > 0;
        }

        @Override
        public Timeout timeout() {
            return new Timeout();
        }

        // OkHttp 5 added these five members to the Call interface; the fake
        // carries no tags and ignores event listeners.
        @Override
        public void addEventListener(EventListener eventListener) {
        }

        @Override
        public <T> T tag(KClass<T> type) {
            return null;
        }

        @Override
        public <T> T tag(Class<? extends T> type) {
            return null;
        }

        @Override
        public <T> T tag(KClass<T> type, Function0<? extends T> computeIfAbsent) {
            return computeIfAbsent.invoke();
        }

        @Override
        public <T> T tag(Class<T> type, Function0<? extends T> computeIfAbsent) {
            return computeIfAbsent.invoke();
        }

        @Override
        public FakeCall clone() {
            return new FakeCall();
        }
    }

    @Test
    public void ownerScopedCancelTouchesOnlyThatOwnersCalls() {
        Object popup = new Object();
        Object settings = new Object();
        FakeCall popupCall = new FakeCall();
        FakeCall settingsCall = new FakeCall();
        FakeCall ownerless = new FakeCall();
        PostProcessor.CallRegistry.register(popupCall, popup);
        PostProcessor.CallRegistry.register(settingsCall, settings);
        PostProcessor.CallRegistry.register(ownerless, null);

        PostProcessor.CallRegistry.cancelAllForOwner(popup);

        assertEquals(1, popupCall.cancels());
        assertEquals(0, settingsCall.cancels());
        assertEquals(0, ownerless.cancels());
    }

    @Test
    public void globalCancelAllAbortsEveryRegisteredCallOnce() {
        FakeCall first = new FakeCall();
        FakeCall second = new FakeCall();
        FakeCall ownerless = new FakeCall();
        PostProcessor.CallRegistry.register(first, new Object());
        PostProcessor.CallRegistry.register(second, new Object());
        PostProcessor.CallRegistry.register(ownerless, null);

        PostProcessor.CallRegistry.cancelAll();
        PostProcessor.CallRegistry.cancelAll();

        assertEquals(1, first.cancels());
        assertEquals(1, second.cancels());
        assertEquals(1, ownerless.cancels());
    }

    @Test
    public void unregisteredCallLeavesTheCancellationScope() {
        Object owner = new Object();
        FakeCall call = new FakeCall();
        PostProcessor.CallRegistry.register(call, owner);
        PostProcessor.CallRegistry.unregister(call);

        PostProcessor.CallRegistry.cancelAllForOwner(owner);

        assertEquals(0, call.cancels());
    }

    @Test
    public void nullOwnerNeverMatchesAndIsIgnoredByScopedCancel() {
        Object owner = new Object();
        FakeCall ownerless = new FakeCall();
        PostProcessor.CallRegistry.register(ownerless, null);

        PostProcessor.CallRegistry.cancelAllForOwner(owner);
        PostProcessor.CallRegistry.cancelAllForOwner(null);

        assertEquals(0, ownerless.cancels());
    }
}
