package com.marodriguezd.auratranscribe.ui.recognize

/**
 * The dictation popup's microphone-permission presentation
 * (§2.6's state grammar, applied to this seat by the R-05
 * correction): the panel's permission life is three states,
 * kept apart from the session's own status word so the denied
 * state never has to impersonate it.
 *
 * - [NONE]: no permission business on screen — the panel is
 *   the session's (listening, processing, engine states).
 * - [PROMPTING]: the system permission dialog is open over
 *   the panel. The panel waits in the grammar's neutral READY
 *   register — the error presentation is never anticipated
 *   before the user has answered.
 * - [DENIED]: the prompt was answered with a denial (or the
 *   surface was opened already denied). The panel settles on
 *   the grammar's ERROR register: a brief error-tinted header
 *   over the explanatory body, no confirm tile and no live
 *   bars — only the close and the way out to the system
 *   settings where the permission can be granted.
 */
enum class RecognizePermissionUiState {
    NONE,
    PROMPTING,
    DENIED,
}

/**
 * The one permission decision the activity's lifecycle makes
 * outside the prompt's own answer: whether returning to the
 * surface may start the dictation the surface was opened for.
 */
object RecognizePermissionPolicy {

    /**
     * The denied state's settings action is a round trip: the
     * user leaves for the system settings, grants the
     * permission there and comes back. That return may start
     * the dictation — but only from the settled [DENIED] state
     * and only once the permission actually reads granted.
     * Every other return is not this surface's to act on: the
     * prompt's own answer owns the [PROMPTING] transitions, and
     * a session already running owns its [NONE] returns.
     */
    fun shouldStartOnResume(
        state: RecognizePermissionUiState,
        permissionGranted: Boolean,
    ): Boolean =
        state == RecognizePermissionUiState.DENIED && permissionGranted
}
