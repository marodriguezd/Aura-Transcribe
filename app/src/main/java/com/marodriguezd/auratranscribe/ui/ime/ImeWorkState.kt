package com.marodriguezd.auratranscribe.ui.ime

import com.marodriguezd.auratranscribe.ui.components.AuraWorkState

/**
 * The IME snapshot's place in the visual phase's work-state
 * grammar ([AuraWorkState], DV-4): which presentation state the
 * grown dictation panel speaks while the surface works.
 *
 * The mapping is deliberately only as wide as the snapshot is
 * honest. [ImeUiState] carries no problem bit: the service's
 * problem line (an engine status starting with "Error") reaches
 * the composition as a status string with the record surface
 * disabled, and telling that state apart from the engine's
 * transient "Waiting" during session start — same field shape,
 * opposite meaning — is not possible from the snapshot alone.
 * So the grammar's ERROR register is **not** derived here: the
 * problem line keeps the status row's quiet presentation it has
 * always had, and this mapping speaks only for the two states the
 * snapshot names outright.
 */
fun ImeUiState.workState(): AuraWorkState = when {
    recording -> AuraWorkState.RECORDING
    resultPending -> AuraWorkState.REFINING
    else -> AuraWorkState.READY
}

/**
 * Whether the grown state panel is on stage: exactly while a
 * dictation is live or a result is in flight — the same rule that
 * has governed the cancel action's visibility since the View era
 * ([ImeUiState.cancelVisible]), so the panel and the cancel (in
 * the status row's leading seat since V6R) appear and leave
 * together, by cut, never mid-state.
 */
val ImeUiState.statePanelVisible: Boolean
    get() = recording || resultPending
