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
 * chain, a policy file's purity, a panel's absence of animation)
 * are pinned against the sources, and the runtime-testable parts
 * have their own suites (`GlassBlurPolicyTest`,
 * `AuraStateGrammarTest`).
 */
class VisualFoundationContractTest {

    private fun mainSource(relative: String): String = RepoSource.read(
        "app/src/main/java/com/marodriguezd/auratranscribe/$relative"
    )

    @Test
    fun glassSurfaceInstallsNoPointerInputAndNoMaterialSurface() {
        // The 1.3.0 tap failure's lesson, applied to the new kit:
        // the glass paints like BubbleSurface — graphicsLayer,
        // border, background, clip — and never claims touches.
        val source = mainSource("ui/components/AuraGlassSurface.kt")
        assertFalse(source.contains("pointerInput("))
        assertFalse(source.contains("androidx.compose.ui.input.pointer"))
        assertFalse(source.contains("import androidx.compose.material3.Surface"))
        val plainSurfaceCall = Regex("(?<![A-Za-z])Surface\\s*\\(")
        assertFalse(plainSurfaceCall.containsMatchIn(source))
    }

    @Test
    fun glassSurfaceDefaultsAreTheDecidedRecipe() {
        val source = mainSource("ui/components/AuraGlassSurface.kt")
        assertTrue(source.contains("shape: Shape = AuraSquircleLarge"))
        assertTrue(source.contains("strength: GlassStrength = GlassStrength.Standard"))
        assertTrue(source.contains("contentColorFor(tint)"))
    }

    @Test
    fun glassTokensCarryTheBoardNumbers() {
        val source = mainSource("ui/theme/Glass.kt")
        assertTrue(source.contains("val CornerRadius: Dp = 26.dp"))
        // The Standard strength is the frosted-glass reference's
        // card seat (spike 2, 2026-12-25), re-pinned from the
        // board's 0.84f — the value that made the shipped glass
        // read as opaque.
        assertTrue(source.contains("Standard(0.40f)"))
        assertTrue(source.contains("const val BLUR_BEHIND_RADIUS_DP: Float = 24f"))
    }

    @Test
    fun blurPolicyStaysPureAndNamesItsVerdicts() {
        // The policy is JVM-tested, which only works while it has
        // no Android imports; the per-kind verdicts are pinned so
        // a quiet edit cannot re-route a window kind.
        val source = mainSource("ui/theme/GlassBlurPolicy.kt")
        assertFalse(source.contains("import android"))
        assertTrue(
            source.contains(
                "GlassWindowKind.ACTIVITY -> GlassMechanism.TINTED_TRANSLUCENCY"
            )
        )
        // V6R re-routed the IME through the shared platform gate
        // (its window is the service's own SoftInputWindow); the
        // pin names the new verdict so it cannot drift quietly
        // either.
        assertTrue(
            source.contains(
                "GlassWindowKind.IME -> backdropBlurWhenOffered(sdkInt, crossWindowBlurEnabled)"
            )
        )
        assertTrue(source.contains("GlassWindowKind.OVERLAY ->"))
        // Route D (the polish pass) routes the dialog's own
        // window through the same shared gate: a dialog is a
        // separate platform window whose attributes the app
        // writes once shown, like the overlay's params.
        assertTrue(
            source.contains(
                "GlassWindowKind.DIALOG -> backdropBlurWhenOffered(sdkInt, crossWindowBlurEnabled)"
            )
        )
        assertTrue(source.contains("CROSS_WINDOW_BLUR_MIN_SDK: Int = 31"))
    }

    @Test
    fun dialogFrostAppliesBlurThroughThePolicy() {
        // Route D's applier: the dialog host hands its window to
        // DialogGlassFrost, which asks the pure policy for the
        // DIALOG radius and pushes the window's attributes back
        // through GlassWindowBlur — the IME's dance. The platform
        // setter and the flag are touched only inside the kit's
        // one Android-bound applier, never in the frost helper or
        // the Compose hand-off.
        val frost = mainSource("ui/theme/DialogGlassFrost.kt")
        assertTrue(frost.contains("GlassBlurPolicy.blurBehindRadiusPx("))
        assertTrue(frost.contains("GlassWindowKind.DIALOG"))
        assertTrue(frost.contains("GlassWindowBlur.apply("))
        assertTrue(frost.contains("win.setAttributes(attrs)"))
        assertFalse(frost.contains("setBlurBehindRadius"))
        assertFalse(frost.contains("FLAG_BLUR_BEHIND"))
        // The Compose half only finds the dialog's window (via
        // the DialogWindowProvider the Dialog installs) and hands
        // it over; it applies nothing itself.
        val helper = mainSource("ui/components/FrostedDialogWindow.kt")
        assertTrue(helper.contains("DialogWindowProvider"))
        assertTrue(helper.contains("DialogGlassFrost.apply("))
        assertFalse(helper.contains("GlassWindowBlur"))
        assertFalse(helper.contains("FLAG_BLUR_BEHIND"))
    }

    @Test
    fun imeWindowAppliesBlurThroughThePolicy() {
        // V6R routes the IME window's blur-behind through the kit,
        // exactly as V5 routed the bubble's: the service asks the
        // pure policy for the IME radius and hands the window's
        // attributes to the applier; it never touches the platform
        // setter or the flag itself.
        val source = mainSource("RustInputMethodService.kt")
        assertTrue(source.contains("GlassBlurPolicy.blurBehindRadiusPx("))
        assertTrue(source.contains("GlassWindowKind.IME"))
        assertTrue(source.contains("GlassWindowBlur.apply("))
        assertFalse(source.contains("setBlurBehindRadius"))
        assertFalse(source.contains("FLAG_BLUR_BEHIND"))
    }

    @Test
    fun bubbleWindowAppliesBlurThroughThePolicy() {
        // V5 routes the bubble window's blur-behind through the
        // kit: the service asks the pure policy for the OVERLAY
        // radius and hands the params to the applier, and never
        // touches the platform setter itself (the one direct call
        // the service used to make, with its own radius constant).
        val source = mainSource("FloatingOverlayService.kt")
        assertTrue(source.contains("GlassBlurPolicy.blurBehindRadiusPx("))
        assertTrue(source.contains("GlassWindowKind.OVERLAY"))
        assertTrue(source.contains("GlassWindowBlur.apply("))
        assertFalse(source.contains("setBlurBehindRadius"))
        assertFalse(source.contains("FLAG_BLUR_BEHIND"))
    }

    @Test
    fun settingsAndModelsClassicDialogsAllFrostTheirWindows() {
        // Route D, classic half: every dialog the Settings and
        // Models classic hosts show through a builder — the
        // post-processing screen's prompt and app-rule dialogs,
        // the shared local-model dialogs and the refinement
        // offer — is handed to DialogGlassFrost right after its
        // show. The count of shows and the count of hand-offs
        // agree file by file, so a dialog added without the
        // hand-off (or a hand-off left behind by a removed
        // dialog) fails here. The flag and the platform setter
        // stay inside the kit's applier: no host touches them.
        val hosts = listOf(
            "LocalModelSettings.kt",
            "PostProcessSettingsActivity.kt",
            "RefinementActivation.kt",
        )
        for (host in hosts) {
            val source = mainSource(host)
            assertEquals(
                "$host: every shown dialog must be handed to the frost",
                Regex("\\.show\\(\\)").findAll(source).count(),
                Regex("DialogGlassFrost\\.apply\\(").findAll(source).count(),
            )
            assertFalse(source.contains("FLAG_BLUR_BEHIND"))
            assertFalse(source.contains("setBlurBehindRadius"))
        }
    }

    @Test
    fun settingsAndModelsComposeDialogsAllFrostTheirWindows() {
        // Route D, Compose half: every Material3 AlertDialog the
        // Settings and Models screens compose — the two picker
        // shells and Models' catalogue, engine-choice, delete,
        // import and unverified dialogs — carries the
        // FrostedDialogWindow hand-off inside its content, so its
        // window goes through the DIALOG verdict. The counts of
        // dialogs and hand-offs agree per file, as on the classic
        // side.
        val screens = listOf(
            "ui/settings/SettingsScreen.kt",
            "ui/models/ModelsScreen.kt",
        )
        for (screen in screens) {
            val source = mainSource(screen)
            assertEquals(
                "$screen: every composed dialog must be handed to the frost",
                Regex("(?<![A-Za-z])AlertDialog\\(").findAll(source).count(),
                Regex("FrostedDialogWindow\\(\\)").findAll(source).count(),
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
        assertTrue(models.contains("shape = AuraSquircleSmall"))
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
        assertTrue(shapes.contains("SUPERELLIPSE_EXPONENT: Float = 0.5f"))
        val type = mainSource("ui/theme/Type.kt")
        assertTrue(type.contains("object AuraT3Type"))
        assertTrue(type.contains("val StateWord: TextStyle"))
        assertTrue(type.contains("val ScreenHeadline: TextStyle"))
        // The existing scale is untouched for unmigrated screens.
        assertTrue(type.contains("val AuraTypography = Typography("))
    }

    @Test
    fun syneIsTheMainTitleFaceAndEverythingElseKeepsThePlatformFamily() {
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
        // caption and the T3 section header) keep the platform
        // family.
        assertEquals(
            15,
            Regex("fontFamily = FontFamily.Default").findAll(type).count(),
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
        // only in the AuraCard previews, and headline-medium only
        // as the Models download card's progress sentence (its
        // largest type, by that card's own pin).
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
    fun statePanelCarriesNoAnimationImports() {
        // DV-4: on a working surface only the signal animates;
        // the panel that hosts the discrete states must not grow
        // chrome animation of its own.
        val source = mainSource("ui/components/AuraStatePanel.kt")
        assertFalse(source.contains("import androidx.compose.animation"))
        assertFalse(source.contains("Animatable"))
        assertTrue(source.contains("AuraStateGeometry.ActionSlot"))
    }

    @Test
    fun glassBackdropModeIsOptInGatedAndFallsBackToTheTintChain() {
        // P1: the backdrop mode exists in the one glass surface,
        // opt-in per surface, gated by the pure house gate, and
        // the pre-P1 tint chain is still the fallback paint — so
        // the #191 touch contract pinned above covers the new
        // mode too (no pointer-input node in either chain).
        val source = mainSource("ui/components/AuraGlassSurface.kt")
        assertTrue(source.contains("backdrop: Boolean = false"))
        assertTrue(source.contains("AuraGlass.backdropRenders("))
        assertTrue(source.contains("LocalGlassBackdrop.current"))
        assertTrue(source.contains("hazeBlur("))
        assertTrue(source.contains("HazeInput.Sources("))
        assertTrue(
            source.contains(
                ".background(color = tint.copy(alpha = strength.tintAlpha), shape = shape)"
            )
        )
        assertTrue(source.contains("paint = paint.clip(shape)"))
    }

    @Test
    fun flatRegisterIsTheInFlowFinishAndGlassKeepsTheFloatingSeats() {
        // The similarity pass (2026-12-19, deciding the polish
        // audit's parked I4): the kit's one surface carries the
        // flat register as a first-class mode — the tint at full
        // opacity as an opaque tonal step — and flat never
        // consumes the backdrop, because in-flow content is the
        // capture's source, not its consumer. The in-flow screens
        // opt in; the floating seats (bar, bubble, subtitles,
        // IME) keep the glass chain and never name the flat mode.
        val source = mainSource("ui/components/AuraGlassSurface.kt")
        assertTrue(source.contains("flat: Boolean = false"))
        assertTrue(source.contains(".background(color = tint, shape = shape)"))
        assertTrue(source.contains("backdrop && !flat"))
        for (screen in listOf(
            "ui/home/HomeScreen.kt",
            "ui/dictionary/DictionaryScreen.kt",
            "ui/style/StyleScreen.kt",
            "ui/settings/SettingsScreen.kt",
            "ui/notes/NotesScreen.kt",
            "ui/models/ModelsScreen.kt",
        )) {
            assertTrue(mainSource(screen).contains("flat = true"))
        }
        for (floating in listOf(
            "ui/components/AuraBottomBar.kt",
            "ui/bubble/BubblePill.kt",
            "ui/bubble/BubbleCard.kt",
            "ui/subtitles/SubtitleCaption.kt",
            "ui/ime/ImeKeyboard.kt",
        )) {
            assertFalse(mainSource(floating).contains("flat = true"))
        }
    }

    @Test
    fun glassBackdropTokensCarryTheHouseNumbers() {
        val source = mainSource("ui/theme/Glass.kt")
        assertTrue(source.contains("const val BACKDROP_MIN_SDK: Int = 31"))
        // The grain is the frosted-glass reference's satin factor
        // (spike 2, 2026-12-25: 3,4–3,8 %), re-pinned from the
        // library default of 0,15 the kit originally inherited.
        assertTrue(source.contains("const val BACKDROP_NOISE_FACTOR: Float = 0.036f"))
        assertTrue(source.contains("fun backdropRenders("))
    }

    @Test
    fun hazeStaysInsideTheKitAndTheShellWiresTheSource() {
        // The library boundary: Haze is named only by the kit's
        // backdrop file and the glass surface itself; the shell
        // wires the source through the kit's wrappers, and the
        // bar — the first consumer — opts in without naming the
        // library.
        val backdrop = mainSource("ui/theme/GlassBackdrop.kt")
        assertTrue(backdrop.contains("val LocalGlassBackdrop"))
        assertTrue(backdrop.contains("rememberHazeState()"))
        assertTrue(backdrop.contains("hazeSource(state)"))
        val activity = mainSource("MainActivity.kt")
        assertTrue(
            activity.contains("LocalGlassBackdrop provides glassBackdropState")
        )
        assertTrue(activity.contains(".glassBackdropSource(glassBackdropState)"))
        assertFalse(activity.contains("dev.chrisbanes.haze"))
        assertFalse(activity.contains(".hazeSource("))
        val bar = mainSource("ui/components/AuraBottomBar.kt")
        assertTrue(bar.contains("backdrop = true"))
        assertFalse(bar.contains("dev.chrisbanes.haze"))
    }

    @Test
    fun theBarFloatsOverTheContentAndTheListsClearIt() {
        // P4 (polish audit delta B1): the bar leaves the
        // Scaffold's in-flow bottomBar slot and floats over the
        // content in the shell's Box, so destination content
        // scrolls behind its glass and the P1 backdrop finally
        // has something to frost. The destination lists carry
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
        // the scheme's light background (the DV-5 L2 derivation;
        // Mountain has no sampled light render, so no second
        // sample is invented).
        val colors = mainSource("ui/theme/Color.kt")
        assertTrue(colors.contains("val SurfaceDark = Color(0xFF11131A)"))
        val theme = mainSource("ui/theme/Theme.kt")
        assertTrue(theme.contains("background = SurfaceDark"))
        val light = RepoSource.read("app/src/main/res/values/colors.xml")
        assertTrue(light.contains("<color name=\"aura_canvas\">#F4F6F0</color>"))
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
        for (layout in listOf(
            "activity_main.xml",
            "activity_insights.xml",
            "activity_post_process_settings.xml",
            "activity_snippets.xml",
        )) {
            val source = RepoSource.read("app/src/main/res/layout/$layout")
            assertTrue(
                "$layout: the app bar must paint the fondo",
                source.contains("android:background=\"@color/aura_canvas\"")
            )
        }
        for (layout in listOf(
            "activity_accessibility_disclosure.xml",
            "transcribe_file_activity.xml",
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
    fun filledButtonsWearThePrimaryRegisterAndSelectionKeepsTheContainer() {
        // The decided rule (RF-2, 2026-12-19, the maintainer's
        // option A): a filled BUTTON wears Mountain's button
        // register — solid primary with onPrimary content
        // (#A5D48B / #123802 on the dark scheme), the pair on
        // every action button in Mountain's captures — while
        // SELECTION keeps the dark container register (#295017
        // with #C0F0A5 content). The visual correction pass
        // (VC-1, earlier the same day) had dressed the buttons
        // in that container, reading Mountain's bar block and
        // Pomodoro duration chip as its button treatment;
        // RF-2's pixel measurement showed both are selection
        // surfaces — Mountain's themed FilledButton is primary /
        // onPrimary without exception — and the maintainer's
        // eye struck the green-on-green read the container pair
        // gave the buttons (its contrast was never the
        // problem: 7.21:1). So the button register lives on
        // the shared AuraButton, every call site inherits it,
        // and the bubble card's one raw full-width Button wears
        // it too; the bar's selected block and the chips'
        // selected state keep the container register, asserted
        // below at the seats this pin can reach.
        val buttons = mainSource("ui/components/AuraButtons.kt")
        assertTrue(
            buttons.contains(
                "containerColor = MaterialTheme.colorScheme.primary,"
            )
        )
        assertTrue(
            buttons.contains(
                "contentColor = MaterialTheme.colorScheme.onPrimary,"
            )
        )
        assertFalse(buttons.contains("colorScheme.primaryContainer"))
        assertFalse(buttons.contains("colorScheme.onPrimaryContainer"))
        val bubbleCard = mainSource("ui/bubble/BubbleCard.kt")
        val insert = bubbleCard.substringAfter("if (state.insertVisible)")
            .substringBefore("private fun glassStrengthFor")
        assertTrue(
            insert.contains(
                "containerColor = MaterialTheme.colorScheme.primary,"
            )
        )
        assertTrue(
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
        // The inventory guard: those two files are the only raw
        // filled Button( call sites in the whole Compose UI, so
        // no filled button anywhere can fall back to an
        // unregistered fill — every other button seat is an
        // AuraButton, an AuraTextButton, an OutlinedButton or an
        // IconButton, none of which paints a filled register of
        // its own.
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
            listOf("AuraButtons.kt", "BubbleCard.kt").sorted(),
            offenders.sorted(),
        )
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
