package com.marodriguezd.auratranscribe

object NativeSessionPolicy {

    @JvmStatic
    fun shouldCancelOnTerminalError(
        status: String?,
        recording: Boolean,
        resultPending: Boolean,
    ): Boolean {
        if (status == null || !status.startsWith("Error")) return false
        return recording || resultPending
    }
}
