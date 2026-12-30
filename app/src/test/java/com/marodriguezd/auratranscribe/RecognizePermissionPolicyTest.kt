package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.recognize.RecognizePermissionPolicy
import com.marodriguezd.auratranscribe.ui.recognize.RecognizePermissionUiState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The popup's permission resume rule (R-05): the settings
 * round trip may start the dictation only from the settled
 * denied state and only once the permission reads granted;
 * the prompt's own answer owns every other transition.
 */
class RecognizePermissionPolicyTest {

    @Test
    fun aGrantedReturnFromTheDeniedStateStartsTheDictation() {
        assertTrue(
            RecognizePermissionPolicy.shouldStartOnResume(
                RecognizePermissionUiState.DENIED,
                permissionGranted = true,
            ),
        )
    }

    @Test
    fun aStillDeniedReturnStartsNothing() {
        assertFalse(
            RecognizePermissionPolicy.shouldStartOnResume(
                RecognizePermissionUiState.DENIED,
                permissionGranted = false,
            ),
        )
    }

    @Test
    fun aReturnWhileThePromptIsOpenStartsNothing() {
        assertFalse(
            RecognizePermissionPolicy.shouldStartOnResume(
                RecognizePermissionUiState.PROMPTING,
                permissionGranted = true,
            ),
        )
    }

    @Test
    fun aReturnWithNoPermissionBusinessStartsNothing() {
        assertFalse(
            RecognizePermissionPolicy.shouldStartOnResume(
                RecognizePermissionUiState.NONE,
                permissionGranted = true,
            ),
        )
    }
}
