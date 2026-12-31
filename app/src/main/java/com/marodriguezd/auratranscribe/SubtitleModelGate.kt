package com.marodriguezd.auratranscribe

/**
 * The live-subtitles start gate (live-subtitles design, Pieza 5 —
 * "encendido hilado"): before the MediaProjection consent, the start
 * flow checks where the phone stands model-wise and offers, inside
 * the flow itself, the coherent way out of every state that is not
 * ready. No state is a dead end and nothing happens in silence: the
 * screen renders exactly the [offers] of the evaluated [State].
 *
 * The check is pure file logic, in the [ModelPacks.pieceState]
 * pattern: the caller hands over the ASR catalogue, a listing of
 * `filesDir()/models/` (file name → length) and the `active_model`
 * marker's content. Presence of the Nemotron — the streaming
 * surface's engine — is judged by the house rule (critique L3): the
 * catalog file present with the catalog's exact size; a partial or
 * foreign file of the same name does not count as installed.
 *
 * The states distinguish what the session would actually do, because
 * the engine loads the model the `active_model` marker names
 * (AGENTS.md §9): the Nemotron streams only while it is that model.
 * An installed-but-inactive Nemotron therefore gets its own states,
 * split by whether another model is active to fall back on in batch
 * mode — with no active model there is no batch regime to offer, so
 * that state offers activation or nothing.
 */
object SubtitleModelGate {

    /** Where the phone stands, model-wise, when subtitles start. */
    enum class State {
        /** The Nemotron is installed and active: start at once. */
        READY,

        /** No speech model is installed at all. */
        NO_MODEL,

        /** A model is installed (or active) but the Nemotron is not. */
        NEMOTRON_MISSING,

        /**
         * The Nemotron is installed but another model is active:
         * subtitles could run in batch on the active model.
         */
        NEMOTRON_INACTIVE_WITH_BATCH,

        /**
         * The Nemotron is installed but no model is active:
         * subtitles cannot run until it is activated.
         */
        NEMOTRON_INACTIVE_NO_BATCH,
    }

    /** One action the gate offers in a state. */
    enum class Offer {
        /** Proceed to the start flow with no dialog. */
        START_NOW,

        /**
         * Download the Nemotron and make it the active model in the
         * same gesture (the download service's
         * `startDownloadAndActivate` semantics), then start.
         */
        DOWNLOAD_AND_ACTIVATE,

        /**
         * Download the Nemotron without touching the active model;
         * the flow re-checks when it lands and lands on the
         * activation offer.
         */
        DOWNLOAD_ONLY,

        /**
         * Make the installed Nemotron the active model — declared in
         * the offer itself: it becomes the dictation model too.
         */
        ACTIVATE,

        /**
         * Start without touching the active model: the session runs
         * in batch on it, a regime the dialog declares before the tap.
         */
        CONTINUE_IN_BATCH,
    }

    /**
     * The state for a directory listing and an active-model marker.
     * [installedFiles] maps file name → length for the models
     * directory (a missing map reads as an empty directory);
     * [activeModelFile] is the marker's content (null/empty = no
     * active model). An active marker counts only when the engine
     * could actually load what it names: a file the listing does
     * not hold, or a catalog file present at any size but the
     * catalog's, is no active model — a partial Nemotron download
     * named by the marker is a missing model with a repair offer,
     * not a fallback.
     */
    @JvmStatic
    fun evaluate(
        entries: Array<ModelDownloadCatalog.Entry>,
        installedFiles: Map<String, Long>?,
        activeModelFile: String?,
    ): State {
        val nemotron = entries.firstOrNull { it.key == ModelLanguageGrades.NEMOTRON }
        val nemotronInstalled = nemotron != null &&
            ModelPacks.pieceState(nemotron.fileName, nemotron.sizeBytes, installedFiles) ==
            ModelPacks.PieceState.INSTALLED
        val active = activeModelFile?.takeIf { it.isNotEmpty() }
        val activeEntry = active?.let { name ->
            entries.firstOrNull { it.fileName == name }
        }
        val activePresent = when {
            active == null -> false
            activeEntry != null ->
                ModelPacks.pieceState(
                    activeEntry.fileName, activeEntry.sizeBytes, installedFiles,
                ) == ModelPacks.PieceState.INSTALLED
            else -> installedFiles?.containsKey(active) == true
        }

        if (nemotronInstalled && active == nemotron?.fileName) return State.READY

        if (nemotronInstalled) {
            val otherActive = activePresent && active != nemotron?.fileName
            return if (otherActive) {
                State.NEMOTRON_INACTIVE_WITH_BATCH
            } else {
                State.NEMOTRON_INACTIVE_NO_BATCH
            }
        }

        val anyInstalled = entries.any {
            ModelPacks.pieceState(it.fileName, it.sizeBytes, installedFiles) ==
                ModelPacks.PieceState.INSTALLED
        }
        return if (anyInstalled || activePresent) {
            State.NEMOTRON_MISSING
        } else {
            State.NO_MODEL
        }
    }

    /** The offers of a state, in the order the dialog presents them. */
    @JvmStatic
    fun offers(state: State): List<Offer> = when (state) {
        State.READY -> listOf(Offer.START_NOW)
        State.NO_MODEL, State.NEMOTRON_MISSING ->
            listOf(Offer.DOWNLOAD_AND_ACTIVATE, Offer.DOWNLOAD_ONLY)
        State.NEMOTRON_INACTIVE_WITH_BATCH ->
            listOf(Offer.ACTIVATE, Offer.CONTINUE_IN_BATCH)
        State.NEMOTRON_INACTIVE_NO_BATCH -> listOf(Offer.ACTIVATE)
    }
}
