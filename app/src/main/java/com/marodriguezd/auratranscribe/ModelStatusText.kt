package com.marodriguezd.auratranscribe

/**
 * What an engine status string means on the Models screen. The engine
 * reports its load state as free-form English strings over JNI (see
 * `engine.rs`: `ensure_loaded_from_thread` and `do_load`);
 * this classifier is the one place that decides which of them are fit to
 * show. Anything unrecognised is a [Kind.PROBLEM]: raw engine text
 * (exception messages, asset errors) must never reach the screen verbatim.
 */
object ModelStatusText {

    enum class Kind {
        READY,
        LOADING,
        PROBLEM,
    }

    @JvmStatic
    fun classify(status: String?): Kind {
        if (status == null) return Kind.PROBLEM
        val s = status.trim { it <= ' ' }
        // "Ready", plus the engine's ready notes ("Ready (this model
        // can't translate)", "Ready (note: Whisper Turbo translates
        // poorly; use another Whisper)"): happy states, shown as the
        // plain localised ready line.
        if (s == "Ready" || s.startsWith("Ready (")) return Kind.READY
        // "Loading model <file>..." from do_load, and the "Waiting for
        // model..." of a load already in flight in another thread.
        if (s.startsWith("Loading model ") || s == "Waiting for model...") {
            return Kind.LOADING
        }
        // "Error: ...", "Error loading <file>: ..." and anything else
        // the engine improvises: a problem, never shown raw.
        return Kind.PROBLEM
    }
}
