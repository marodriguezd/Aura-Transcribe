package com.marodriguezd.auratranscribe;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pure classifier from a target app's package name to a style context
 * ({@link StyleContexts#PERSONAL} / {@link StyleContexts#WORK} /
 * {@link StyleContexts#EMAIL} / {@link StyleContexts#OTHER}), used by the
 * Style screen's Automatic mode: instead of the user pinning one context
 * for every dictation, the context follows the app being dictated into,
 * the way Wispr Flow's per-category Styles do.
 *
 * <p>The map is a curated built-in list of major apps, matched exactly
 * (after trimming and lower-casing — package names are case-sensitive on
 * Android, but the curated keys are stored lower-case and the one famous
 * mixed-case package, {@code com.Slack}, is reached through the fold).
 * Anything unknown, null or blank classifies as
 * {@link StyleContexts#OTHER}: the honest default, never a guess at a
 * more specific context.
 *
 * <p>Category choices, where an app could sit in two:
 * <ul>
 *   <li>Consumer messengers and social apps (WhatsApp, Telegram, Signal,
 *       Messenger, Discord, Instagram, LINE, WeChat, Skype) are
 *       {@code PERSONAL}: their default use is personal chat, even though
 *       work communities exist on some of them.</li>
 *   <li>Team chat, meetings and professional tools (Slack, Teams, Zoom,
 *       Meet, LinkedIn, Asana, Trello, GitHub, Webex) are {@code WORK}.</li>
 *   <li>Dedicated mail clients (Gmail, Outlook, Yahoo Mail, K-9,
 *       Thunderbird, Samsung Email, Spark, BlueMail, Proton Mail) are
 *       {@code EMAIL} — Outlook is a mail client first, so it is not
 *       {@code WORK}.</li>
 *   <li>Documents, notes and AI chat apps (Docs, Keep, Notion, Evernote,
 *       Word, Todoist, ChatGPT) are listed explicitly as {@code OTHER},
 *       mirroring Wispr Flow's "Other" category, so the intent is on
 *       record rather than left to the fallback.</li>
 * </ul>
 *
 * <p>A per-app prompt rule still wins over this classification at
 * resolution time (see {@code SettingsManager.resolvePromptId}); the
 * classifier only replaces the manually pinned context.
 */
public final class AppCategoryClassifier {

    private static final Map<String, String> CATEGORIES = buildCategories();

    private AppCategoryClassifier() {
    }

    /** The style context for {@code packageName}; never null. */
    public static String classify(String packageName) {
        if (packageName == null) return StyleContexts.OTHER;
        String key = packageName.trim().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) return StyleContexts.OTHER;
        String category = CATEGORIES.get(key);
        return category != null ? category : StyleContexts.OTHER;
    }

    private static Map<String, String> buildCategories() {
        Map<String, String> map = new HashMap<>();

        // Personal: consumer messaging and social apps.
        map.put("com.whatsapp", StyleContexts.PERSONAL);
        map.put("org.telegram.messenger", StyleContexts.PERSONAL);
        map.put("org.telegram.messenger.web", StyleContexts.PERSONAL);
        map.put("org.thoughtcrime.securesms", StyleContexts.PERSONAL);
        map.put("com.facebook.orca", StyleContexts.PERSONAL);
        map.put("com.facebook.katana", StyleContexts.PERSONAL);
        map.put("com.google.android.apps.messaging", StyleContexts.PERSONAL);
        map.put("com.samsung.android.messaging", StyleContexts.PERSONAL);
        map.put("com.discord", StyleContexts.PERSONAL);
        map.put("com.instagram.android", StyleContexts.PERSONAL);
        map.put("com.snapchat.android", StyleContexts.PERSONAL);
        map.put("jp.naver.line.android", StyleContexts.PERSONAL);
        map.put("com.tencent.mm", StyleContexts.PERSONAL);
        map.put("com.viber.voip", StyleContexts.PERSONAL);
        map.put("com.skype.raider", StyleContexts.PERSONAL);
        map.put("com.twitter.android", StyleContexts.PERSONAL);
        map.put("com.bsky.app", StyleContexts.PERSONAL);

        // Work: team chat, meetings and professional tools.
        map.put("com.slack", StyleContexts.WORK);
        map.put("com.microsoft.teams", StyleContexts.WORK);
        map.put("us.zoom.videomeetings", StyleContexts.WORK);
        map.put("com.google.android.apps.meetings", StyleContexts.WORK);
        map.put("com.cisco.webex.meetings", StyleContexts.WORK);
        map.put("com.linkedin.android", StyleContexts.WORK);
        map.put("com.asana.app", StyleContexts.WORK);
        map.put("com.trello", StyleContexts.WORK);
        map.put("com.github.android", StyleContexts.WORK);

        // Email: dedicated mail clients.
        map.put("com.google.android.gm", StyleContexts.EMAIL);
        map.put("com.microsoft.office.outlook", StyleContexts.EMAIL);
        map.put("com.yahoo.mobile.client.android.mail", StyleContexts.EMAIL);
        map.put("com.fsck.k9", StyleContexts.EMAIL);
        map.put("net.thunderbird.android", StyleContexts.EMAIL);
        map.put("com.samsung.android.email.provider", StyleContexts.EMAIL);
        map.put("com.readdle.spark", StyleContexts.EMAIL);
        map.put("me.bluemail.mail", StyleContexts.EMAIL);
        map.put("com.protonmail.android", StyleContexts.EMAIL);

        // Other, explicit: documents, notes and AI chat apps.
        map.put("com.google.android.apps.docs", StyleContexts.OTHER);
        map.put("com.google.android.keep", StyleContexts.OTHER);
        map.put("com.microsoft.office.word", StyleContexts.OTHER);
        map.put("com.notion.id", StyleContexts.OTHER);
        map.put("com.evernote", StyleContexts.OTHER);
        map.put("com.todoist", StyleContexts.OTHER);
        map.put("com.openai.chatgpt", StyleContexts.OTHER);

        return Collections.unmodifiableMap(map);
    }
}
