package com.marodriguezd.auratranscribe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression suite for the post-processing settings switch
 * (device-verified defect, 2026-12-27): the switch opened OFF —
 * with the screen's actions disabled-looking and its Save armed to
 * persist that OFF — while the stored preference was ON. The
 * switch had been fed by [SettingsManager.readPostProcessEnabled],
 * the capability resolution (stored marker AND credential / valid
 * local model / native engine) that status surfaces use to ask
 * "can refinement run right now". The switch instead edits the
 * stored preference, and the save path persists from the switch,
 * so the open state is now resolved by
 * [SettingsManager.resolveSwitchStateOnOpen]: the marker and
 * provider availability alone. These tests pin that the capability
 * legs never enter the switch's open state, by contrasting the two
 * resolutions over the same stored ON.
 */
class PostProcessSwitchBindingTest {

    @Test
    fun storedOnShowsOnForLocalLlmEvenWithoutModelOrNative() {
        assertTrue(
            "a stored ON must open ON for the local provider",
            SettingsManager.resolveSwitchStateOnOpen(
                true, SettingsManager.PROVIDER_LOCAL_LLM
            )
        )
        // The same stored ON under the capability resolution is OFF
        // without a valid model and the native engine — the value
        // the switch used to show, and then save back.
        assertFalse(
            "the capability resolution still answers 'cannot run' here",
            SettingsManager.resolvePostProcessEnabled(
                true, SettingsManager.PROVIDER_LOCAL_LLM,
                ApiKeyRead.absent(), false, false
            )
        )
    }

    @Test
    fun storedOnShowsOnForCloudProviderEvenWithoutCredential() {
        assertTrue(
            "a stored ON must open ON for a cloud provider",
            SettingsManager.resolveSwitchStateOnOpen(true, "groq")
        )
        assertFalse(
            "the capability resolution still requires the credential",
            SettingsManager.resolvePostProcessEnabled(
                true, "groq", ApiKeyRead.loaded("")
            )
        )
    }

    @Test
    fun storedOffShowsOffForEveryProviderKind() {
        assertFalse(
            SettingsManager.resolveSwitchStateOnOpen(
                false, SettingsManager.PROVIDER_LOCAL_LLM
            )
        )
        assertFalse(SettingsManager.resolveSwitchStateOnOpen(false, "groq"))
    }

    @Test
    fun unavailableProviderShowsOffEvenWithStoredOn() {
        assertFalse(
            "a removed provider id cannot present the preference as on",
            SettingsManager.resolveSwitchStateOnOpen(true, "local_s1")
        )
        assertFalse(SettingsManager.resolveSwitchStateOnOpen(true, null))
    }

    @Test
    fun everyCataloguedProviderShowsTheStoredState() {
        for (provider in SettingsManager.PROVIDERS) {
            assertTrue(
                "stored ON must open ON for " + provider.id,
                SettingsManager.resolveSwitchStateOnOpen(true, provider.id)
            )
            assertFalse(
                "stored OFF must open OFF for " + provider.id,
                SettingsManager.resolveSwitchStateOnOpen(false, provider.id)
            )
        }
    }
}
