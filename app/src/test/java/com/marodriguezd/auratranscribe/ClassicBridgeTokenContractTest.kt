package com.marodriguezd.auratranscribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The classic bridge's anti-drift contract (LENGUAJE.md §4.3,
 * wave 2): the classic world and the Compose world are two
 * carriers of ONE palette, so every `@color/aura_*` resource must
 * carry exactly the hex of its Compose counterpart — a
 * `Color.kt` property or an `AuraDesignTokens` token — in both
 * scheme halves. The pin runs both ways: a value changed on
 * either side breaks this test, and a new `aura_*` resource
 * without a mapping (or a stale mapping without a resource)
 * breaks it too. The classic-only derivations §4.3 fixes as
 * literals (the secondary button's steps, the field fill, the
 * switch's off track) are pinned as literals, so they cannot
 * drift silently either; the legacy overlay resources the later
 * waves retire (subtitle strip, bubble) are the declared
 * allowlist.
 *
 * In the [RepoSource] pattern of the other contract suites: the
 * JVM cannot load Android resources, so the XML and Kotlin
 * sources are parsed as text and compared value by value.
 */
class ClassicBridgeTokenContractTest {

    private fun argb(hex: String): String =
        if (hex.length == 6) "FF" + hex.uppercase() else hex.uppercase()

    private fun composeColors(): Map<String, String> {
        val source = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/ui/theme/Color.kt"
        )
        return Regex("""val (\w+) = Color\(0x([0-9A-Fa-f]{8})\)""")
            .findAll(source)
            .associate { it.groupValues[1] to argb(it.groupValues[2]) }
    }

    private fun designTokens(): Map<String, String> {
        val source = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/ui/theme/AuraDesignTokens.kt"
        )
        val out = mutableMapOf<String, String>()
        var current = ""
        val objectLine = Regex("""object (\w+) \{""")
        val valueLine = Regex("""val (\w+) = Color\(0x([0-9A-Fa-f]{8})\)""")
        for (line in source.lineSequence()) {
            objectLine.find(line)?.let { current = it.groupValues[1] }
            valueLine.find(line)?.let {
                out["$current.${it.groupValues[1]}"] = argb(it.groupValues[2])
            }
        }
        return out
    }

    private fun xmlColors(path: String): Map<String, String> {
        val source = RepoSource.read(path)
        return Regex("""<color name="([a-z0-9_]+)">#([0-9A-Fa-f]{6,8})</color>""")
            .findAll(source)
            .associate { it.groupValues[1] to argb(it.groupValues[2]) }
    }

    private fun lightColors() = xmlColors("app/src/main/res/values/colors.xml")

    private fun nightColors() = xmlColors("app/src/main/res/values-night/colors.xml")

    /** Resource -> (Color.kt light property, Color.kt dark property). */
    private val schemePairs = mapOf(
        "aura_canvas" to ("SurfaceLight" to "SurfaceDark"),
        "aura_surface_container_lowest" to
            ("SurfaceContainerLowestLight" to "SurfaceContainerLowestDark"),
        "aura_surface_container_low" to
            ("SurfaceContainerLowLight" to "SurfaceContainerLowDark"),
        "aura_surface_container" to
            ("SurfaceContainerLight" to "SurfaceContainerDark"),
        "aura_surface_container_high" to
            ("SurfaceContainerHighLight" to "SurfaceContainerHighDark"),
        "aura_surface_container_highest" to
            ("SurfaceContainerHighestLight" to "SurfaceContainerHighestDark"),
        "aura_surface_variant" to ("SurfaceVariantLight" to "SurfaceVariantDark"),
        "aura_surface_bright" to ("SurfaceBrightLight" to "SurfaceBrightDark"),
        "aura_on_surface" to ("OnSurfaceLight" to "OnSurfaceDark"),
        "aura_on_surface_sub" to ("OnSurfaceSubLight" to "OnSurfaceSubDark"),
        "aura_on_surface_variant" to
            ("OnSurfaceVariantLight" to "OnSurfaceVariantDark"),
        "aura_bar_unselected_content" to
            ("BarUnselectedContentLight" to "BarUnselectedContentDark"),
        "aura_input_hint" to ("InputHintLight" to "InputHintDark"),
        "aura_primary" to ("PrimaryLight" to "PrimaryDark"),
        "aura_on_primary" to ("OnPrimaryLight" to "OnPrimaryDark"),
        "aura_primary_container" to
            ("PrimaryContainerLight" to "PrimaryContainerDark"),
        "aura_on_primary_container" to
            ("OnPrimaryContainerLight" to "OnPrimaryContainerDark"),
        "aura_primary_inverse" to ("InversePrimaryLight" to "InversePrimaryDark"),
        "aura_secondary" to ("SecondaryLight" to "SecondaryDark"),
        "aura_on_secondary" to ("OnSecondaryLight" to "OnSecondaryDark"),
        "aura_secondary_container" to
            ("SecondaryContainerLight" to "SecondaryContainerDark"),
        "aura_on_secondary_container" to
            ("OnSecondaryContainerLight" to "OnSecondaryContainerDark"),
        "aura_status_pill" to ("StatusPillSurfaceLight" to "StatusPillSurfaceDark"),
        "aura_tertiary" to ("TertiaryLight" to "TertiaryDark"),
        "aura_on_tertiary" to ("OnTertiaryLight" to "OnTertiaryDark"),
        "aura_tertiary_container" to
            ("TertiaryContainerLight" to "TertiaryContainerDark"),
        "aura_on_tertiary_container" to
            ("OnTertiaryContainerLight" to "OnTertiaryContainerDark"),
        "aura_error" to ("ErrorLight" to "ErrorDark"),
        "aura_error_text" to ("ErrorTextLight" to "ErrorTextDark"),
        "aura_on_error" to ("OnErrorLight" to "OnErrorDark"),
        "aura_error_container" to ("ErrorContainerLight" to "ErrorContainerDark"),
        "aura_on_error_container" to
            ("OnErrorContainerLight" to "OnErrorContainerDark"),
        "aura_outline" to ("OutlineLight" to "OutlineDark"),
        "aura_outline_variant" to ("OutlineVariantLight" to "OutlineVariantDark"),
        "aura_inverse_surface" to ("InverseSurfaceLight" to "InverseSurfaceDark"),
        "aura_inverse_on_surface" to
            ("InverseOnSurfaceLight" to "InverseOnSurfaceDark"),
        "aura_sub_control" to ("SurfaceSubControlLight" to "SurfaceSubControlDark"),
    )

    /** Resource -> (AuraDesignTokens light key, dark key). */
    private val tokenPairs = mapOf(
        "aura_action_affirmative_pressed" to
            ("Affirmative.ContainerPressedLight" to "Affirmative.ContainerPressedDark"),
        "aura_action_affirmative_disabled" to
            ("Affirmative.ContainerDisabledLight" to "Affirmative.ContainerDisabledDark"),
        "aura_on_action_affirmative" to
            ("Affirmative.ContentLight" to "Affirmative.ContentDark"),
        "aura_on_action_affirmative_disabled" to
            ("Affirmative.ContentDisabledLight" to "Affirmative.ContentDisabledDark"),
        "aura_monolith_elevated" to
            ("Monolith.ElevatedFillLight" to "Monolith.ElevatedFillDark"),
        "aura_monolith_floating" to
            ("Monolith.FloatingFillLight" to "Monolith.FloatingFillDark"),
    )

    /** Resource -> its single Compose counterpart; declared once
     * in values/ and never overridden at night. */
    private val invariants = mapOf(
        "aura_action_affirmative" to "Affirmative.Container",
        "aura_well_surface" to "Acoustic.Well",
        "aura_well_confirm" to "Acoustic.WellConfirm",
        "aura_caption_surface" to "Acoustic.CaptionOverlayBg",
        "aura_mark" to "Acoustic.MarkAndWave",
        "aura_floating_overlay" to "Monolith.FloatingFillDark",
        "aura_overlay_on_surface" to "OnSurfaceDark",
        "aura_overlay_on_surface_variant" to "OnSurfaceVariantDark",
    )

    /** §4.3 literals with no single Compose pair: resource ->
     * (light ARGB, dark ARGB). Pinned so they cannot drift
     * silently either. */
    private val classicLiterals = mapOf(
        "aura_button_primary_stroke" to ("5CA5D48B" to "5CA5D48B"),
        "aura_button_secondary_fill" to ("FFE2EAE4" to "FF273136"),
        "aura_button_secondary_pressed" to ("FFD7E1DA" to "FF2F3B41"),
        "aura_button_secondary_stroke" to ("FFC3D2C9" to "2BD4EDE0"),
        "aura_field_fill" to ("FFFFFFFF" to "FF13191D"),
        "aura_switch_track_off" to ("FFE2EAE4" to "FF13191D"),
    )

    /** Legacy resources the later waves retire with their
     * consumers: carried, not mapped. The bubble's five
     * (overlay_scrim and family, overlay_pill_hairline) retired
     * in wave 4 with the dismiss target's re-seat; the subtitle
     * strip's pair (subs_scrim, subs_scrim_fg) and the orphaned
     * status_ok retired in wave 5, when the caption took its
     * invariant Compose token (§3.10) and the pair's last
     * consumer turned out to be already gone. The list is
     * empty: every classic resource now carries a mapping. */
    private val legacyAllowlist = emptySet<String>()

    @Test
    fun schemeResourcesCarryTheComposePaletteExactly() {
        val compose = composeColors()
        val light = lightColors()
        val night = nightColors()
        for ((resource, pair) in schemePairs) {
            assertEquals(
                "$resource (light) must equal Color.kt ${pair.first}",
                compose[pair.first], light[resource],
            )
            assertEquals(
                "$resource (night) must equal Color.kt ${pair.second}",
                compose[pair.second], night[resource],
            )
        }
    }

    @Test
    fun tokenResourcesCarryTheDesignTokensExactly() {
        val tokens = designTokens()
        val compose = composeColors()
        val light = lightColors()
        val night = nightColors()
        for ((resource, pair) in tokenPairs) {
            assertEquals(
                "$resource (light) must equal token ${pair.first}",
                tokens[pair.first], light[resource],
            )
            assertEquals(
                "$resource (night) must equal token ${pair.second}",
                tokens[pair.second], night[resource],
            )
        }
        for ((resource, key) in invariants) {
            val expected = tokens[key] ?: compose[key]
            assertEquals(
                "$resource must equal its invariant counterpart $key",
                expected, light[resource],
            )
            assertFalse(
                "$resource is an invariant: values-night must not override it",
                night.containsKey(resource),
            )
        }
    }

    @Test
    fun classicLiteralsStayAtTheTableValues() {
        val light = lightColors()
        val night = nightColors()
        for ((resource, pair) in classicLiterals) {
            assertEquals("$resource (light)", pair.first, light[resource])
            if (pair.first == pair.second) {
                assertFalse(
                    "$resource is scheme-invariant: no night override",
                    night.containsKey(resource),
                )
            } else {
                assertEquals("$resource (night)", pair.second, night[resource])
            }
        }
        // The primary button's hairline is Affirmative.Border's
        // first stop in the token file (§2.6); keep the two
        // carriers of that stop in step.
        val tokens = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/ui/theme/AuraDesignTokens.kt"
        )
        assertTrue(tokens.contains("0x5CA5D48B"))
    }

    @Test
    fun everyAuraResourceIsAccountedFor() {
        val mapped = schemePairs.keys + tokenPairs.keys +
            invariants.keys + classicLiterals.keys
        val light = lightColors()
        val night = nightColors()
        for (name in light.keys) {
            assertTrue(
                "$name has no anti-drift mapping and is not allowlisted",
                name in mapped || name in legacyAllowlist,
            )
        }
        for (name in night.keys) {
            assertTrue(
                "night $name has no anti-drift mapping and is not allowlisted",
                name in mapped || name in legacyAllowlist,
            )
        }
        for (name in mapped) {
            assertTrue("$name is mapped but missing from values/", light.containsKey(name))
        }
    }

    @Test
    fun appThemeCarriesTheBridge() {
        val styles = RepoSource.read("app/src/main/res/values/styles.xml")
        for (pin in listOf(
            "<item name=\"android:windowBackground\">@color/aura_canvas</item>",
            "<item name=\"android:fontFamily\">@font/inter_regular</item>",
            "<item name=\"fontFamily\">@font/inter_regular</item>",
            "<item name=\"android:fontFamily\">@font/syne_bold</item>",
            "<item name=\"android:textColorHint\">@color/aura_input_hint</item>",
            "<item name=\"colorPrimary\">@color/aura_primary</item>",
            "<item name=\"colorOnPrimary\">@color/aura_on_primary</item>",
            "<item name=\"colorPrimaryInverse\">@color/aura_primary_inverse</item>",
            "<item name=\"colorSecondary\">@color/aura_secondary</item>",
            "<item name=\"colorTertiary\">@color/aura_tertiary</item>",
            "<item name=\"colorError\">@color/aura_error</item>",
            "<item name=\"colorSurface\">@color/aura_canvas</item>",
            "<item name=\"colorSurfaceDim\">@color/aura_canvas</item>",
            "<item name=\"colorOnSurface\">@color/aura_on_surface</item>",
            "<item name=\"colorSurfaceVariant\">@color/aura_surface_variant</item>",
            "<item name=\"colorSurfaceContainerLow\">@color/aura_surface_container_low</item>",
            "<item name=\"colorSurfaceContainer\">@color/aura_surface_container</item>",
            "<item name=\"colorSurfaceContainerHigh\">@color/aura_surface_container_high</item>",
            "<item name=\"colorSurfaceContainerHighest\">@color/aura_surface_container_highest</item>",
            "<item name=\"colorSurfaceInverse\">@color/aura_inverse_surface</item>",
            "<item name=\"colorOutline\">@color/aura_outline</item>",
            "<item name=\"colorOutlineVariant\">@color/aura_outline_variant</item>",
            "<item name=\"materialAlertDialogTheme\">@style/AuraAlertDialogOverlay</item>",
            "<item name=\"materialSwitchStyle\">@style/Widget.Aura.Switch</item>",
            "<item name=\"titleTextAppearance\">@style/TextAppearance.Aura.Headline</item>",
            "<item name=\"backgroundTint\">@color/aura_button_primary_background</item>",
            "<item name=\"android:textColor\">@color/aura_button_primary_content</item>",
            "<item name=\"strokeColor\">@color/aura_button_primary_stroke</item>",
            "<item name=\"backgroundTint\">@color/aura_button_secondary_background</item>",
            "<item name=\"backgroundTint\">@color/aura_monolith_floating</item>",
            "<item name=\"boxBackgroundColor\">@color/aura_field_fill</item>",
            "<item name=\"boxStrokeColor\">@color/aura_field_stroke</item>",
            "<item name=\"chipBackgroundColor\">@color/aura_chip_background</item>",
            "<item name=\"thumbTint\">@color/aura_switch_thumb</item>",
            "<item name=\"trackTint\">@color/aura_switch_track</item>",
            "<item name=\"cornerSize\">26dp</item>",
            "<item name=\"cornerSize\">16dp</item>",
            "<item name=\"cornerSize\">12dp</item>",
            "<item name=\"cardCornerRadius\">26dp</item>",
            "<item name=\"cardCornerRadius\">18dp</item>",
        )) {
            assertTrue("styles.xml must carry: $pin", styles.contains(pin))
        }
    }

    @Test
    fun dynamicColorsIsGone() {
        val app = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/App.kt"
        )
        assertFalse(app.contains("DynamicColors.applyToActivitiesIfAvailable"))
        assertFalse(
            app.contains("import com.google.android.material.color.DynamicColors")
        )
    }

    @Test
    fun lameSeatsWearTheDrawableNotTheXmlShapes() {
        // The Recognize seat left this list in wave 5: its panel
        // migrated to Compose (§4.2 Fase B), its layout is
        // deleted with the migration and its two drawable
        // factories (voicePanel, recordWell) retired with their
        // only consumer. The file-transcription seat left in
        // wave 8 the same way: its screen migrated to Compose,
        // its layout is deleted with the migration and the
        // resultCard factory retired with its only consumer.
        // The one classic seat that remains keeps the pin.
        val deleted = listOf(
            "bg_voice_panel", "bg_result", "bg_guide_step_number", "bg_record_circle",
        )
        for (layout in listOf(
            "dialog_restricted_settings_guide.xml",
        )) {
            val source = RepoSource.read("app/src/main/res/layout/$layout")
            for (name in deleted) {
                assertFalse(
                    "$layout still wears the XML shape $name",
                    source.contains("@drawable/$name"),
                )
            }
        }
        for (host in listOf(
            "RestrictedSettingsGuide.kt",
        )) {
            val source = RepoSource.read(
                "app/src/main/java/com/marodriguezd/auratranscribe/$host"
            )
            assertTrue(
                "$host must apply AuraSquircleDrawable",
                source.contains("AuraSquircleDrawable"),
            )
        }
    }

    @Test
    fun wave8ClassicAuditSeats() {
        // Wave 8's audit of the three classics that stay on the
        // bridge (§5): the seats the bridge had not given them,
        // corrected in place — no migration (their Fase B is
        // assigned by no wave).
        // §3.14: the snippet row's separator and highlighted
        // trigger; the FAB's 12 dp shadow.
        val item = RepoSource.read("app/src/main/res/layout/item_snippet.xml")
        assertTrue(item.contains("android:background=\"@color/aura_outline_variant\""))
        assertTrue(item.contains("android:fontFamily=\"@font/inter_semibold\""))
        assertTrue(item.contains("android:textColor=\"?attr/colorPrimary\""))
        val snippets = RepoSource.read("app/src/main/res/layout/activity_snippets.xml")
        assertTrue(snippets.contains("app:elevation=\"12dp\""))
        // §3.15: the post-processing buttons wear the classic
        // world's two button seats — Save the primary, the rest
        // of the named actions the secondary; no stock
        // Tonal/Outlined seat remains among them.
        val pp = RepoSource.read(
            "app/src/main/res/layout/activity_post_process_settings.xml"
        )
        assertTrue(pp.contains("style=\"@style/Widget.Aura.Button\""))
        assertFalse(pp.contains("Widget.Material3.Button.TonalButton"))
        assertFalse(pp.contains("Widget.Material3.Button.OutlinedButton"))
        // §3.16: the disclosure's consent stays the house
        // primary button.
        val disclosure = RepoSource.read(
            "app/src/main/res/layout/activity_accessibility_disclosure.xml"
        )
        assertTrue(disclosure.contains("style=\"@style/Widget.Aura.Button\""))
    }

    @Test
    fun toolbarCloseSeatsWearTheSolidTintedGlyph() {
        // Neon re-audit nº 2, R-03/R-08/R-09: every classic
        // toolbar's close seat wears the one solid glyph
        // (@drawable/ic_close — white-filled by itself) tinted
        // with the on-surface role; the hollow framework glyph
        // (ic_menu_close_clear_cancel) painted it 1,10:1 on the
        // light canvas, and the untinted disclosure seat did
        // the same with the solid one. The tint rides the
        // shared AuraToolbar style so no seat can drift back,
        // and the disclosure repeats it on its own toolbar.
        val styles = RepoSource.read("app/src/main/res/values/styles.xml")
        assertTrue(
            styles.contains(
                "<item name=\"navigationIconTint\">?attr/colorOnSurface</item>"
            )
        )
        for (layout in listOf(
            "activity_snippets.xml",
            "activity_post_process_settings.xml",
            "activity_accessibility_disclosure.xml",
        )) {
            val source = RepoSource.read("app/src/main/res/layout/$layout")
            assertTrue(
                "$layout must wear the solid close glyph",
                source.contains("app:navigationIcon=\"@drawable/ic_close\""),
            )
            assertFalse(
                "$layout still wears the hollow framework glyph",
                source.contains("ic_menu_close_clear_cancel"),
            )
        }
        // R-09: the disclosure's long consent question no
        // longer rides the toolbar's single line (it truncated
        // there); it heads the scroll body in the headline
        // register, and the bar keeps only the close seat.
        val disclosure = RepoSource.read(
            "app/src/main/res/layout/activity_accessibility_disclosure.xml"
        )
        assertFalse(disclosure.contains("app:title="))
        assertTrue(
            disclosure.contains("android:text=\"@string/a11y_disclosure_title\"")
        )
        // Scoped to the headline's own element block, not loose
        // file-level contains: R-09 survived two re-audits
        // behind assertions that never looked at the same
        // element the pixel was measuring (nº 4).
        val headlineBlock = disclosure.substringAfter(
            "android:text=\"@string/a11y_disclosure_title\""
        ).substringBefore("/>")
        assertTrue(
            "headline must wear the house appearance: $headlineBlock",
            headlineBlock.contains(
                "android:textAppearance=\"@style/TextAppearance.Aura.Headline\""
            )
        )
        assertTrue(
            "headline must pin Syne on app:fontFamily: $headlineBlock",
            headlineBlock.contains("app:fontFamily=\"@font/syne_bold\"")
        )
    }

    @Test
    fun reaudit2DialogTitleAndLameSeats() {
        // Neon re-audit nº 2, R-10: the alert-dialog title
        // style's own fontFamily items never reached the title —
        // the Material3 parent delegates the typeface to its
        // headline textAppearance (the M3 macro over the theme's
        // Inter), which TextView applies after the style's own
        // attributes and therefore shadows them. The house
        // headline appearance has to ride the delegation itself.
        val styles = RepoSource.read("app/src/main/res/values/styles.xml")
        assertTrue(
            styles.contains(
                "<item name=\"android:textAppearance\">" +
                    "@style/TextAppearance.Aura.Headline</item>"
            )
        )
        // R-11: the Lamé corner treatment and its three seat
        // models, at the §2.3 tokens' spans and exponents.
        val lame = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/AuraLameShapes.kt"
        )
        for (pin in listOf(
            "class AuraLameCornerTreatment",
            "private const val BUTTON_SPAN_DP: Float = 24f",
            "private const val BUTTON_EXPONENT: Float = 3.7f",
            "private const val FAB_SPAN_DP: Float = 28f",
            "private const val FAB_EXPONENT: Float = 3.8f",
            "private const val CARD_SPAN_DP: Float = 38f",
            "private const val CARD_EXPONENT: Float = 3.8f",
            ".setAllCorners(AuraLameCornerTreatment(exponent))",
        )) {
            assertTrue("AuraLameShapes.kt must carry: $pin", lame.contains(pin))
        }
        // R-11's application sites: a seat that stops applying
        // its model falls back to the circular overlay silently,
        // so each host is pinned. The disclosure seat is the one
        // exception since re-audit nº 3: its span overlaps its
        // height inside the path provider, so it left this
        // mechanism for the drawable itself — pinned in
        // reaudit3DisclosureHeadlineCtaAndGuidePanel below.
        val disclosure = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "AccessibilityDisclosureActivity.kt"
        )
        assertFalse(disclosure.contains("AuraLameShapes.applyButton"))
        val postProcess = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "PostProcessSettingsActivity.kt"
        )
        assertTrue(postProcess.contains("AuraLameShapes.applyButton"))
        assertTrue(postProcess.contains("AuraLameShapes.applyCard"))
        val snippets = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/SnippetsActivity.kt"
        )
        assertTrue(snippets.contains("AuraLameShapes.applyFab"))
        // §3.18 (the wave-8 prepared fix, landed with R-10):
        // one badge drawable per seat — a shared instance
        // carries one bounds and one callback for three views.
        val guide = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "RestrictedSettingsGuide.kt"
        )
        assertEquals(
            3,
            guide.split("AuraSquircleDrawable.guideStepBadge(activity)").size - 1,
        )
        assertFalse(guide.contains("val badge = AuraSquircleDrawable.guideStepBadge"))
    }

    @Test
    fun reaudit3DisclosureHeadlineCtaAndGuidePanel() {
        // Neon re-audits nº 3–4, R-09: the disclosure headline
        // rendered Inter despite the house headline appearance,
        // and STILL rendered Inter after nº 3's fix put a direct
        // android:fontFamily on the view. Root cause, verified
        // against the appcompat 1.8.0 bytecode: the
        // AppCompatTextHelper direct-attribute pass resolves the
        // TextAppearance styleable with the theme as fallback, so
        // the unprefixed fontFamily index — unset in the layout —
        // took AppTheme's Inter, and updateTypefaceAndStyle
        // prefers that index over android:fontFamily whenever it
        // holds any value; the direct pass runs last, so its
        // Inter overwrote the appearance pass's Syne. The face
        // now rides BOTH namespaces on the headline itself, so
        // the preferred index resolves to Syne; the appearance
        // stays for the register. The pins are scoped to the
        // headline's own element block — the loose file-level
        // contains of the earlier rounds never looked at the
        // element the pixel was measuring.
        val disclosureLayout = RepoSource.read(
            "app/src/main/res/layout/activity_accessibility_disclosure.xml"
        )
        val headlineBlock = disclosureLayout.substringAfter(
            "android:text=\"@string/a11y_disclosure_title\""
        ).substringBefore("/>")
        assertTrue(
            "headline must pin Syne on android:fontFamily: $headlineBlock",
            headlineBlock.contains(
                "android:fontFamily=\"@font/syne_bold\""
            )
        )
        assertTrue(
            "headline must pin Syne on app:fontFamily, the index " +
                "AppCompat prefers over the theme fallback: $headlineBlock",
            headlineBlock.contains(
                "app:fontFamily=\"@font/syne_bold\""
            )
        )
        assertTrue(
            "headline must wear the house appearance: $headlineBlock",
            headlineBlock.contains(
                "android:textAppearance=\"@style/TextAppearance.Aura.Headline\""
            )
        )
        // R-11: the consent button's own shape drawable is
        // annulled in the layout (no tint, no stroke, no
        // insets), and the activity installs the Lamé background
        // the drawable paints — the shape-model route measured
        // circular with a stroke spur on this seat, because its
        // 24 dp span overlaps the ~40 dp button height inside
        // Material's path provider.
        for (pin in listOf(
            "app:backgroundTint=\"@null\"",
            "app:strokeWidth=\"0dp\"",
            "android:insetTop=\"0dp\"",
            "android:insetBottom=\"0dp\"",
        )) {
            assertTrue(
                "disclosure CTA must annul its shape drawable: $pin",
                disclosureLayout.contains(pin),
            )
        }
        val disclosure = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "AccessibilityDisclosureActivity.kt"
        )
        assertTrue(
            disclosure.contains(
                "AuraSquircleDrawable.primaryButtonBackground("
            )
        )
        assertTrue(disclosure.contains("it.rippleColor"))
        // The factory's own pins: the button token (24 dp span,
        // n = 3.7), the §1.1 affirmative hairline stops, the
        // style's three fill registers, and the state/ripple
        // carriers that keep the button's behaviour.
        val drawable = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "AuraSquircleDrawable.kt"
        )
        for (pin in listOf(
            "fun primaryButtonBackground(",
            "span, span, 3.7f",
            "0x5CA5D48B",
            "0x2485D7AE",
            "R.color.aura_action_affirmative",
            "R.color.aura_action_affirmative_pressed",
            "R.color.aura_action_affirmative_disabled",
            "StateListDrawable()",
            "RippleDrawable(ripple, states, mask)",
        )) {
            assertTrue(
                "AuraSquircleDrawable must carry: $pin",
                drawable.contains(pin),
            )
        }
        // N-03: the guide dialog's window panel is the drawable
        // at AuraSquircleLarge (38 dp, n = 3.8) in the
        // MonolithFloating tier with its §2.2 hairline stops,
        // installed by the guide on the shown dialog.
        for (pin in listOf(
            "fun dialogPanel(",
            "span, span, 3.8f",
            "R.color.aura_monolith_floating",
            "0x42D8EFE2",
            "0x1F85D7AE",
            "0x12E2F4EC",
            "0xE6FFFFFF",
            "0xFFB9CBC0",
        )) {
            assertTrue(
                "AuraSquircleDrawable must carry: $pin",
                drawable.contains(pin),
            )
        }
        val guide = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "RestrictedSettingsGuide.kt"
        )
        assertTrue(guide.contains("setBackgroundDrawable("))
        assertTrue(
            guide.contains("AuraSquircleDrawable.dialogPanel(activity)")
        )
    }

    @Test
    fun reaudit3PostProcessButtonSeatsKeepTheFoldFloor() {
        // Neon re-audit nº 3, R-11 — the latent remainder the
        // fresh critique of this piece caught (HIGH-1): the
        // fold is geometric. A button seat on applyButton
        // wears the 24 dp span on both ends of its height, so
        // below 48 dp of height Material's path provider gets
        // negative-length vertical edges and folds the path —
        // the disclosure CTA's near-circular arc and stroke
        // spur, unmeasured on this screen because re-audit
        // nº 3 did not recapture it. Every seat on the
        // activity's applyButton list must therefore carry
        // the 48 dp floor in the layout (the minHeight dimen,
        // or an explicit layout_height at or above it); the
        // list is read from the activity itself, so a seat
        // added there without the floor fails here too.
        val dimens = RepoSource.read("app/src/main/res/values/dimens.xml")
        assertTrue(
            dimens.contains(
                "<dimen name=\"min_touch_target\">48dp</dimen>"
            )
        )
        val activity = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "PostProcessSettingsActivity.kt"
        )
        val seatList = activity
            .substringAfter("private fun applyLameCorners()")
            .substringBefore("AuraLameShapes.applyButton(it)")
        val seatIds = Regex("""R\.id\.(\w+)""")
            .findAll(seatList)
            .map { it.groupValues[1] }
            .toList()
        assertTrue(
            "the applyButton seat list must not read empty",
            seatIds.isNotEmpty(),
        )
        val layout = RepoSource.read(
            "app/src/main/res/layout/activity_post_process_settings.xml"
        )
        val height = Regex("""android:layout_height="([0-9.]+)dp"""")
        for (id in seatIds) {
            val marker = "android:id=\"@+id/$id\""
            val at = layout.indexOf(marker)
            assertTrue("layout must carry the seat $id", at >= 0)
            val block = layout.substring(
                layout.lastIndexOf('<', at),
                layout.indexOf("/>", at) + 2,
            )
            val explicit = height.find(block)
                ?.groupValues?.get(1)?.toFloat()
            assertTrue(
                "applyButton seat $id must carry the 48 dp fold " +
                    "floor (minHeight=@dimen/min_touch_target or " +
                    "an explicit layout_height >= 48dp)",
                block.contains(
                    "android:minHeight=\"@dimen/min_touch_target\""
                ) || (explicit != null && explicit >= 48f),
            )
        }
    }

    @Test
    fun reaudit4ButtonDrawablesStandAtFullHeight() {
        // Neon re-audit nº 4, R-11: the PostProcess buttons
        // measured 40.5–41.0 dp of painted shape under a 48 dp
        // view. The floor the test above pins sizes the view,
        // but Widget.Material3.Button insets the background
        // drawable by m3_btn_inset (4 dp in Material 1.14) top
        // and bottom, and the Aura styles inherited that — so
        // the 24 dp Lamé span met a 40 dp drawable and folded
        // there. The two Aura button styles now zero the
        // insets and carry the floor themselves, so every
        // applyButton seat's drawable stands at the full
        // 48 dp its span exactly fits (the disclosure CTA,
        // whose layout already zeroed its insets, measured
        // the full 48.21 dp clean on the same binary).
        val styles = RepoSource.read("app/src/main/res/values/styles.xml")
        for (style in listOf(
            "<style name=\"Widget.Aura.Button\" parent=",
            "<style name=\"Widget.Aura.Button.Secondary\" parent=",
        )) {
            val at = styles.indexOf(style)
            assertTrue("styles.xml must carry $style", at >= 0)
            val block = styles.substring(at, styles.indexOf("</style>", at))
            for (pin in listOf(
                "<item name=\"android:insetTop\">0dp</item>",
                "<item name=\"android:insetBottom\">0dp</item>",
                "<item name=\"android:minHeight\">" +
                    "@dimen/min_touch_target</item>",
            )) {
                assertTrue("$style must carry: $pin", block.contains(pin))
            }
        }
        // The drawable half of Neon's same correction: the
        // one closed path caps each axis' span at half its
        // rect — on the fill path (the bounds rect) and on
        // the hairline path (the rect already inset by half
        // the stroke width) — the rule that keeps the
        // drawable's own seats (the disclosure CTA, the guide
        // panel, the step badges) fold-free at any height.
        val drawable = RepoSource.read(
            "app/src/main/java/com/marodriguezd/auratranscribe/" +
                "AuraSquircleDrawable.kt"
        )
        for (pin in listOf(
            "val rx = min(spanX, rect.width() / 2f)",
            "val ry = min(spanY, rect.height() / 2f)",
            "fillPath = buildPath(RectF(bounds), spanXPx, spanYPx)",
            "borderPath = buildPath(inset, spanXPx, spanYPx)",
        )) {
            assertTrue(
                "AuraSquircleDrawable must carry: $pin",
                drawable.contains(pin),
            )
        }
    }
}
