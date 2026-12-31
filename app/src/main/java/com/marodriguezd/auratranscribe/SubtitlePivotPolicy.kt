package com.marodriguezd.auratranscribe

/**
 * The translation route policy (Pieza 6a; grill T5): a sentence whose
 * direct language pair the engine cannot serve is bridged through
 * English — source → English → target — in the same serial queue, and
 * the session declares it (the strip's "via English" line). Nothing
 * degrades in silence.
 *
 * The registered reading of T5's "floja" (design L2): ML Kit exposes
 * no per-pair quality signal, so "weak" is operationalised as "the
 * pair the engine cannot serve" — its declared unavailability or
 * failure is the observable trigger, never a runtime quality
 * judgement. A pair involving English itself never pivots (English
 * is the bridge; there is nothing behind it), and neither does a
 * same-language or malformed pair: those run direct and fail
 * declared, exactly as before.
 *
 * Pure logic, JVM-tested: the engine ([OnDeviceSubtitleTranslator])
 * asks this policy where a pair routes once its direct route is
 * known — served, or declared unservable — and runs the legs the
 * policy names.
 */
object SubtitlePivotPolicy {

    /** The bridge language every pivot passes through. */
    const val PIVOT_CODE = "en"

    enum class Route {
        DIRECT,
        PIVOT
    }

    /**
     * Whether a pair may be bridged at all: two distinct, real codes,
     * neither of them the bridge language itself.
     */
    fun canPivot(sourceCode: String?, targetCode: String?): Boolean {
        if (sourceCode == null || targetCode == null) return false
        if (sourceCode == targetCode) return false
        return sourceCode != PIVOT_CODE && targetCode != PIVOT_CODE
    }

    /**
     * Where a pair routes. A pair the engine serves runs [Route.DIRECT];
     * a pair it declared unservable runs [Route.PIVOT] when it can be
     * bridged, and stays [Route.DIRECT] — to fail declared — when it
     * cannot.
     */
    fun route(sourceCode: String?, targetCode: String?, directServable: Boolean): Route {
        return if (!directServable && canPivot(sourceCode, targetCode)) {
            Route.PIVOT
        } else {
            Route.DIRECT
        }
    }

    /** The legs a route runs, in order, as (source, target) pairs. */
    fun legs(
        sourceCode: String,
        targetCode: String,
        route: Route
    ): List<Pair<String, String>> {
        return when (route) {
            Route.DIRECT -> listOf(sourceCode to targetCode)
            Route.PIVOT -> listOf(
                sourceCode to PIVOT_CODE,
                PIVOT_CODE to targetCode
            )
        }
    }
}
