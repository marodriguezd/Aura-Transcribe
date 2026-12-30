package com.marodriguezd.auratranscribe

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural pins for the visual phase's foundation kit (V0), in
 * the [RepoSource] pattern of `BubbleTouchDispatchContractTest`:
 * the properties no JVM seam can exercise (a composable's paint
 * chain, a retired policy's absence, a panel's absence of
 * animation) are pinned against the sources, and the
 * runtime-testable parts have their own suites
 * (`AuraStateGrammarTest`).
 */
class VisualFoundationContractTest {

    private fun mainSource(relative: String): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/$relative"
    )

    @Test
    fun surfaceInstallsNoPointerInputAndNoMaterialSurface() {
        // The 1.3.0 tap failure's lesson, applied to the kit:
        // AuraSurface paints like BubbleSurface — shadow, border,
        // background, clip — and never claims touches; the
        // acoustic chamber, which the listening seats will wear,
        // holds the same line.
        val plainSurfaceCall = Regex("(?<![A-Za-z])Surface\\s*\\(")
        for (kit in listOf(
            "ui/theme/AuraSurface.kt",
            "ui/theme/AuraAcousticChamber.kt",
        )) {
            val source = mainSource(kit)
            assertFalse("$kit claims touches", source.contains("pointerInput("))
            assertFalse(
                "$kit imports pointer input",
                source.contains("androidx.compose.ui.input.pointer"),
            )
            assertFalse(
                "$kit imports the Material3 Surface",
                source.contains("import androidx.compose.material3.Surface"),
            )
            assertFalse(
                "$kit composes a Material3 Surface",
                plainSurfaceCall.containsMatchIn(source),
            )
        }
    }

    @Test
    fun surfaceDefaultsAreTheDecidedTiers() {
        val source = mainSource("ui/theme/AuraSurface.kt")
        assertTrue(source.contains("shape: Shape = AuraSquircleLarge"))
        assertTrue(
            source.contains(
                "tier: AuraSurfaceTier = AuraSurfaceTier.MonolithElevated"
            )
        )
        assertTrue(source.contains("contentColorFor(fill)"))
    }

    @Test
    fun designTokensCarryTheDesignNumbers() {
        // The §2.8 reference block, pinned at its values: the
        // chamber's invariants, the deep affirmative container
        // and the well's radial glow.
        val tokens = mainSource("ui/theme/AuraDesignTokens.kt")
        assertTrue(tokens.contains("val Bezel = Color(0xFF242E33)"))
        assertTrue(tokens.contains("val Well = Color(0xFF13191D)"))
        assertTrue(tokens.contains("val WellConfirm = Color(0xFF162E22)"))
        assertTrue(tokens.contains("val WellRadialGlow = Color(0x17A5D48B)"))
        assertTrue(tokens.contains("val Container = Color(0xFF224434)"))
        assertTrue(tokens.contains("val CaptionOverlayBg = Color(0xFF182024)"))
    }

    @Test
    fun theBlurPolicyIsRetiredWhole() {
        // Wave 5 retires the window blur policy with its last
        // two consumers (the subtitle strip and the IME, §3.10 /
        // §3.19): the pure policy, its window-side applier and
        // its window kinds — the unused DIALOG kind among them,
        // which closes that wave-8 remainder — are deleted, and
        // no file of the app may name the mechanism again: the
        // §6 closing search, pinned. (Its own suite retired with
        // it; this absence is what remains to pin.)
        val root = generateSequence(
            File(System.getProperty("user.dir")).absoluteFile
        ) { it.parentFile }
            .map {
                File(
                    it,
                    "app/src/main/java/com/marodriguezd/auratranscribe"
                )
            }
            .first { it.isDirectory }
        val retired = listOf(
            "GlassBlurPolicy",
            "GlassWindowBlur",
            "GlassWindowKind",
            "FLAG_BLUR_BEHIND",
            "setBlurBehindRadius",
        )
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file -> retired.any { file.readText().contains(it) } }
            .map { it.name }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun dialogsCarryNoFrostAnywhere() {
        // Wave 1 retires route D with the glass kit: the frost
        // applier and its Compose hand-off are deleted and no
        // host or screen calls them. (The policy's DIALOG kind
        // stayed unused beside this pin until wave 5 retired
        // the policy whole — see theBlurPolicyIsRetiredWhole;
        // this pin names the call sites, not the word.)
        val root = generateSequence(
            File(System.getProperty("user.dir")).absoluteFile
        ) { it.parentFile }
            .map {
                File(
                    it,
                    "app/src/main/java/com/marodriguezd/auratranscribe"
                )
            }
            .first { it.isDirectory }
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter {
                val text = it.readText()
                text.contains("DialogGlassFrost.apply(") ||
                    text.contains("FrostedDialogWindow()")
            }
            .map { it.name }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun imeWindowCarriesNoBlur() {
        // V6R routed the IME window's blur-behind through the
        // kit's policy; wave 5 retires the route with the policy
        // itself (§3.19): the service never asks for a radius,
        // never hands its window's attributes to an applier and
        // never touches the platform setter or the flag — the
        // sheet's opacity is the whole invariant.
        val source = mainSource("RustInputMethodService.kt")
        assertFalse(source.contains("GlassBlurPolicy"))
        assertFalse(source.contains("GlassWindowBlur"))
        assertFalse(source.contains("GlassWindowKind.IME"))
        assertFalse(source.contains("setBlurBehindRadius"))
        assertFalse(source.contains("FLAG_BLUR_BEHIND"))
    }

    @Test
    fun bubbleWindowCarriesNoBlur() {
        // V5 routed the bubble window's blur-behind through the
        // kit; wave 4 retires it with the card's Ruta B re-seat:
        // the family is opaque, so the service never asks the
        // policy for the OVERLAY kind, never hands its params to
        // the applier and never touches the platform setter or
        // the flag. (The policy and the applier themselves
        // retired in wave 5 with their last two consumers — see
        // theBlurPolicyIsRetiredWhole.)
        val source = mainSource("FloatingOverlayService.kt")
        assertFalse(source.contains("GlassBlurPolicy"))
        assertFalse(source.contains("GlassWindowBlur"))
        assertFalse(source.contains("GlassWindowKind.OVERLAY"))
        assertFalse(source.contains("setBlurBehindRadius"))
        assertFalse(source.contains("FLAG_BLUR_BEHIND"))
    }

    @Test
    fun settingsAndModelsClassicDialogsShowWithoutFrost() {
        // Route D's classic half is retired with it: the three
        // classic hosts — the post-processing screen's prompt
        // and app-rule dialogs, the shared local-model dialogs
        // and the refinement offer — show their dialogs as
        // authored, with no frost hand-off after any show. The
        // flag and the platform setter stay inside the kit's
        // applier: no host touches them.
        val hosts = listOf(
            "LocalModelSettings.kt",
            "PostProcessSettingsActivity.kt",
            "RefinementActivation.kt",
        )
        for (host in hosts) {
            val source = mainSource(host)
            assertFalse(
                "$host: no frost hand-off remains",
                source.contains("DialogGlassFrost"),
            )
            assertFalse(source.contains("FLAG_BLUR_BEHIND"))
            assertFalse(source.contains("setBlurBehindRadius"))
        }
    }

    @Test
    fun settingsAndModelsComposeDialogsCarryNoFrost() {
        // Route D's Compose half likewise: no composed dialog
        // hands its window to a frost any more — the picker
        // shells, Models' catalogue, engine-choice, delete,
        // import and unverified dialogs and Home's two
        // confirmations render as authored (the opaque
        // AuraDialog is wave 3's). The flag and the setter stay
        // out of the screens.
        val screens = listOf(
            "ui/settings/SettingsScreen.kt",
            "ui/models/ModelsScreen.kt",
            "ui/home/HomeScreen.kt",
        )
        for (screen in screens) {
            val source = mainSource(screen)
            assertFalse(
                "$screen: no frost hand-off remains",
                source.contains("FrostedDialogWindow"),
            )
            assertFalse(source.contains("FLAG_BLUR_BEHIND"))
            assertFalse(source.contains("setBlurBehindRadius"))
        }
    }

    @Test
    fun clickablesWearTheHouseSquircleNotCapsules() {
        // The visual correction pass (2026-12-19): the house
        // rule — an ordinary clickable is an exact squircle,
        // never a capsule — applied to the whole inventory.
        // The kit's buttons and chips name the small squircle
        // and no CircleShape survives in them; the screens that
        // named a capsule of their own (the context selector,
        // the term chips, the models import button, the
        // dictionary search outline) name the squircle or
        // Home's 16 dp field corner instead. The circles that
        // stay are not clickables' outlines: the bubble pill
        // and its action circles are §11.1's decided grammar,
        // the record discs are round by nature, and dots,
        // badges and medallions are visual elements, so this
        // pin scopes itself to the converted files and sites.
        val buttons = mainSource("ui/components/AuraButtons.kt")
        assertTrue(buttons.contains("shape = AuraSquircleSmall"))
        assertFalse(buttons.contains("CircleShape"))
        val chip = mainSource("ui/components/AuraChip.kt")
        // Finesse D5 (2026-12-23): chips wear their own 12 dp
        // squircle, off the capsule boundary.
        assertTrue(chip.contains("shape = AuraSquircleChip"))
        assertFalse(chip.contains("CircleShape"))
        val style = mainSource("ui/style/StyleScreen.kt")
        assertFalse(style.contains("CircleShape"))
        val selector = style.substringAfter("private fun ContextTabs")
            .substringBefore("private fun StylePresetCard")
        // Finesse D2 (2026-12-23): the selector is the native
        // segmented control now; its outline is the medium
        // squircle handed to itemShape as the base shape, the
        // inner corners squared by the native item shapes — the
        // house curve family still owns the outline.
        assertTrue(selector.contains("SingleChoiceSegmentedButtonRow"))
        assertTrue(selector.contains("baseShape = AuraSquircleMedium"))
        val models = mainSource("ui/models/ModelsScreen.kt")
        // The models cancel bar's own squircle seat moved into
        // the kit with wave 3: the screen calls AuraSecondaryButton
        // (pinned at its card in ModelsVisualContractTest) and the
        // squircle lives on the button itself, asserted above on
        // the buttons source.
        assertFalse(models.contains("CircleShape"))
        val dictionary = mainSource("ui/dictionary/DictionaryScreen.kt")
        assertFalse(dictionary.contains("CircleShape"))
        assertFalse(dictionary.contains("RoundedCornerShape(50)"))
        val bubbleCard = mainSource("ui/bubble/BubbleCard.kt")
        assertTrue(bubbleCard.contains("shape = AuraSquircleSmall"))
    }

    @Test
    fun squircleShapeAndT3RegistersExist() {
        val shapes = mainSource("ui/theme/Shapes.kt")
        assertTrue(shapes.contains("class AuraSquircleShape"))
        // The shipped exponent-4 curve stays the shape's default
        // for ad-hoc seats without a token (the bubble pill's
        // chamber shapes rode on it until the fidelity piece
        // gave them the seed's per-piece exponents — audit
        // D-34); the §2.3 tokens name their spans and exponents,
        // the bar's included — no circular corner survives in
        // the scale.
        assertTrue(shapes.contains("const val DEFAULT_EXPONENT: Float = 4f"))
        assertTrue(
            shapes.contains(
                "val AuraSquircleLarge: AuraSquircleShape = AuraSquircleShape(38.dp, 3.8f)"
            )
        )
        assertTrue(
            shapes.contains(
                "val AuraSquircleBar: AuraSquircleShape = AuraSquircleShape(32.dp, 3.8f)"
            )
        )
        // (The word survives once in Shapes' own doc, narrating
        // the retired circular bar shape; the pin is on the
        // import — the scale never uses the class.)
        assertFalse(
            shapes.contains(
                "import androidx.compose.foundation.shape.RoundedCornerShape"
            )
        )
        assertFalse(shapes.contains("AuraGlass"))
        val type = mainSource("ui/theme/Type.kt")
        assertTrue(type.contains("object AuraT3Type"))
        assertTrue(type.contains("val StateWord: TextStyle"))
        assertTrue(type.contains("val ScreenHeadline: TextStyle"))
        // The existing scale is untouched for unmigrated screens.
        assertTrue(type.contains("val AuraTypography = Typography("))
    }

    @Test
    fun syneIsTheMainTitleFaceAndEverythingElseWearsInter() {
        // Visual correction pass VC-3 (2026-12-19), measured
        // against Project Mountain: Syne is the main title's face
        // and nothing else's. Mountain's own scale sets its
        // headlines in Syne, but its screens spend that face only
        // on screen/surface titles, hero names and numerals — its
        // section headers are small-caps labels at label scale in
        // the platform sans, its in-card headers title-small, its
        // card titles title-medium. Aura's first Syne wiring (the
        // similarity pass) put the face on every headline register
        // and the screens spent it on section headers and card
        // titles, which read at poster size; the decided set is
        // now exactly the four registers below, no wider.
        val type = mainSource("ui/theme/Type.kt")
        assertTrue(type.contains("val AuraHeadlineFamily = FontFamily("))
        assertTrue(type.contains("Font(R.font.syne_bold, FontWeight.Bold)"))
        assertTrue(type.contains("Font(R.font.syne_extrabold, FontWeight.ExtraBold)"))
        // Exactly four registers wear the family: display-small
        // (the Home stats numeral), headline-small (the M3 dialog
        // headline and the Live Subtitles surface's title) and the
        // two T3 main-title registers (ScreenHeadline, StateWord).
        assertEquals(
            4,
            Regex("fontFamily = AuraHeadlineFamily").findAll(type).count(),
        )
        // The other fifteen styles (the rest of the scale, the T3
        // caption and the T3 section header) wear Inter (§2.4):
        // the platform family is gone from the file, and the one
        // register that is neither face is the monospace licence
        // register.
        assertTrue(type.contains("val AuraTextFamily = FontFamily("))
        assertTrue(type.contains("Font(R.font.inter_regular, FontWeight.Normal)"))
        assertTrue(type.contains("Font(R.font.inter_semibold, FontWeight.SemiBold)"))
        assertEquals(
            15,
            Regex("fontFamily = AuraTextFamily").findAll(type).count(),
        )
        assertEquals(
            0,
            Regex("fontFamily = FontFamily.Default").findAll(type).count(),
        )
        assertEquals(
            1,
            Regex("fontFamily = FontFamily.Monospace").findAll(type).count(),
        )
        // The section register exists and is a named T3 style, so
        // screens consume it by name instead of copying numbers.
        assertTrue(type.contains("val SectionHeader: TextStyle"))
        // Redesign A (2026-12-21) retired Home's display counter —
        // the stats live as a quiet line in the ready band — so
        // Home no longer spends the ExtraBold register at all;
        // display-small keeps the weight in the scale definition.
        val home = mainSource("ui/home/HomeScreen.kt")
        assertFalse(home.contains("fontWeight = FontWeight.ExtraBold"))
        // No re-scoped screen spends the old poster registers on a
        // header or a card title any more: title-large survives
        // nowhere in the screens (the AuraCard previews that were
        // its last seat left with the card in wave 3), and
        // headline-medium only as the Models download card's
        // progress sentence (its largest type, by that card's own
        // pin).
        for (screen in listOf(
            "ui/dictionary/DictionaryScreen.kt",
            "ui/home/HomeScreen.kt",
            "ui/models/ModelsScreen.kt",
            "ui/settings/SettingsScreen.kt",
            "ui/style/StyleScreen.kt",
        )) {
            assertFalse(
                "$screen: no title-large headers or card titles remain",
                mainSource(screen).contains("typography.titleLarge"),
            )
        }
        assertFalse(
            mainSource("ui/notes/NotesScreen.kt")
                .contains("typography.headlineMedium"),
        )
        assertEquals(
            1,
            Regex("typography\\.headlineMedium").findAll(
                mainSource("ui/models/ModelsScreen.kt"),
            ).count(),
        )
        // The three screen-level section headers consume the named
        // section register.
        for (screen in listOf(
            "ui/dictionary/DictionaryScreen.kt",
            "ui/home/HomeScreen.kt",
            "ui/models/ModelsScreen.kt",
        )) {
            assertTrue(
                "$screen: its section header wears the section register",
                mainSource(screen).contains("AuraT3Type.SectionHeader"),
            )
        }
    }

    @Test
    fun noGlassRemainsInTheComposeHalf() {
        // Wave 1's closing condition (§6.1, for the Compose
        // half): no file of the Compose UI names the retired
        // glass — its surface, its strengths, its frost
        // hand-off, its veil token or the blur library. Wave 1
        // exempted the bubble's token file, frozen by the wave
        // order; wave 4 unfroze it and rewrote its docs to the
        // Ruta B reality, so the walk covers it like every
        // other file — no exceptions remain.
        val uiDir = generateSequence(
            File(System.getProperty("user.dir")).absoluteFile
        ) { it.parentFile }
            .map {
                File(
                    it,
                    "app/src/main/java/com/marodriguezd/auratranscribe/ui"
                )
            }
            .first { it.isDirectory }
        val retired = listOf(
            "AuraGlassSurface",
            "GlassStrength",
            "FrostedDialogWindow",
            "VEIL_COLOR",
            "dev.chrisbanes.haze",
        )
        val offenders = uiDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { file -> retired.any { file.readText().contains(it) } }
            .map { it.name }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun monolithTiersSeatTheInFlowAndFloatingFinishes() {
        // The flat register's successor (§2.2): the kit's one
        // surface seats every finish by tier. The in-flow
        // screens take MonolithFlow at their flat seats of the
        // similarity pass; the floating seats (bar, subtitles,
        // IME sheet) take MonolithFloating — the bubble card
        // left this list in wave 4, when it took the tier's
        // invariant member (#242E33 in both schemes) through
        // the window's own BubbleSurface instead, as
        // AuraSurface's doc foresaw; and the old mode's name
        // survives nowhere in the screens.
        for (screen in listOf(
            "ui/home/HomeScreen.kt",
            "ui/dictionary/DictionaryScreen.kt",
            "ui/style/StyleScreen.kt",
            "ui/settings/SettingsScreen.kt",
            "ui/notes/NotesScreen.kt",
            "ui/models/ModelsScreen.kt",
        )) {
            assertTrue(
                "$screen seats a MonolithFlow",
                mainSource(screen).contains("AuraSurfaceTier.MonolithFlow"),
            )
        }
        for (floating in listOf(
            "ui/components/AuraBottomBar.kt",
            "ui/subtitles/SubtitleCaption.kt",
            "ui/ime/ImeKeyboard.kt",
        )) {
            assertTrue(
                "$floating seats a MonolithFloating",
                mainSource(floating).contains("AuraSurfaceTier.MonolithFloating"),
            )
        }
        for (screen in listOf(
            "ui/home/HomeScreen.kt",
            "ui/dictionary/DictionaryScreen.kt",
            "ui/style/StyleScreen.kt",
            "ui/settings/SettingsScreen.kt",
            "ui/notes/NotesScreen.kt",
            "ui/models/ModelsScreen.kt",
            "ui/components/AuraBottomBar.kt",
            "ui/bubble/BubbleCard.kt",
            "ui/subtitles/SubtitleCaption.kt",
            "ui/ime/ImeKeyboard.kt",
        )) {
            assertFalse(
                "$screen names the retired flat mode",
                mainSource(screen).contains("flat = true"),
            )
        }
    }

    @Test
    fun theShellWiresNoBackdropAndTheBarIsTheMonolith() {
        // The backdrop's retirement at its flagship seat: the
        // shell provides no capture state and marks no source —
        // the P1 wiring left with the glass — and the bar, its
        // first consumer, composes the floating monolith on the
        // Lamé bar shape without naming any blur library.
        val activity = mainSource("MainActivity.kt")
        assertFalse(activity.contains("LocalGlassBackdrop"))
        assertFalse(activity.contains("glassBackdropSource"))
        assertFalse(activity.contains("rememberGlassBackdropState"))
        assertFalse(activity.contains("dev.chrisbanes.haze"))
        val bar = mainSource("ui/components/AuraBottomBar.kt")
        assertTrue(bar.contains("tier = AuraSurfaceTier.MonolithFloating"))
        assertTrue(bar.contains("shape = AuraSquircleBar"))
        assertFalse(bar.contains("dev.chrisbanes.haze"))
    }

    @Test
    fun theBarFloatsOverTheContentAndTheListsClearIt() {
        // P4 (polish audit delta B1): the bar leaves the
        // Scaffold's in-flow bottomBar slot and floats over the
        // content in the shell's Box, so destination content
        // scrolls behind it (behind glass until wave 1, behind
        // the opaque monolith since). The destination lists carry
        // the bar's clearance as their bottom content padding —
        // the footprint (8 + 64 + 12) plus the lists' standing
        // 24 dp end gap — so a list scrolled to its end rests
        // its last item where the in-flow seat rested it.
        val activity = mainSource("MainActivity.kt")
        assertFalse(activity.contains("bottomBar = {"))
        assertTrue(activity.contains(".align(Alignment.BottomCenter)"))
        val bar = mainSource("ui/components/AuraBottomBar.kt")
        assertTrue(bar.contains("val AuraBarClearance: Dp = 108.dp"))
        assertTrue(bar.contains(".padding(top = 8.dp, bottom = 12.dp)"))
        for (screen in listOf(
            "ui/home/HomeScreen.kt",
            "ui/dictionary/DictionaryScreen.kt",
            "ui/style/StyleScreen.kt",
            "ui/settings/SettingsScreen.kt",
        )) {
            assertTrue(
                mainSource(screen).contains(
                    "contentPadding = PaddingValues(top = 8.dp, bottom = AuraBarClearance)"
                )
            )
        }
    }

    @Test
    fun backgroundIsMountainsFondoOnBothThemeHalves() {
        // The similarity pass (2026-12-19, delta 4): the fondo is
        // Mountain's sampled #11131A, one register with two
        // carriers. The Compose scheme carries it as SurfaceDark
        // and Theme.kt wires the background role from it (the
        // captures of the 1.3.4 pass measure this canvas exactly
        // #11131A, as does Mountain's inbox). The classic view
        // theme carries it as the @color/aura_canvas pair — the
        // night half is the sampled literal, the light half is
        // the Verdigrís canvas of LENGUAJE.md §2.1 (SurfaceLight
        // #F2F5F0), which superseded the DV-5 L2 derivation when
        // the classic bridge landed (wave 2).
        val colors = mainSource("ui/theme/Color.kt")
        assertTrue(colors.contains("val SurfaceDark = Color(0xFF11131A)"))
        val theme = mainSource("ui/theme/Theme.kt")
        assertTrue(theme.contains("background = SurfaceDark"))
        val light = RepoSource.read("app/src/main/res/values/colors.xml")
        assertTrue(light.contains("<color name=\"aura_canvas\">#F2F5F0</color>"))
        val night = RepoSource.read("app/src/main/res/values-night/colors.xml")
        assertTrue(night.contains("<color name=\"aura_canvas\">#11131A</color>"))
    }

    @Test
    fun classicCanvasPaintsTheFondoNotTheDynamicSurface() {
        // The neutral band the maintainer's 1.3.4 captures caught
        // (#131313, ≈49–104 dp at the top of every MainActivity
        // destination): the classic chrome resolved
        // ?attr/colorSurface through a classic theme that
        // DynamicColors (App.onCreate) covers with the wallpaper
        // palette, so the toolbar band, the app bars, the two
        // classic root canvases and every classic window framed
        // the Compose canvas in a neutral grey Mountain never
        // paints. The canvas painters now reference the fondo
        // resource directly — a colour reference the dynamic
        // overlay, which rewrites attributes, does not move.
        val styles = RepoSource.read("app/src/main/res/values/styles.xml")
        assertTrue(
            styles.contains(
                "<item name=\"android:windowBackground\">@color/aura_canvas</item>"
            )
        )
        assertTrue(
            styles.contains(
                "<item name=\"android:background\">@color/aura_canvas</item>"
            )
        )
        assertFalse(
            styles.contains(
                "<item name=\"android:background\">?attr/colorSurface</item>"
            )
        )
        // The Insights app bar left this list in wave 8: its
        // screen migrated to Compose (§4.2 Fase B) and its layout
        // is deleted with the migration; the composed app bar's
        // canvas is pinned by the wave-8 Insights contract.
        for (layout in listOf(
            "activity_main.xml",
            "activity_post_process_settings.xml",
            "activity_snippets.xml",
        )) {
            val source = RepoSource.read("app/src/main/res/layout/$layout")
            assertTrue(
                "$layout: the app bar must paint the fondo",
                source.contains("android:background=\"@color/aura_canvas\"")
            )
        }
        // The file-transcription root left this list in wave 8:
        // its screen migrated to Compose (§4.2 Fase B) and its
        // layout is deleted with the migration; the canvas the
        // composed screen paints is pinned by the wave-8 file
        // contract instead.
        for (layout in listOf(
            "activity_accessibility_disclosure.xml",
        )) {
            val source = RepoSource.read("app/src/main/res/layout/$layout")
            assertTrue(
                "$layout: the root canvas must paint the fondo",
                source.contains("android:background=\"@color/aura_canvas\"")
            )
            assertFalse(
                source.contains("android:background=\"?attr/colorSurface\"")
            )
        }
    }

    @Test
    fun selectedIndicatorIsTheMountainBlock() {
        // The 2026-12-19 alignment pass: the selected marker is
        // Mountain's block — dark-green primaryContainer with its
        // content in onPrimaryContainer, a fixed 56 dp height and
        // the 20 dp house squircle, never a stadium pill. The
        // width rule is Mountain's measured proportion, not an
        // absolute width: re-measured on the closing captures in
        // the visual correction pass (VC-5), Mountain's block
        // spans 72.4 dp of its 79.5 dp destination pitch — the
        // pitch minus ≈7 dp, a ≈91 % fill — so the block fills
        // the slot the bar's shell hands it, and no absolute cap
        // may return: the 72 dp cap of the similarity pass
        // (SIM-3) is superseded by Miguel's bar specification of
        // 2026-12-19 15:00 (a squircle block that fills its
        // segment), and his "tight" reading of the filled block
        // is answered by that same measured proportion.
        val source = mainSource("ui/components/AuraSelectedIndicator.kt")
        assertTrue(source.contains("shape = AuraSquircleBlock"))
        assertTrue(source.contains(".height(56.dp)"))
        assertTrue(source.contains(".fillMaxWidth()"))
        assertFalse(source.contains("widthIn"))
        assertTrue(
            source.contains(
                "containerColor: Color = MaterialTheme.colorScheme.primaryContainer"
            )
        )
        assertTrue(
            source.contains(
                "contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer"
            )
        )
    }

    @Test
    fun filledButtonsWearTheAffirmativeRegisterAndSelectionKeepsTheContainer() {
        // Wave 3 supersedes the register this pin used to fix.
        // The rule it replaced (RF-2, 2026-12-19, the
        // maintainer's option A) dressed a filled BUTTON in
        // Mountain's button register — solid primary with
        // onPrimary content — while SELECTION kept the dark
        // container register; that split belonged to the
        // similarity system. The closed Verdigris Acoustic
        // design (2026-12-27, LENGUAJE.md §2.1) names the deep
        // affirmative container — invariant #224434 with the
        // Affirmative content pair — as the one primary CTA
        // fill of the language, so the shared AuraButton wears
        // the Affirmative tokens now and the bright primary pair
        // leaves the kit's buttons. Selection keeps the
        // container register (the bar's selected block and the
        // chips' selected state, asserted below at the seats
        // this pin can reach), and the bar's block additionally
        // wears the Affirmative hairline §3.1 fixes for it. The
        // bubble card's Insert was the last raw full-width Button
        // wearing the old pair; wave 4, which owns the bubble,
        // re-seated it on the kit AuraButton (asserted below).
        val buttons = mainSource("ui/components/AuraButtons.kt")
        assertTrue(buttons.contains("AuraDesignTokens.Affirmative"))
        assertTrue(buttons.contains("affirmative.Container"))
        assertTrue(buttons.contains("affirmative.ContentDark"))
        assertFalse(
            buttons.contains(
                "containerColor = MaterialTheme.colorScheme.primary,"
            )
        )
        assertFalse(
            buttons.contains(
                "contentColor = MaterialTheme.colorScheme.onPrimary,"
            )
        )
        assertFalse(buttons.contains("colorScheme.primaryContainer"))
        assertFalse(buttons.contains("colorScheme.onPrimaryContainer"))
        val bubbleCard = mainSource("ui/bubble/BubbleCard.kt")
        val insert = bubbleCard.substringAfter("if (state.insertVisible)")
            .substringBefore("private fun HeaderRow")
        // Wave 4: Insert is the kit AuraButton — the deep
        // affirmative register above — and the bright pair is
        // gone from the card entirely.
        assertTrue(insert.contains("AuraButton("))
        assertFalse(
            insert.contains(
                "containerColor = MaterialTheme.colorScheme.primary,"
            )
        )
        assertFalse(
            insert.contains(
                "contentColor = MaterialTheme.colorScheme.onPrimary,"
            )
        )
        assertFalse(insert.contains("colorScheme.primaryContainer"))
        assertFalse(insert.contains("colorScheme.onPrimaryContainer"))
        // Selection keeps the container register: the bar's
        // selected block defaults to it, and the chip paints
        // it when selected in both its branches (the
        // FilterChip's selected colours and the static chip's
        // selected surface/content pair).
        val indicator = mainSource("ui/components/AuraSelectedIndicator.kt")
        assertTrue(
            indicator.contains(
                "containerColor: Color = MaterialTheme.colorScheme.primaryContainer"
            )
        )
        assertTrue(
            indicator.contains(
                "contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer"
            )
        )
        // And the selected block wears the §3.1 hairline: the
        // Affirmative border of §2.2, gradient on the dark
        // scheme and the primary-ink gradient on the light one.
        assertTrue(indicator.contains("AuraDesignTokens.Affirmative.Border"))
        assertTrue(indicator.contains("AuraDesignTokens.Affirmative.BorderLight"))
        val chip = mainSource("ui/components/AuraChip.kt")
        assertTrue(
            chip.contains(
                "selectedContainerColor = MaterialTheme.colorScheme.primaryContainer"
            )
        )
        assertTrue(
            chip.contains(
                "selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer"
            )
        )
        assertTrue(chip.contains("colorScheme.primaryContainer"))
        assertTrue(chip.contains("colorScheme.onPrimaryContainer"))
        // The inventory guard: the kit file is the only raw
        // filled Button( call site left in the whole Compose UI
        // (wave 4 took the bubble card's, the guard's second
        // entry until now), so no filled button anywhere can
        // fall back to an unregistered fill — every other button
        // seat is an AuraButton, an AuraSecondaryButton, an
        // AuraTextButton, an OutlinedButton or an IconButton,
        // none of which paints a filled register of its own.
        val uiDir = generateSequence(
            File(System.getProperty("user.dir")).absoluteFile
        ) { it.parentFile }
            .map {
                File(
                    it,
                    "app/src/main/java/com/marodriguezd/auratranscribe/ui"
                )
            }
            .first { it.isDirectory }
        val filledButton = Regex("(?<![A-Za-z])Button\\s*\\(")
        val offenders = uiDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { filledButton.containsMatchIn(it.readText()) }
            .map { it.name }
            .toList()
        assertEquals(
            listOf("AuraButtons.kt"),
            offenders.sorted(),
        )
    }

    @Test
    fun waveThreeKitSeatsExistAndTheBarCastsTheFloatingShadow() {
        // Wave 3's closing conditions (§5 row 3, §2.8, §3.1):
        // the switch, the field and the dialog exist as kit
        // components seated on the design's own tokens — the
        // switch's deep affirmative track and acoustic well,
        // the field's well and small squircle, the dialog's
        // floating monolith over the §2.2 scrim — and the bar
        // casts the floating tier's own 12 dp shadow: no
        // explicit elevation survives on its surface call (the
        // 8 dp of the similarity register is gone).
        val switch = mainSource("ui/components/AuraSwitch.kt")
        assertTrue(switch.contains("AuraDesignTokens.Affirmative.Container"))
        assertTrue(switch.contains("AuraDesignTokens.Acoustic.Well"))
        val field = mainSource("ui/components/AuraTextField.kt")
        assertTrue(field.contains("AuraDesignTokens.Acoustic.Well"))
        assertTrue(field.contains("AuraSquircleSmall"))
        val dialog = mainSource("ui/components/AuraDialog.kt")
        assertTrue(dialog.contains("AuraSurfaceTier.MonolithFloating"))
        assertTrue(dialog.contains("AuraDesignTokens.Elevation.ScrimDark"))
        val bar = mainSource("ui/components/AuraBottomBar.kt")
        assertFalse(bar.contains("shadowElevation = 8.dp"))
        assertTrue(bar.contains("tier = AuraSurfaceTier.MonolithFloating"))
    }

    @Test
    fun blockDividerIsTheKitsOneHairlineWithTheAppearanceValues() {
        // The refinement pass of 2026-12-19 (RF-1): the hairline
        // Settings' Appearance group has always drawn between
        // its Tema and Idioma rows — Material3's divider at
        // 1 dp in outlineVariant, no insets of its own — is
        // factored into the kit as the one block divider, so
        // the grouped blocks the maintainer named (Estilo,
        // Diccionario, Ajustes' other groups, and the same
        // shape in Inicio and Modelos) separate their rows
        // with that exact line and no second divider style can
        // appear. The values are the Appearance line's own,
        // stated explicitly in the component.
        val divider = mainSource("ui/components/AuraBlockDivider.kt")
        assertTrue(divider.contains("fun AuraBlockDivider("))
        assertTrue(divider.contains("thickness = 1.dp"))
        assertTrue(
            divider.contains(
                "color = MaterialTheme.colorScheme.outlineVariant"
            )
        )
        // The inventory guard: the kit component is the only
        // raw HorizontalDivider call site in the whole Compose
        // UI — every seat consumes AuraBlockDivider, so no
        // screen can restyle the line on its own.
        val uiDir = generateSequence(
            File(System.getProperty("user.dir")).absoluteFile
        ) { it.parentFile }
            .map {
                File(
                    it,
                    "app/src/main/java/com/marodriguezd/auratranscribe/ui"
                )
            }
            .first { it.isDirectory }
        val rawDivider = Regex("HorizontalDivider\\s*\\(")
        val offenders = uiDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { rawDivider.containsMatchIn(it.readText()) }
            .map { it.name }
            .toList()
        assertEquals(listOf("AuraBlockDivider.kt"), offenders)
    }
}
