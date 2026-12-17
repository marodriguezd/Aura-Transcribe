package com.marodriguezd.auratranscribe

import java.util.concurrent.Callable
import java.util.concurrent.Executor
import java.util.function.Consumer

class CredentialOperations {
    fun interface Operation {
        fun run(): Boolean
    }

    fun interface Completion {
        fun onCompleted(success: Boolean)
    }

    private val lane: Executor
    private val failureReporter: Consumer<String>

    constructor(lane: Executor?, failureReporter: Consumer<String>?) {
        if (lane == null || failureReporter == null) {
            throw IllegalArgumentException("lane and failureReporter are required")
        }
        this.lane = lane
        this.failureReporter = failureReporter
    }

    fun submit(operation: Operation?, callbackExecutor: Executor?, completion: Completion?) {
        if (operation == null) throw IllegalArgumentException("operation is required")
        lane.execute {
            val success = try {
                operation.run()
            } catch (unexpected: RuntimeException) {
                failureReporter.accept("Credential operation failed ("
                        + unexpected.javaClass.simpleName + ")")
                false
            }
            if (completion == null || callbackExecutor == null) return@execute
            val result = success
            callbackExecutor.execute { completion.onCompleted(result) }
        }
    }

    fun <T> submitValue(operation: Callable<T>?, callbackExecutor: Executor?, completion: Consumer<T>?) {
        if (operation == null) throw IllegalArgumentException("operation is required")
        lane.execute {
            var value: T? = null
            try {
                value = operation.call()
            } catch (unexpected: Exception) {
                failureReporter.accept("Credential operation failed ("
                        + unexpected.javaClass.simpleName + ")")
            }
            if (completion == null || callbackExecutor == null) return@execute
            // The Java original delivers the value even when the operation
            // failed, in which case it is null; the cast only widens the
            // consumer's type argument so that null can be passed through.
            @Suppress("UNCHECKED_CAST")
            val delivered = completion as Consumer<T?>
            val result = value
            callbackExecutor.execute { delivered.accept(result) }
        }
    }
}
