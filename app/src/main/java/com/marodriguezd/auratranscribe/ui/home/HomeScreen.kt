package com.marodriguezd.auratranscribe.ui.home

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.marodriguezd.auratranscribe.DictationHistory
import com.marodriguezd.auratranscribe.DictionaryPairs
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraBarClearance
import com.marodriguezd.auratranscribe.ui.components.AuraBlockDivider
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraChip
import com.marodriguezd.auratranscribe.ui.components.AuraGlassSurface
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.components.FrostedDialogWindow
import com.marodriguezd.auratranscribe.ui.theme.AuraGlass
import com.marodriguezd.auratranscribe.ui.theme.AuraPrimarySurface
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.HeroInteriorBrush
import com.marodriguezd.auratranscribe.ui.theme.PrimaryGradientBrush
import com.marodriguezd.auratranscribe.ui.theme.PrimaryGradientContent
import com.marodriguezd.auratranscribe.ui.theme.PrimaryGradientStart
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

// The Home destination in the I2 shape of the visual phase
// (DV-6.1, «Grabar primero»): the record disc as the hero, the
// ready word as the largest quiet type, the status zone as one
// slim line that grows into the amber card on a problem, and the
// history as glass cards below. The state classes live with their
// presentation model in HomeStatusPresentation.kt. The state and
// every action stay in MainActivity; this is rendering only.
@Composable
fun HomeScreen(
    setup: HomeSetupState,
    pipeline: HomePipelineState,
    entries: List<DictationHistory.Entry>,
    historyDayLabel: (Long) -> String,
    onModelStepClick: () -> Unit,
    onOverlayStepClick: () -> Unit,
    onAccessibilityStepClick: () -> Unit,
    onStatsClick: () -> Unit,
    onStartDictating: () -> Unit,
    onPipelineFixClick: () -> Unit,
    onNotesClick: () -> Unit,
    onCopyEntry: (DictationHistory.Entry) -> Unit,
    onDeleteEntry: (DictationHistory.Entry) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    // The two history deletes ask first (Miguel's order,
    // 2026-12-19): the trash and the clear action only raise
    // their confirmation state here; the delete callbacks
    // themselves live behind the dialog's confirm action, so
    // a tap can no longer delete on its own.
    var pendingDelete by remember { mutableStateOf<DictationHistory.Entry?>(null) }
    var pendingFix by remember {
        mutableStateOf<Pair<DictationHistory.Entry, Pair<String, String>>?>(null)
    }
    var clearConfirmationShown by remember { mutableStateOf(false) }
    val visible = remember(entries, query) { DictationHistory.search(entries, query) }
    val statusBlocks = HomeStatusPresentation.blocks(setup, pipeline)
    val context = LocalContext.current
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = AuraBarClearance),
    ) {
        item {
            Text(
                text = stringResource(R.string.welcome_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
        }
        item { HeroSection(onStartDictating) }
        statusBlocks.forEach { block ->
            item {
                when (block) {
                    HomeStatusBlock.SETUP_CARD -> SetupCard(
                        setup, onModelStepClick, onOverlayStepClick, onAccessibilityStepClick
                    )
                    HomeStatusBlock.PIPELINE_CARD -> PipelineCard(pipeline, onPipelineFixClick)
                    HomeStatusBlock.STATUS_LINE -> StatusLine(pipeline)
                }
            }
        }
        item { StatsRow(entries, onStatsClick) }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    // A section header is a small-caps label, not
                    // a headline (VC-3, 2026-12-19).
                    text = stringResource(R.string.home_history_title)
                        .uppercase(Locale.ROOT),
                    style = AuraT3Type.SectionHeader,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                AuraTextButton(onClick = { clearConfirmationShown = true }) {
                    Text(stringResource(R.string.home_history_clear))
                }
            }
        }
        item {
            // The search field in the flat register (the
            // similarity pass, 2026-12-19): a filled field on
            // the card step with no outline and no indicator —
            // in flow, Mountain's surfaces carry no border, and
            // the field is one of them. The search behaviour is
            // the old field's exactly.
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                placeholder = { Text(stringResource(R.string.home_history_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (visible.isEmpty()) {
            item {
                Text(
                    text = stringResource(
                        if (entries.isEmpty()) {
                            R.string.home_history_empty
                        } else {
                            R.string.home_history_no_results
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp, bottom = 16.dp),
                )
            }
        } else {
            itemsIndexed(
                visible,
                key = { index, entry -> "${entry.timestampMillis}:$index" },
            ) { _, entry ->
                val time = remember(entry.timestampMillis) {
                    DateFormat.getTimeFormat(context).format(Date(entry.timestampMillis))
                }
                HistoryEntryCard(
                    entry = entry,
                    caption = "${historyDayLabel(entry.timestampMillis)} · $time",
                    onCopy = { onCopyEntry(entry) },
                    onDelete = { pendingDelete = entry },
                    onFixPair = { pair -> pendingFix = entry to pair },
                )
            }
            item { Spacer(Modifier.size(4.dp)) }
        }
        item { NotesCard(onNotesClick) }
    }
    pendingDelete?.let { entry ->
        HistoryDeleteConfirmationDialog(
            title = stringResource(R.string.home_history_delete_title),
            body = stringResource(R.string.home_history_delete_body),
            confirmLabel = stringResource(R.string.home_history_delete),
            onConfirm = {
                pendingDelete = null
                onDeleteEntry(entry)
            },
            onDismiss = { pendingDelete = null },
        )
    }
    if (clearConfirmationShown) {
        HistoryDeleteConfirmationDialog(
            title = stringResource(R.string.home_history_clear_title),
            body = stringResource(R.string.home_history_clear_body),
            confirmLabel = stringResource(R.string.home_history_clear),
            onConfirm = {
                clearConfirmationShown = false
                onClearHistory()
            },
            onDismiss = { clearConfirmationShown = false },
        )
    }
    pendingFix?.let { (_, pair) ->
        HistoryFixTermDialog(
            heard = pair.first,
            initial = pair.second,
            onSave = { right ->
                pendingFix = null
                DictionaryPairs.upsertPair(context.filesDir, pair.first, right)
            },
            onDismiss = { pendingFix = null },
        )
    }
}

// The confirmation both history deletes now pass through: the
// house's frosted dialog — a Compose AlertDialog whose window
// takes the kit's DIALOG frost through FrostedDialogWindow,
// the Models delete's shape — with the destructive verb as
// its confirm action and Cancel as its way out. Dismissing
// it, by the button, the scrim or the back key, deletes
// nothing: the delete itself sits only in the confirm action
// the caller hands in.
@Composable
private fun HistoryDeleteConfirmationDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            FrostedDialogWindow()
            Text(body)
        },
        confirmButton = {
            AuraTextButton(onClick = onConfirm) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

// The fix sheet of the original view (piece M7c): the same
// frosted dialog as the delete confirmations, carrying the heard
// term the user tapped and one field for what it should have said,
// prefilled with what the dictionary writes today. Saving hands
// the pair to DictionaryPairs; the proximity stage applies it
// from the next dictation on.
@Composable
private fun HistoryFixTermDialog(
    heard: String,
    initial: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_history_fix_title)) },
        text = {
            FrostedDialogWindow()
            Column {
                Text(
                    text = heard,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        disabledIndicatorColor = Color.Transparent,
                    ),
                )
            }
        },
        confirmButton = {
            AuraTextButton(
                onClick = { onSave(value) },
                enabled = value.isNotBlank(),
            ) {
                Text(stringResource(R.string.home_history_fix_save))
            }
        },
        dismissButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun SetupCard(
    setup: HomeSetupState,
    onModelStepClick: () -> Unit,
    onOverlayStepClick: () -> Unit,
    onAccessibilityStepClick: () -> Unit,
) {
    AmberCard(Modifier.padding(bottom = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.setup_card_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.tertiary,
            )
            Text(
                text = stringResource(R.string.setup_card_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            SetupRow("1", setup.modelDone, stringResource(R.string.setup_step_model), onModelStepClick)
            AuraBlockDivider()
            SetupRow(
                "2",
                setup.overlayDone,
                stringResource(R.string.setup_step_overlay),
                onOverlayStepClick,
            )
            AuraBlockDivider()
            SetupRow(
                "3",
                setup.accessibilityDone,
                stringResource(R.string.setup_step_accessibility),
                onAccessibilityStepClick,
            )
        }
    }
}

// The amber protagonist card of the status zone (DV-2 + DV-6.1's
// failure rule): the kit's flat register over the tertiary
// container — the deep amber of the dark scheme at full step,
// its M3 tonal derivation in light (DV-5) — with the body text
// held on the surface color so only the title carries the amber
// voice. The card sits in flow, so it takes the flat finish
// (the similarity pass, 2026-12-19); the amber itself is the
// state signal and keeps its full voice. A problem is a state,
// and this is how a state looks on Home.
@Composable
private fun AmberCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    AuraGlassSurface(
        modifier = modifier,
        flat = true,
        tint = MaterialTheme.colorScheme.tertiaryContainer,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onSurface
        ) {
            content()
        }
    }
}

// The slim status line: the pipeline's one status sentence and its
// readiness dot on the flat step, the sentence headed by the active
// model's catalogue name when one is known. Single-line by
// contract — the sentence truncates with an ellipsis rather than
// wrapping, so the zone stays one line tall however long a locale
// runs.
@Composable
private fun StatusLine(pipeline: HomePipelineState) {
    val statusRes = pipeline.statusRes ?: return
    AuraGlassSurface(Modifier.fillMaxWidth().padding(bottom = 16.dp), flat = true) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(
                        if (HomeStatusPresentation.lineLit(pipeline)) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        CircleShape,
                    )
            )
            Text(
                text = HomeStatusPresentation.lineText(
                    pipeline.modelName, stringResource(statusRes)
                ),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
    }
}

// The I2 hero (DV-6.1, «Grabar primero»): the record action is the
// screen — a large disc carrying the Aura waveform mark, the ready
// word as the largest quiet type (the T3 rest register,
// AuraT3Type.StateWord) and the shipped steps line as its caption.
// The disc is the one action: it runs the same start flow the
// pre-V1 hero card's button ran, and it carries that button's
// label as its content description. At rest the word names the
// ready state — the same status_ready string the bubble and the
// IME already speak.
//
// The hero's material is Mountain's focal treatment, as the
// visual correction pass of 2026-12-19 settled it. The disc as
// the polish pass painted it — the sampled gradient as a solid
// fill, the kit's depth layered inside it — still read as a
// sticker floating on dead canvas: a filled circle is a
// sticker, however it is shaded. Mountain's own focal circle
// is a ring: the gradient lives on the ring's band
// (AuraPrimarySurface.HERO_RING_WIDTH of its
// AuraPrimarySurface.HERO_DIAMETER, the proportions measured
// on its captures), the interior is the dark radial fall of
// HeroInteriorBrush — Mountain's ring interior, #2A2F2F at the
// centre settling to #1E1F27 at the rim — and the mark, half
// the interior across, sits in the gradient's light register
// over that dark, as Mountain's readout sits light inside its
// ring. The kit's depth grammar stays on the surface: the top
// sheen, a 1 dp edge in the dark-green register and a soft
// inner shadow at the foot. The exterior halo stays gone:
// measured on the maintainer's capture it contributed +4–6
// luminance, i.e. nothing, and Mountain puts no halo on any
// surface.
@Composable
private fun HeroSection(onStartDictating: () -> Unit) {
    val description = stringResource(R.string.home_start_button)
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(AuraPrimarySurface.HERO_DIAMETER)
                .clip(CircleShape)
                .background(HeroInteriorBrush)
                .border(
                    BorderStroke(
                        AuraGlass.EdgeWidth,
                        PrimaryGradientContent.copy(alpha = AuraPrimarySurface.EDGE_ALPHA),
                    ),
                    CircleShape,
                )
                .clickable(role = Role.Button, onClick = onStartDictating)
                .semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            // The gradient's band: the ring the focal circle is
            // drawn with, in the measured horizontal gradient.
            Box(
                Modifier
                    .matchParentSize()
                    .border(
                        BorderStroke(
                            AuraPrimarySurface.HERO_RING_WIDTH,
                            PrimaryGradientBrush,
                        ),
                        CircleShape,
                    )
            )
            // The kit's sheen, carried to the ring: white at
            // HIGHLIGHT_ALPHA entering, gone by HIGHLIGHT_FRACTION
            // of the height (the AuraGlassSurface chain's stops).
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.White.copy(alpha = AuraGlass.HIGHLIGHT_ALPHA),
                            AuraGlass.HIGHLIGHT_FRACTION to Color.Transparent,
                        )
                    )
            )
            // The inner shadow pooled at the foot: the depth
            // Mountain's ring keeps inside, here the gradient's
            // own dark register rising from the bottom edge.
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            AuraPrimarySurface.FOOT_SHADOW_START to Color.Transparent,
                            1f to PrimaryGradientContent.copy(
                                alpha = AuraPrimarySurface.FOOT_SHADOW_ALPHA
                            ),
                        )
                    )
            )
            Icon(
                painter = painterResource(R.drawable.ic_aura_mark),
                contentDescription = null,
                // The mark in the gradient's light register over
                // the dark interior, as Mountain's readout is
                // light inside its ring — the dark content colour
                // belongs to the filled surfaces (the IME's rest
                // surface keeps it over the solid gradient).
                tint = PrimaryGradientStart,
                modifier = Modifier.size(AuraPrimarySurface.HERO_MARK_SIZE),
            )
        }
        Text(
            text = stringResource(R.string.status_ready),
            style = AuraT3Type.StateWord,
            modifier = Modifier.padding(top = 12.dp),
        )
        Text(
            text = stringResource(R.string.home_start_steps),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun SetupRow(number: String, done: Boolean, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (done) "✓" else number,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

// The frame's inline stats: the word count large at the left, the two
// detail lines at its right; the whole row opens Insights.
@Composable
private fun StatsRow(entries: List<DictationHistory.Entry>, onClick: () -> Unit) {
    val words = remember(entries) {
        NumberFormat.getIntegerInstance().format(DictationHistory.totalWords(entries))
    }
    val todayCount = remember(entries) {
        DictationHistory.today(entries, System.currentTimeMillis()).size
    }
    val description = stringResource(R.string.home_stats_open_insights)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The counter auto-fits on one line (Miguel's option A,
        // 2026-12-19): it sits in the row's weighted slot, so
        // the detail column is measured first at its own width
        // and the slot is what the row truly leaves the
        // counter. The text is measured at its base size and
        // HomeStatsFit shrinks it just enough for that slot,
        // so it never wraps and never reaches the column, at
        // any count; counts that fit render exactly as before.
        val counterText = stringResource(R.string.home_stats_words, words)
        // The stats numeral is the one register Mountain sets in
        // Syne ExtraBold (its scale headlines stay at Bold): the
        // displaySmall style already carries the headline family,
        // so only the weight is raised here.
        val counterStyle = MaterialTheme.typography.displaySmall.copy(
            fontWeight = FontWeight.ExtraBold,
        )
        BoxWithConstraints(Modifier.weight(1f, fill = false)) {
            val textMeasurer = rememberTextMeasurer()
            val measuredWidthPx = remember(counterText, counterStyle) {
                textMeasurer.measure(
                    text = counterText,
                    style = counterStyle,
                    constraints = Constraints(maxWidth = Constraints.Infinity),
                ).size.width
            }
            val baseSizeSp = counterStyle.fontSize.value
            val fittedSizeSp = HomeStatsFit.fontSizeSp(
                measuredWidthPx = measuredWidthPx.toFloat(),
                availableWidthPx = constraints.maxWidth.toFloat(),
                baseSizeSp = baseSizeSp,
            )
            Text(
                text = counterText,
                style = counterStyle.copy(
                    fontSize = fittedSizeSp.sp,
                    // The line height scales with the size, so
                    // the register shrinks as one piece.
                    lineHeight = if (counterStyle.lineHeight.isSpecified) {
                        (counterStyle.lineHeight.value * (fittedSizeSp / baseSizeSp)).sp
                    } else {
                        counterStyle.lineHeight
                    },
                ),
                maxLines = 1,
                softWrap = false,
            )
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                text = stringResource(R.string.home_stats_spoken_so_far),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = stringResource(R.string.home_stats_detail, entries.size, todayCount),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PipelineCard(pipeline: HomePipelineState, onFixClick: () -> Unit) {
    val statusRes = pipeline.statusRes
    val fixLabelRes = pipeline.fixLabelRes
    AmberCard(Modifier.padding(bottom = 16.dp)) {
        Column {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.home_pipeline_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                    Text(
                        text = if (statusRes != null) stringResource(statusRes) else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (pipeline.cleaned) {
                    AuraChip(
                        label = stringResource(R.string.home_pipeline_on),
                        selected = true,
                        onClick = null,
                    )
                }
            }
            if (fixLabelRes != null) {
                AuraButton(
                    onClick = onFixClick,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                ) {
                    Text(stringResource(fixLabelRes))
                }
            } else {
                Spacer(Modifier.size(16.dp))
            }
        }
    }
}

// One history entry as a flat card (DV-6.1; the flat register
// since the similarity pass, 2026-12-19): the surface chip at
// the left, the day-and-time caption with the measured duration
// at its right when the surface recorded one, and the text as
// calm reading. The whole card keeps the row's copy tap; the
// delete button and the raw-text expander keep their actions.
// Entries carrying the pre-correction original (piece M7) switch
// the reading between the Final and Original views with the two
// chips under the caption; in the Original the terms the
// dictionary stage replaced stand underlined and tappable into
// the fix sheet, and the raw expander steps aside for them.
@Composable
private fun HistoryEntryCard(
    entry: DictationHistory.Entry,
    caption: String,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onFixPair: (Pair<String, String>) -> Unit,
) {
    var rawShown by rememberSaveable { mutableStateOf(false) }
    var originalShown by rememberSaveable { mutableStateOf(false) }
    AuraGlassSurface(Modifier.fillMaxWidth().padding(bottom = 12.dp), flat = true) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onCopy)
                .padding(16.dp),
        ) {
            EntryGlyphChip(entry.surface)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    val duration = HomeHistoryFormat.durationText(entry.durationMs)
                    if (duration != null) {
                        Text(
                            text = duration,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (entry.hasOriginalText()) {
                    Row(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AuraChip(
                            label = stringResource(R.string.home_history_view_final),
                            selected = !originalShown,
                            onClick = { originalShown = false },
                        )
                        AuraChip(
                            label = stringResource(R.string.home_history_view_original),
                            selected = originalShown,
                            onClick = { originalShown = true },
                        )
                    }
                }
                if (entry.hasFailed()) {
                    Text(
                        text = stringResource(R.string.home_history_failed),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else if (originalShown && entry.hasOriginalText()) {
                    val pairs = remember(entry.substitutions) {
                        DictationHistory.decodeSubstitutions(entry.substitutions)
                    }
                    val linkColor = MaterialTheme.colorScheme.primary
                    val annotated = remember(entry.originalText, pairs, linkColor) {
                        buildOriginalAnnotated(
                            text = entry.originalText ?: "",
                            pairs = pairs,
                            linkColor = linkColor,
                        ) { pairIndex -> onFixPair(pairs[pairIndex]) }
                    }
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                } else {
                    Text(
                        text = entry.text,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (entry.hasRawText() && !entry.hasOriginalText()) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable { rawShown = !rawShown },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(
                                if (rawShown) {
                                    R.string.home_history_hide_raw
                                } else {
                                    R.string.home_history_show_raw
                                }
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                    if (rawShown) {
                        Column(Modifier.padding(start = 8.dp)) {
                            Text(
                                text = stringResource(R.string.home_history_raw_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = entry.rawText ?: "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.home_history_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// The entry chip: a tonal circle keyed to the producing surface —
// the waveform mark on the primary container for the bubble, the
// note glyph on the tertiary container for file transcriptions,
// the microphone on the secondary container for the rest.
@Composable
private fun EntryGlyphChip(surface: String?) {
    val glyph = HomeHistoryFormat.glyphFor(surface)
    val container = when (glyph) {
        HomeEntryGlyph.MARK -> MaterialTheme.colorScheme.primaryContainer
        HomeEntryGlyph.NOTE -> MaterialTheme.colorScheme.tertiaryContainer
        HomeEntryGlyph.MIC -> MaterialTheme.colorScheme.secondaryContainer
    }
    val content = when (glyph) {
        HomeEntryGlyph.MARK -> MaterialTheme.colorScheme.onPrimaryContainer
        HomeEntryGlyph.NOTE -> MaterialTheme.colorScheme.onTertiaryContainer
        HomeEntryGlyph.MIC -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    Box(
        modifier = Modifier.size(44.dp).background(container, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(
                when (glyph) {
                    HomeEntryGlyph.MARK -> R.drawable.ic_aura_mark
                    HomeEntryGlyph.NOTE -> R.drawable.ic_note
                    HomeEntryGlyph.MIC -> R.drawable.ic_mic
                }
            ),
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun NotesCard(onClick: () -> Unit) {
    AuraGlassSurface(flat = true) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.ic_note),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = stringResource(R.string.notes_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
            Text(
                text = stringResource(R.string.home_notes_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
            )
            AuraButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.home_notes_open))
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenLightPreview() {
    AuraTheme(darkTheme = false) {
        HomeScreenPreviewContent()
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeScreenDarkPreview() {
    AuraTheme(darkTheme = true) {
        HomeScreenPreviewContent()
    }
}

@Composable
private fun HomeScreenPreviewContent() {
    val now = System.currentTimeMillis()
    HomeScreen(
        setup = HomeSetupState(modelDone = false, overlayDone = false, accessibilityDone = false),
        pipeline = HomePipelineState(statusRes = R.string.home_pipeline_cleaned, cleaned = true),
        entries = listOf(
            DictationHistory.Entry(
                now - 3_600_000, "Esto es una nota de prueba para ver cómo queda el historial.",
            ),
            DictationHistory.Entry(
                now - 7_200_000,
                "Recuerda que mañana hay que revisar la presentación.",
                null,
                DictationHistory.UNKNOWN_DURATION_MS,
                "recuerda que mañana hay que revisar la presentacion",
            ),
        ),
        historyDayLabel = { "Hoy" },
        onModelStepClick = {},
        onOverlayStepClick = {},
        onAccessibilityStepClick = {},
        onStatsClick = {},
        onStartDictating = {},
        onPipelineFixClick = {},
        onNotesClick = {},
        onCopyEntry = {},
        onDeleteEntry = {},
        onClearHistory = {},
    )
}
