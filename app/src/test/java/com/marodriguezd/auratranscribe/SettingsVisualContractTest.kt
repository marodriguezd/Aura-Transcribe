package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's V3 Ajustes (DV-6.4 ·
 * S1 «Grupos en cristal»), in the [RepoSource] pattern of
 * `HomeVisualContractTest`: S1 is skin, not architecture, so what
 * no JVM seam can exercise — the five groups rendered as cards
 * through one shape (flat in the similarity pass, glass since
 * the approved visual reference of 2026-12-24), the inventory's
 * exact order inside them, every control still wired to its
 * activity action — is pinned against the sources. The group
 * inventory and order are the contract: a setting that moves,
 * appears, disappears or changes meaning fails here before it
 * fails a user.
 */
class SettingsVisualContractTest {

    private fun screenSource(): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/" +
            "ui/settings/SettingsScreen.kt"
    )

    @Test
    fun theHeadlineUsesTheT3ScreenRegister() {
        val source = screenSource()
        assertTrue(source.contains("AuraT3Type.ScreenHeadline"))
        assertTrue(source.contains("R.string.nav_settings"))
        assertFalse(source.contains("headlineSmall"))
    }

    @Test
    fun theFiveGroupsAreMonolithCardsThroughOneShape() {
        // Every group renders through SettingsGroup, whose only
        // surface is the kit's monolith register — the glass of
        // the approved visual reference (2026-12-24) until wave 1
        // of the Verdigrís Acústico language made it opaque; the
        // bare heading items are gone.
        val source = screenSource()
        assertEquals(
            5,
            Regex("SettingsGroup\\(R\\.string\\.settings_tab_").findAll(source).count(),
        )
        // Redesign A adds the second surface: the voice banner
        // that heads the screen, which keeps its flat filled
        // register. The groups still share the one SettingsGroup
        // shape.
        assertEquals(2, Regex("AuraSurface\\(").findAll(source).count())
        val helper = source.substringAfter("private fun SettingsGroup")
            .substringBefore("private fun GroupHeading")
        assertTrue(helper.contains("AuraSurface("))
        // Wave 6 (§3.5): the group card is the flow tier itself —
        // the MonolithFlow fill, its 26 dp squircle and its
        // hairline — not the surfaceContainer role fill the
        // earlier waves rode on as the step that reads.
        assertTrue(helper.contains("tier = AuraSurfaceTier.MonolithFlow"))
        assertFalse(helper.contains("containerColor"))
        assertTrue(helper.contains("GroupHeading(headingRes, top = top)"))
        assertFalse(source.contains("item { GroupHeading("))
        val stockSurfaceCall = Regex("(?<![A-Za-z])Surface\\s*\\(")
        assertFalse(stockSurfaceCall.containsMatchIn(source))
    }

    @Test
    fun theMicTestSitsInTheAcousticChamber() {
        // Wave 6 (§3.5, listening seat #5): the mic test's level
        // rides the acoustic chamber — the medium squircle, the
        // well at the 5 dp inset — with the one live wave of
        // §2.6 inside it. The classic level view and its
        // AndroidView seat are gone from the screen (the view
        // itself is deleted with this seat, its last consumer).
        val source = screenSource()
        assertTrue(source.contains("AuraAcousticChamber("))
        assertTrue(source.contains("wellInset = 5.dp"))
        assertTrue(source.contains("outerShape = AuraSquircleMedium"))
        assertTrue(source.contains("BubbleWaveform("))
        assertFalse(source.contains("AndroidView"))
        assertFalse(source.contains("MicLevelView"))
    }

    @Test
    fun theGroupsKeepTheirPinnedOrder() {
        val source = screenSource()
        val groups = listOf(
            "settings_tab_appearance",
            "settings_tab_voice",
            "settings_tab_subtitles",
            "settings_tab_ai",
            "settings_tab_general",
        )
        var previous = -1
        for (group in groups) {
            val index = source.indexOf("SettingsGroup(R.string.$group")
            assertTrue("missing group $group", index > previous)
            previous = index
        }
    }

    @Test
    fun theInventoryKeepsItsPinnedOrder() {
        // Every control of the destination, in render order, by
        // the string that names it on screen. The option tables
        // (mic modes, subtitle lines) live above the screen in
        // source, so their rows are pinned by their loops in
        // `everyControlStillRunsItsActivityAction` instead.
        val source = screenSource()
        val inventory = listOf(
            "nav_settings",
            "settings_tab_appearance",
            "setting_theme",
            "setting_language",
            "settings_tab_voice",
            "floating_card_title",
            "btn_overlay_permission",
            "btn_accessibility_permission",
            "desc_floating_accessibility_gain",
            "switch_floating_field_scope",
            "section_audio_input",
            "mic_test_title",
            "settings_tab_subtitles",
            "section_subs",
            "btn_subs_start",
            "settings_tab_ai",
            "models_section",
            "btn_models",
            "pp_card_title",
            "pp_idle_unload_label",
            "pp_long_texts_label",
            "settings_tab_general",
            "section_ime",
            "btn_ime_settings",
            "section_settings",
            "setting_auto_record",
            "setting_pause_audio",
            "setting_select_transcription",
            "setting_record_background",
            "setting_auto_stop",
            "setting_dictation_cleanup",
            "setting_subtitle_lines",
            "backup_title",
            "backup_export",
            "backup_import",
            "settings_footer_on_device",
            // The voice banner renders first on screen, but its
            // three action labels live in the VoiceBanner
            // definition, which closes this file's screen section
            // (redesign A, 2026-12-21).
            "btn_voice_grant",
            "btn_voice_try",
            "btn_voice_help",
        )
        var previous = -1
        for (name in inventory) {
            val index = source.indexOf("R.string.$name")
            assertTrue("missing or out of order: $name", index > previous)
            previous = index
        }
    }

    @Test
    fun everyControlStillRunsItsActivityAction() {
        // Behaviour parity: the screen's callback surface is the
        // P2 one, name for name, and the wirings inside the cards
        // still land on the same actions — switches on their
        // change lambdas, the option loops on their selectors,
        // the pickers on their indexed writes.
        val source = screenSource()
        val callbacks = listOf(
            "onThemeChange", "onLanguageChange", "onVoiceGrantClick",
            "onVoiceTryClick", "onVoiceHelpClick", "onFloatingChange",
            "onOverlayPermissionClick", "onAccessibilityPermissionClick",
            "onFieldScopeChange", "onMicModeChange", "onMicTestClick",
            "onSubsStartClick", "onModelsClick", "onPostProcessClick",
            "onIdleUnloadChange", "onImeSettingsClick", "onAutoRecordChange",
            "onPauseAudioChange", "onSelectTranscriptionChange",
            "onRecordBackgroundChange", "onAutoStopChange", "onCleanupChange",
            "onSubtitleLinesChange", "onBackupExportClick", "onBackupImportClick",
        )
        for (callback in callbacks) {
            assertTrue(
                "$callback declared and used",
                Regex("(?<![A-Za-z])$callback(?![A-Za-z])").findAll(source).count() >= 2,
            )
        }
        assertTrue(source.contains("onCheckedChange = onFloatingChange"))
        assertTrue(source.contains("onCheckedChange = onFieldScopeChange"))
        assertTrue(source.contains("onCheckedChange = onAutoRecordChange"))
        assertTrue(source.contains("onCheckedChange = onCleanupChange"))
        assertTrue(source.contains("for ((mode, labelRes) in MIC_MODE_OPTIONS)"))
        assertTrue(source.contains("onMicModeChange(mode)"))
        assertTrue(source.contains("onSubtitleLinesChange(lines)"))
        assertTrue(source.contains("onThemeChange(THEME_OPTIONS[index].first)"))
        assertTrue(source.contains("onLanguageChange(languageTags[index])"))
        assertTrue(source.contains("onIdleUnloadChange(IDLE_UNLOAD_OPTIONS[index].first)"))
        assertTrue(source.contains("SettingsPicker.THEME"))
        assertTrue(source.contains("SettingsPicker.LANGUAGE"))
        assertTrue(source.contains("SettingsPicker.IDLE_UNLOAD"))
    }

    @Test
    fun groupedRowsAreSeparatedByTheKitsHairline() {
        // The refinement pass of 2026-12-19 (RF-1): the
        // Appearance group's hairline — the line the maintainer
        // pointed at — is the kit's AuraBlockDivider now, and
        // Settings consumes the factored component at every
        // seat with zero visual change: the Appearance line
        // still sits between the Tema and Idioma rows, the AI
        // group's two lines still separate its three value
        // rows, and the Voice group's line still precedes the
        // mic-test block with its 12 dp of air passed through
        // the modifier. The one run of sibling rows that had
        // no separation — the General group's six consecutive
        // switch rows — takes the same line between each pair;
        // the subtitle-lines block after them is a headed
        // sub-part and takes none. No raw divider remains in
        // the screen: the kit component is the only seat.
        val source = screenSource()
        assertFalse(source.contains("HorizontalDivider"))
        assertEquals(
            // 10 since redesign A: the Voice group's two
            // permission rows take the same line between them
            // now that they are rows like the rest.
            10,
            Regex("AuraBlockDivider\\(").findAll(source).count(),
        )
        val appearance = source
            .substringAfter("SettingsGroup(R.string.settings_tab_appearance")
            .substringBefore("SettingsGroup(R.string.settings_tab_voice")
        val themeAt = appearance.indexOf("R.string.setting_theme")
        val lineAt = appearance.indexOf("AuraBlockDivider()")
        val languageAt = appearance.indexOf("R.string.setting_language")
        assertTrue(themeAt in 0 until lineAt)
        assertTrue(lineAt in 0 until languageAt)
        assertTrue(
            source.contains(
                "AuraBlockDivider(\n" +
                    "                    modifier = Modifier.padding(top = 12.dp, bottom = 12.dp),"
            )
        )
        val general = source
            .substringAfter("R.string.section_settings")
            .substringBefore("R.string.setting_subtitle_lines")
        assertEquals(
            6,
            Regex("SwitchRow\\(").findAll(general).count(),
        )
        assertEquals(
            5,
            Regex("AuraBlockDivider\\(").findAll(general).count(),
        )
    }

    @Test
    fun theValueRowBoundsItsValueSeat() {
        // R-07 (Neon re-audit nº 2): the value seat of a value
        // row is proportionally bounded — a weighted share
        // smaller than the label column's, two lines, end
        // aligned. Unbounded, the residency row's long value
        // was measured first and crushed the label and its
        // description into 19 % of the row on device.
        val source = screenSource()
        val row = source.substringAfter("private fun ValueRow")
            .substringBefore("private fun SwitchRow")
        assertTrue(row.contains("Column(Modifier.weight(1f))"))
        assertTrue(row.contains("Modifier.weight(0.9f).padding(start = 16.dp)"))
        assertTrue(row.contains("maxLines = 2"))
        assertTrue(row.contains("textAlign = TextAlign.End"))
        assertFalse(row.contains("maxLines = 1"))
    }

    @Test
    fun theBottomBarSelectsSettingsWithTheKitIndicator() {
        // The floating bar is the shell's, shared by all four
        // destinations since V1: its Settings entry carries this
        // destination's label and the kit's squircle indicator
        // speaks the selected state (runtime state lives in
        // MainActivity, untouched by this piece).
        val bar = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "ui/components/AuraBottomBar.kt"
        )
        assertTrue(bar.contains("SETTINGS(R.string.nav_settings, Icons.Filled.Settings)"))
        assertTrue(bar.contains("AuraSurface("))
        assertTrue(bar.contains("AuraSelectedIndicator(selected = isSelected)"))
    }
}
