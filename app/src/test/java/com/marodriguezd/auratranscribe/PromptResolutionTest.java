package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;

/**
 * Pure tests for the prompt resolution chain wired in
 * {@link SettingsManager#resolvePromptId}: a per-app rule wins over the
 * active dictation context, which wins over the global profile.
 */
public class PromptResolutionTest {

    private static final Set<String> AVAILABLE = new HashSet<>(Arrays.asList(
            PromptProfiles.DEFAULT_ID, PromptProfiles.FORMAL_ID,
            PromptProfiles.CASUAL_ID, PromptProfiles.VERY_CASUAL_ID,
            PromptProfiles.EXCITED_ID));

    private static String resolve(Map<String, String> appRules, Map<String, String> styleRules,
                                  String activeContext, String appPackage, String fallback) {
        return SettingsManager.resolvePromptId(
                appRules, styleRules, activeContext, appPackage, fallback, AVAILABLE);
    }

    private static String resolveAuto(Map<String, String> appRules,
                                      Map<String, String> styleRules,
                                      String activeContext, String appPackage, String fallback) {
        return SettingsManager.resolvePromptId(
                appRules, styleRules, activeContext, true, appPackage, fallback, AVAILABLE);
    }

    @Test
    public void noRulesFallsBackToTheGlobalProfile() {
        assertEquals(PromptProfiles.DEFAULT_ID,
                resolve(Collections.emptyMap(), Collections.emptyMap(),
                        null, "com.whatsapp", PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.CASUAL_ID,
                resolve(Collections.emptyMap(), Collections.emptyMap(),
                        null, null, PromptProfiles.CASUAL_ID));
    }

    @Test
    public void activeContextBeatsTheGlobalProfile() {
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.WORK, PromptProfiles.FORMAL_ID);
        assertEquals(PromptProfiles.FORMAL_ID,
                resolve(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, "com.whatsapp", PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.FORMAL_ID,
                resolve(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, "", PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.FORMAL_ID,
                resolve(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, null, PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void excitedResolvesThroughTheChainLikeAnyPreset() {
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.WORK, PromptProfiles.EXCITED_ID);
        assertEquals(PromptProfiles.EXCITED_ID,
                resolve(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, "com.whatsapp", PromptProfiles.DEFAULT_ID));
        Map<String, String> appRules = new HashMap<>();
        appRules.put("com.whatsapp", PromptProfiles.EXCITED_ID);
        assertEquals(PromptProfiles.EXCITED_ID,
                resolve(appRules, Collections.emptyMap(),
                        null, "com.whatsapp", PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.EXCITED_ID,
                resolve(Collections.emptyMap(), Collections.emptyMap(),
                        null, null, PromptProfiles.EXCITED_ID));
    }

    @Test
    public void contextWithoutARuleKeepsTheGlobalProfile() {
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.WORK, PromptProfiles.FORMAL_ID);
        assertEquals(PromptProfiles.DEFAULT_ID,
                resolve(Collections.emptyMap(), styleRules,
                        StyleContexts.EMAIL, "com.whatsapp", PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.DEFAULT_ID,
                resolve(Collections.emptyMap(), Collections.emptyMap(),
                        StyleContexts.WORK, "com.whatsapp", PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void perAppRuleBeatsTheActiveContext() {
        Map<String, String> appRules = new HashMap<>();
        appRules.put("com.whatsapp", PromptProfiles.CASUAL_ID);
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.WORK, PromptProfiles.FORMAL_ID);
        assertEquals(PromptProfiles.CASUAL_ID,
                resolve(appRules, styleRules,
                        StyleContexts.WORK, "com.whatsapp", PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.FORMAL_ID,
                resolve(appRules, styleRules,
                        StyleContexts.WORK, "org.telegram.messenger",
                        PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void autoClassifiesTheTargetAppIntoItsContext() {
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.PERSONAL, PromptProfiles.CASUAL_ID);
        styleRules.put(StyleContexts.WORK, PromptProfiles.FORMAL_ID);
        styleRules.put(StyleContexts.EMAIL, PromptProfiles.FORMAL_ID);
        // No context pinned: Automatic derives it from the target app.
        assertEquals(PromptProfiles.CASUAL_ID,
                resolveAuto(Collections.emptyMap(), styleRules,
                        null, "com.whatsapp", PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.FORMAL_ID,
                resolveAuto(Collections.emptyMap(), styleRules,
                        null, "com.Slack", PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.FORMAL_ID,
                resolveAuto(Collections.emptyMap(), styleRules,
                        null, "com.google.android.gm", PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void autoReplacesThePinnedContextWhenAPackageIsKnown() {
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.PERSONAL, PromptProfiles.CASUAL_ID);
        styleRules.put(StyleContexts.WORK, PromptProfiles.FORMAL_ID);
        // Pinned to Work, but the dictation lands in WhatsApp: Personal.
        assertEquals(PromptProfiles.CASUAL_ID,
                resolveAuto(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, "com.whatsapp", PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void autoWithoutAPackageKeepsThePinnedContext() {
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.WORK, PromptProfiles.FORMAL_ID);
        assertEquals(PromptProfiles.FORMAL_ID,
                resolveAuto(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, null, PromptProfiles.DEFAULT_ID));
        assertEquals(PromptProfiles.FORMAL_ID,
                resolveAuto(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, "", PromptProfiles.DEFAULT_ID));
        // And with nothing pinned either, the global profile applies.
        assertEquals(PromptProfiles.DEFAULT_ID,
                resolveAuto(Collections.emptyMap(), styleRules,
                        null, null, PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void autoUnknownAppFallsToTheOtherContext() {
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.OTHER, PromptProfiles.VERY_CASUAL_ID);
        styleRules.put(StyleContexts.WORK, PromptProfiles.FORMAL_ID);
        assertEquals(PromptProfiles.VERY_CASUAL_ID,
                resolveAuto(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, "com.example.unknown",
                        PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void perAppRuleStillBeatsTheAutoClassification() {
        Map<String, String> appRules = new HashMap<>();
        appRules.put("com.whatsapp", PromptProfiles.FORMAL_ID);
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.PERSONAL, PromptProfiles.CASUAL_ID);
        assertEquals(PromptProfiles.FORMAL_ID,
                resolveAuto(appRules, styleRules,
                        null, "com.whatsapp", PromptProfiles.DEFAULT_ID));
    }

    @Test
    public void deletedProfileInAContextRuleFallsBack() {
        Map<String, String> styleRules = new HashMap<>();
        styleRules.put(StyleContexts.WORK, "Deleted profile");
        assertEquals(PromptProfiles.DEFAULT_ID,
                resolve(Collections.emptyMap(), styleRules,
                        StyleContexts.WORK, "com.whatsapp", PromptProfiles.DEFAULT_ID));
        Map<String, String> appRules = new HashMap<>();
        appRules.put("com.whatsapp", "Deleted profile");
        assertEquals(PromptProfiles.FORMAL_ID,
                resolve(appRules, styleRules,
                        StyleContexts.WORK, "com.whatsapp", PromptProfiles.FORMAL_ID));
    }
}
