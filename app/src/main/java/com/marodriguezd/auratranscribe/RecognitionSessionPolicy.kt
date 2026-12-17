package com.marodriguezd.auratranscribe

class RecognitionSessionPolicy {

    private var currentSessionId = 0

    @Synchronized
    fun begin(): Int = ++currentSessionId

    @Synchronized
    fun cancel(): Int = ++currentSessionId

    @Synchronized
    fun accepts(sessionId: Int): Boolean = currentSessionId > 0 && sessionId == currentSessionId

    companion object {
        @JvmStatic
        fun isUsablePartial(text: String?): Boolean = text != null && text.trim().isNotEmpty()

        @JvmStatic
        fun preferredText(refined: String?, raw: String?): String? =
            if (refined != null && refined.trim().isNotEmpty()) refined else raw
    }
}
