package com.marodriguezd.auratranscribe;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/**
 * Pure tests for {@link AppCategoryClassifier}: the curated package map
 * behind the Style screen's Automatic context mode.
 */
public class AppCategoryClassifierTest {

    @Test
    public void messengersAndSocialAppsArePersonal() {
        assertEquals(StyleContexts.PERSONAL, AppCategoryClassifier.classify("com.whatsapp"));
        assertEquals(StyleContexts.PERSONAL,
                AppCategoryClassifier.classify("org.telegram.messenger"));
        assertEquals(StyleContexts.PERSONAL,
                AppCategoryClassifier.classify("org.thoughtcrime.securesms"));
        assertEquals(StyleContexts.PERSONAL, AppCategoryClassifier.classify("com.facebook.orca"));
        assertEquals(StyleContexts.PERSONAL,
                AppCategoryClassifier.classify("com.google.android.apps.messaging"));
        assertEquals(StyleContexts.PERSONAL, AppCategoryClassifier.classify("com.discord"));
        assertEquals(StyleContexts.PERSONAL,
                AppCategoryClassifier.classify("com.instagram.android"));
    }

    @Test
    public void teamChatAndWorkToolsAreWork() {
        assertEquals(StyleContexts.WORK, AppCategoryClassifier.classify("com.Slack"));
        assertEquals(StyleContexts.WORK, AppCategoryClassifier.classify("com.microsoft.teams"));
        assertEquals(StyleContexts.WORK, AppCategoryClassifier.classify("us.zoom.videomeetings"));
        assertEquals(StyleContexts.WORK,
                AppCategoryClassifier.classify("com.google.android.apps.meetings"));
        assertEquals(StyleContexts.WORK, AppCategoryClassifier.classify("com.github.android"));
    }

    @Test
    public void mailClientsAreEmail() {
        assertEquals(StyleContexts.EMAIL, AppCategoryClassifier.classify("com.google.android.gm"));
        assertEquals(StyleContexts.EMAIL,
                AppCategoryClassifier.classify("com.microsoft.office.outlook"));
        assertEquals(StyleContexts.EMAIL, AppCategoryClassifier.classify("com.fsck.k9"));
        assertEquals(StyleContexts.EMAIL,
                AppCategoryClassifier.classify("com.samsung.android.email.provider"));
    }

    @Test
    public void docsNotesAndAiChatAreExplicitlyOther() {
        assertEquals(StyleContexts.OTHER,
                AppCategoryClassifier.classify("com.google.android.apps.docs"));
        assertEquals(StyleContexts.OTHER, AppCategoryClassifier.classify("com.google.android.keep"));
        assertEquals(StyleContexts.OTHER, AppCategoryClassifier.classify("com.notion.id"));
        assertEquals(StyleContexts.OTHER, AppCategoryClassifier.classify("com.openai.chatgpt"));
    }

    @Test
    public void unknownNullAndBlankPackagesAreOther() {
        assertEquals(StyleContexts.OTHER, AppCategoryClassifier.classify("com.example.unknown"));
        assertEquals(StyleContexts.OTHER, AppCategoryClassifier.classify(null));
        assertEquals(StyleContexts.OTHER, AppCategoryClassifier.classify(""));
        assertEquals(StyleContexts.OTHER, AppCategoryClassifier.classify("   "));
    }

    @Test
    public void matchingTrimsAndFoldsCase() {
        assertEquals(StyleContexts.PERSONAL,
                AppCategoryClassifier.classify("  com.whatsapp  "));
        assertEquals(StyleContexts.WORK, AppCategoryClassifier.classify("COM.SLACK"));
    }
}
