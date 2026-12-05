package dev.notune.transcribe;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

final class CredentialOperations {
    interface Operation {
        boolean run();
    }

    interface Completion {
        void onCompleted(boolean success);
    }

    private final Executor lane;
    private final Consumer<String> failureReporter;

    CredentialOperations(Executor lane, Consumer<String> failureReporter) {
        if (lane == null || failureReporter == null) {
            throw new IllegalArgumentException("lane and failureReporter are required");
        }
        this.lane = lane;
        this.failureReporter = failureReporter;
    }

    void submit(Operation operation, Executor callbackExecutor, Completion completion) {
        if (operation == null) {
            throw new IllegalArgumentException("operation is required");
        }
        lane.execute(() -> {
            boolean success;
            try {
                success = operation.run();
            } catch (RuntimeException unexpected) {
                failureReporter.accept("Credential operation failed ("
                        + unexpected.getClass().getSimpleName() + ")");
                success = false;
            }
            if (completion == null || callbackExecutor == null) return;
            boolean result = success;
            callbackExecutor.execute(() -> completion.onCompleted(result));
        });
    }

    <T> void submitValue(Callable<T> operation, Executor callbackExecutor, Consumer<T> completion) {
        if (operation == null) {
            throw new IllegalArgumentException("operation is required");
        }
        lane.execute(() -> {
            T value = null;
            try {
                value = operation.call();
            } catch (Exception unexpected) {
                failureReporter.accept("Credential operation failed ("
                        + unexpected.getClass().getSimpleName() + ")");
            }
            if (completion == null || callbackExecutor == null) return;
            T delivered = value;
            callbackExecutor.execute(() -> completion.accept(delivered));
        });
    }
}
