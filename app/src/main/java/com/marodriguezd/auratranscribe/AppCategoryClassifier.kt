package com.marodriguezd.auratranscribe

import java.util.Collections
import java.util.Locale

/**
 * Pure classifier from a target app's package name to a style context
 * ([StyleContexts.PERSONAL] / [StyleContexts.WORK] / [StyleContexts.EMAIL] /
 * [StyleContexts.OTHER]), used by the Style screen's Automatic mode: instead
 * of the user pinning one context for every dictation, the context follows
 * the app being dictated into, the way Wispr Flow's per-category Styles do.
 *
 * The map is a curated built-in list of major apps, matched exactly (after
 * trimming and lower-casing — package names are case-sensitive on Android,
 * but the curated keys are stored lower-case and the one famous mixed-case
 * package, `com.Slack`, is reached through the fold). Anything unknown, null
 * or blank classifies as [StyleContexts.OTHER]: the honest default, never a
 * guess at a more specific context.
 *
 * Category choices, where an app could sit in two:
 * - Consumer messengers and social apps (WhatsApp, Telegram, Signal,
 *   Messenger, Discord, Instagram, LINE, WeChat, Skype) are PERSONAL: their
 *   default use is personal chat, even though work communities exist on some.
 * - Team chat, meetings and professional tools (Slack, Teams, Zoom, Meet,
 *   LinkedIn, Asana, Trello, GitHub, Webex) are WORK.
 * - Dedicated mail clients (Gmail, Outlook, Yahoo Mail, K-9, Thunderbird,
 *   Samsung Email, Spark, BlueMail, Proton Mail) are EMAIL — Outlook is a
 *   mail client first, so it is not WORK.
 * - Documents, notes and AI chat apps (Docs, Keep, Notion, Evernote, Word,
 *   Todoist, ChatGPT) are listed explicitly as OTHER, mirroring Wispr Flow's
 *   "Other" category, so the intent is on record rather than left to the
 *   fallback.
 *
 * A per-app prompt rule still wins over this classification at resolution
 * time (see `SettingsManager.resolvePromptId`); the classifier only replaces
 * the manually pinned context.
 */
object AppCategoryClassifier {

    private val CATEGORIES: Map<String, String> = buildCategories()

    /** The style context for [packageName]; never null. */
    @JvmStatic
    fun classify(packageName: String?): String {
        if (packageName == null) return StyleContexts.OTHER
        val key = packageName.trim().lowercase(Locale.ROOT)
        if (key.isEmpty()) return StyleContexts.OTHER
        return CATEGORIES[key] ?: StyleContexts.OTHER
    }

    private fun buildCategories(): Map<String, String> {
        val map = HashMap<String, String>()

        // Personal: consumer messaging and social apps.
        map["com.whatsapp"] = StyleContexts.PERSONAL
        map["org.telegram.messenger"] = StyleContexts.PERSONAL
        map["org.telegram.messenger.web"] = StyleContexts.PERSONAL
        map["org.thoughtcrime.securesms"] = StyleContexts.PERSONAL
        map["com.facebook.orca"] = StyleContexts.PERSONAL
        map["com.facebook.katana"] = StyleContexts.PERSONAL
        map["com.google.android.apps.messaging"] = StyleContexts.PERSONAL
        map["com.samsung.android.messaging"] = StyleContexts.PERSONAL
        map["com.discord"] = StyleContexts.PERSONAL
        map["com.instagram.android"] = StyleContexts.PERSONAL
        map["com.snapchat.android"] = StyleContexts.PERSONAL
        map["jp.naver.line.android"] = StyleContexts.PERSONAL
        map["com.tencent.mm"] = StyleContexts.PERSONAL
        map["com.viber.voip"] = StyleContexts.PERSONAL
        map["com.skype.raider"] = StyleContexts.PERSONAL
        map["com.twitter.android"] = StyleContexts.PERSONAL
        map["com.bsky.app"] = StyleContexts.PERSONAL

        // Work: team chat, meetings and professional tools.
        map["com.slack"] = StyleContexts.WORK
        map["com.microsoft.teams"] = StyleContexts.WORK
        map["us.zoom.videomeetings"] = StyleContexts.WORK
        map["com.google.android.apps.meetings"] = StyleContexts.WORK
        map["com.cisco.webex.meetings"] = StyleContexts.WORK
        map["com.linkedin.android"] = StyleContexts.WORK
        map["com.asana.app"] = StyleContexts.WORK
        map["com.trello"] = StyleContexts.WORK
        map["com.github.android"] = StyleContexts.WORK

        // Email: dedicated mail clients.
        map["com.google.android.gm"] = StyleContexts.EMAIL
        map["com.microsoft.office.outlook"] = StyleContexts.EMAIL
        map["com.yahoo.mobile.client.android.mail"] = StyleContexts.EMAIL
        map["com.fsck.k9"] = StyleContexts.EMAIL
        map["net.thunderbird.android"] = StyleContexts.EMAIL
        map["com.samsung.android.email.provider"] = StyleContexts.EMAIL
        map["com.readdle.spark"] = StyleContexts.EMAIL
        map["me.bluemail.mail"] = StyleContexts.EMAIL
        map["com.protonmail.android"] = StyleContexts.EMAIL

        // Other, explicit: documents, notes and AI chat apps.
        map["com.google.android.apps.docs"] = StyleContexts.OTHER
        map["com.google.android.keep"] = StyleContexts.OTHER
        map["com.microsoft.office.word"] = StyleContexts.OTHER
        map["com.notion.id"] = StyleContexts.OTHER
        map["com.evernote"] = StyleContexts.OTHER
        map["com.todoist"] = StyleContexts.OTHER
        map["com.openai.chatgpt"] = StyleContexts.OTHER

        return Collections.unmodifiableMap(map)
    }
}
