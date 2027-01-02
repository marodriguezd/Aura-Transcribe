package com.marodriguezd.auratranscribe.ui.home

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.DictationHistory
import com.marodriguezd.auratranscribe.DictionaryPairs
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.SubtitleSessionStore
import com.marodriguezd.auratranscribe.ui.components.AuraBarClearance
import com.marodriguezd.auratranscribe.ui.components.AuraBlockDivider
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraChip
import com.marodriguezd.auratranscribe.ui.components.AuraDestructiveButton
import com.marodriguezd.auratranscribe.ui.theme.AuraAcousticChamber
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.components.AuraDialog
import com.marodriguezd.auratranscribe.ui.components.AuraSwitch
import com.marodriguezd.auratranscribe.ui.components.AuraTextField
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleBadge
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChip
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChipWell
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleHero
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleHeroWell
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.ErrorTextDark
import com.marodriguezd.auratranscribe.ui.theme.ErrorTextLight
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme
import com.marodriguezd.auratranscribe.ui.theme.SecondaryContainerDark
import com.marodriguezd.auratranscribe.ui.theme.SecondaryContainerLight
import com.marodriguezd.auratranscribe.ui.theme.SecondaryDark
import com.marodriguezd.auratranscribe.ui.theme.SecondaryLight
import com.marodriguezd.auratranscribe.ui.theme.StatusPillSurfaceDark
import com.marodriguezd.auratranscribe.ui.theme.StatusPillSurfaceLight
import com.marodriguezd.auratranscribe.ui.theme.TertiaryContainerDark
import com.marodriguezd.auratranscribe.ui.theme.TertiaryContainerLight
import com.marodriguezd.auratranscribe.ui.theme.TertiaryDark
import com.marodriguezd.auratranscribe.ui.theme.TertiaryLight
import java.text.NumberFormat
import java.util.Date
import java.util.Locale

// The Home destination in the shape of the approved visual
// reference (the AntiGravity spike previews, approved by the
// maintainer 2026-12-24), re-seated on the Verdigrís Acústico
// language in wave 4 (§3.2): the name with its tagline and the
// local badge on the status-pill surface, the dictation hero
// whose centre tile is the acoustic chamber, the model band,
// the two quick cards — the bubble's carrying its Ruta B
// mini-bubble — and the history below. The status zone keeps
// its presentation model: a problem still grows the amber card
// (HomeStatusPresentation.kt). The state and every action stay
// in MainActivity; this is rendering only.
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
    onModelsClick: () -> Unit,
    onPipelineFixClick: () -> Unit,
    onNotesClick: () -> Unit,
    onDictateClick: () -> Unit,
    bubbleEnabled: Boolean,
    onBubbleToggle: (Boolean) -> Unit,
    onCopyEntry: (DictationHistory.Entry) -> Unit,
    onDeleteEntry: (DictationHistory.Entry) -> Unit,
    onClearHistory: () -> Unit,
    // The stored subtitle sessions behind the history's subtitle
    // entries, by entry timestamp (piece 4, S6): an entry present
    // here expands to its full text and offers the .srt export; an
    // entry absent here behaves as a plain dictation.
    subtitleSessions: Map<Long, SubtitleSessionStore.Session> = emptyMap(),
    onExportSubtitleSession: (DictationHistory.Entry) -> Unit = {},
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
        item { HomeHeader() }
        if (setup.complete) {
            item { DictationHero(pipeline, onDictateClick) }
        }
        statusBlocks.forEach { block ->
            item {
                when (block) {
                    HomeStatusBlock.SETUP_CARD -> SetupCard(
                        setup, onModelStepClick, onOverlayStepClick, onAccessibilityStepClick
                    )
                    HomeStatusBlock.PIPELINE_CARD -> PipelineCard(pipeline, onPipelineFixClick)
                    HomeStatusBlock.STATUS_LINE -> StatusBand(
                        pipeline, entries, onModelsClick, onStatsClick
                    )
                }
            }
        }
        if (setup.complete) {
            item {
                QuickCards(
                    bubbleEnabled = bubbleEnabled,
                    onBubbleToggle = onBubbleToggle,
                    latest = entries.firstOrNull(),
                    onCopyLatest = onCopyEntry,
                )
            }
        }
        item { NotesRow(onNotesClick) }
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
            // The search field is the kit's field (AuraTextField,
            // wave 3): the recessed well of SS3.2 with its
            // hairline ring, over the same query state and hint
            // as the flat filled field of the similarity pass
            // (2026-12-19) it succeeds. The search behaviour is
            // the old field's exactly.
            AuraTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                placeholder = { Text(stringResource(R.string.home_history_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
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
            // The reference's day groups (2026-12-24): the day
            // label heads its entries as a section header instead
            // of riding every card's caption. groupBy keeps the
            // list's own order — newest first, as the history
            // hands it over.
            val dayGroups = visible.groupBy { historyDayLabel(it.timestampMillis) }
            dayGroups.forEach { (dayLabel, dayEntries) ->
                item(key = "day:$dayLabel") {
                    Text(
                        text = dayLabel.uppercase(Locale.ROOT),
                        style = AuraT3Type.SectionHeader,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
                    )
                }
                itemsIndexed(
                    dayEntries,
                    key = { index, entry -> "${entry.timestampMillis}:$index" },
                ) { _, entry ->
                    val time = remember(entry.timestampMillis) {
                        DateFormat.getTimeFormat(context).format(Date(entry.timestampMillis))
                    }
                    HistoryEntryCard(
                        entry = entry,
                        caption = time,
                        session = if (entry.surface == DictationHistory.SURFACE_SUBTITLES) {
                            subtitleSessions[entry.timestampMillis]
                        } else {
                            null
                        },
                        onCopy = { onCopyEntry(entry) },
                        onDelete = { pendingDelete = entry },
                        onFixPair = { pair -> pendingFix = entry to pair },
                        onExportSession = { onExportSubtitleSession(entry) },
                    )
                }
            }
            item { Spacer(Modifier.size(4.dp)) }
        }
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
// house's dialog (the opaque AuraDialog of wave 3) with the
// destructive verb as its confirm action — in the destructive
// register since wave 4 (§3.2: the filled button on
// errorContainer with onErrorContainer content, the kit's
// AuraDestructiveButton) — and Cancel as its way out.
// Dismissing it, by the button, the scrim or the back key,
// deletes nothing: the delete itself sits only in the confirm
// action the caller hands in.
@Composable
private fun HistoryDeleteConfirmationDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Text(body)
        },
        confirmButton = {
            AuraDestructiveButton(onClick = onConfirm) {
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
// kit dialog as the delete confirmations, carrying the heard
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
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_history_fix_title)) },
        text = {
            Column {
                Text(
                    text = heard,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                AuraTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    singleLine = true,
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
// state signal and keeps its full voice. Since wave 4 the card
// also wears its own hairline (§3.2): the amber gradient of
// §2.2 at 1 dp, passed as the surface's border override — the
// one seat the design rings in its state colour instead of the
// tier's neutral line. A problem is a state, and this is how a
// state looks on Home.
@Composable
private fun AmberCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dark = LocalAuraDarkTheme.current
    val amber = AuraDesignTokens.Amber
    AuraSurface(
        modifier = modifier,
        tier = AuraSurfaceTier.MonolithFlow,
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        borderBrush = Brush.verticalGradient(
            if (dark) amber.BorderDark else amber.BorderLight
        ),
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onSurface
        ) {
            content()
        }
    }
}

// The screen's head (the approved reference, 2026-12-24): the
// name in the headline register, the tagline under it, and the
// local badge at the row's end — the one promise the app makes
// before anything else on the screen.
@Composable
private fun HomeHeader() {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.home_headline),
                style = AuraT3Type.ScreenHeadline,
            )
            Text(
                text = stringResource(R.string.home_tagline),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        // The local badge (§3.2): the status-pill surface on
        // the badge squircle, its icon and text in secondary —
        // the capsule of the similarity pass is retired with
        // the rest of the screen's circular outlines.
        val dark = LocalAuraDarkTheme.current
        Row(
            modifier = Modifier
                .background(
                    if (dark) StatusPillSurfaceDark else StatusPillSurfaceLight,
                    AuraSquircleBadge,
                )
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.VerifiedUser,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = stringResource(R.string.home_local_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

// The dictation hero of the approved reference (2026-12-24),
// shown in the ready state: one elevated monolith carrying the
// cleanup capsule when the pipeline cleans, the wave mark in
// the acoustic chamber — Home is listening seat #2, so its
// centre tile is the chamber of §3.2 (116×116 dp, the mark at
// 56 dp in the mark green on the well) — and the call to
// dictate in the headline face. Tap and long press both take
// the same door — the activity's dictation surface — so the
// hint's two gestures never promise different outcomes.
@Composable
private fun DictationHero(pipeline: HomePipelineState, onDictateClick: () -> Unit) {
    AuraSurface(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onDictateClick,
                    onLongClick = onDictateClick,
                )
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (pipeline.cleaned) {
                Row(
                    modifier = Modifier
                        .background(
                            MaterialTheme.colorScheme.secondaryContainer,
                            AuraSquircleBadge,
                        )
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                    Text(
                        text = stringResource(R.string.home_hero_capsule_clean),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Spacer(Modifier.size(28.dp))
            }
            AuraAcousticChamber(
                modifier = Modifier.size(116.dp),
                wellInset = 8.dp,
                outerShape = AuraSquircleHero,
                wellShape = AuraSquircleHeroWell,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_aura_mark),
                    contentDescription = null,
                    tint = AuraDesignTokens.Acoustic.MarkAndWave,
                    modifier = Modifier
                        .size(56.dp)
                        .align(Alignment.Center),
                )
            }
            Text(
                text = stringResource(R.string.home_dictate_cta),
                style = AuraT3Type.ScreenHeadline,
                modifier = Modifier.padding(top = 24.dp),
            )
            Text(
                text = stringResource(R.string.home_dictate_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

// The ready state's band (the approved reference, 2026-12-24):
// when setup is complete and the pipeline has nothing to fix,
// the status zone is ONE elevated monolith band carrying the
// active model — its name with the ready dot — over the state
// sentence, and the lifetime stats as its quiet third line. The
// band itself opens Models (the destination the three-click
// audit found too far away); the stats line keeps its own tap
// and its own description, so Insights stays one tap from Home
// exactly as the old stats row left it. The amber cards above
// keep the problem states: the tertiary is the attention
// register, never decoration.
@Composable
private fun StatusBand(
    pipeline: HomePipelineState,
    entries: List<DictationHistory.Entry>,
    onModelsClick: () -> Unit,
    onStatsClick: () -> Unit,
) {
    val statusRes = pipeline.statusRes ?: return
    val words = remember(entries) {
        NumberFormat.getIntegerInstance().format(DictationHistory.totalWords(entries))
    }
    val statsDescription = stringResource(R.string.home_stats_open_insights)
    AuraSurface(
        Modifier.fillMaxWidth().padding(bottom = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onModelsClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        AuraSquircleChip,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_model),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(26.dp),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = pipeline.modelName ?: stringResource(statusRes),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Box(
                        Modifier
                            .padding(start = 8.dp)
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    )
                }
                if (pipeline.modelName != null) {
                    Text(
                        text = stringResource(statusRes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    text = stringResource(
                        R.string.home_band_stats, words, entries.size
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .clickable(onClick = onStatsClick)
                        .semantics { contentDescription = statsDescription }
                        .padding(top = 2.dp),
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// The two quick cards of the approved reference (2026-12-24),
// under the band in the ready state: the floating bubble with
// its own switch — the same change flow the Settings switch
// runs, handed in by the activity — and the last dictation,
// whose tap is the entry card's own copy. With no dictation
// yet the bubble card takes the row alone. The pair shares one
// height (§2.5, re-audit R-13): the row takes the taller card's
// height and both cards fill it, so the twin seats never step.
// The bubble card's
// tile is the Ruta B mini-bubble since wave 4 (§3.2): the
// chamber at 40×40 dp with its 33×33 well and the mark at
// 18 dp, speaking the floating bubble's own language in
// miniature.
@Composable
private fun QuickCards(
    bubbleEnabled: Boolean,
    onBubbleToggle: (Boolean) -> Unit,
    latest: DictationHistory.Entry?,
    onCopyLatest: (DictationHistory.Entry) -> Unit,
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AuraSurface(Modifier.weight(1f).fillMaxHeight()) {
            Column(Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AuraAcousticChamber(
                        modifier = Modifier.size(40.dp),
                        wellInset = 3.5.dp,
                        outerShape = AuraSquircleChip,
                        wellShape = AuraSquircleChipWell,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_aura_mark),
                            contentDescription = null,
                            tint = AuraDesignTokens.Acoustic.MarkAndWave,
                            modifier = Modifier
                                .size(18.dp)
                                .align(Alignment.Center),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    AuraSwitch(checked = bubbleEnabled, onCheckedChange = onBubbleToggle)
                }
                Text(
                    text = stringResource(R.string.home_bubble_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Text(
                    text = stringResource(
                        if (bubbleEnabled) {
                            R.string.home_bubble_card_on
                        } else {
                            R.string.home_bubble_card_off
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (bubbleEnabled) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (latest != null) {
            val time = remember(latest.timestampMillis) {
                DateFormat.getTimeFormat(context).format(Date(latest.timestampMillis))
            }
            AuraSurface(Modifier.weight(1f).fillMaxHeight()) {
                Column(
                    Modifier
                        .clickable { onCopyLatest(latest) }
                        .padding(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            // The card's title names the entry's
                            // origin (Neon audit D-8): a finished
                            // subtitle session is the last session,
                            // not a dictation; every other origin
                            // keeps the dictation's title.
                            text = stringResource(
                                if (latest.surface == DictationHistory.SURFACE_SUBTITLES) {
                                    R.string.home_last_session
                                } else {
                                    R.string.home_last_dictation
                                }
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = time,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = latest.text,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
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
                .background(
                    MaterialTheme.colorScheme.primaryContainer,
                    AuraSquircleBadge,
                ),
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

// One history entry as an elevated monolith card (DV-6.1; the
// flat register of the similarity pass, 2026-12-19, until the
// approved visual reference, 2026-12-24, redrew the history
// cards as the family's raised step, which wave 4 confirms as
// MonolithElevated): the surface chip at the left, the time in
// the title register with the measured duration beside it when
// the surface recorded one — the day now heads the group above
// the card — and the text as calm reading. The
// whole card keeps the row's copy tap; the delete button and
// the raw-text expander keep their actions. Entries carrying
// the pre-correction original (piece M7) switch the reading
// between the Final and Original views with the two chips under
// the caption — the reference's IA tag's richer form; in the
// Original the terms the dictionary stage replaced stand
// underlined and tappable into the fix sheet, and the raw
// expander steps aside for them. A subtitle session's entry
// (piece 4, S6) whose sidecar is on disk expands instead to the
// session's complete text, read from the sidecar, and offers
// the session's .srt export; without the sidecar it is a plain
// card, like any other entry.
@Composable
private fun HistoryEntryCard(
    entry: DictationHistory.Entry,
    caption: String,
    session: SubtitleSessionStore.Session?,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
    onFixPair: (Pair<String, String>) -> Unit,
    onExportSession: () -> Unit,
) {
    var rawShown by rememberSaveable { mutableStateOf(false) }
    var originalShown by rememberSaveable { mutableStateOf(false) }
    var sessionShown by rememberSaveable { mutableStateOf(false) }
    AuraSurface(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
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
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val duration = HomeHistoryFormat.durationText(entry.durationMs)
                    if (duration != null) {
                        Text(
                            text = "·",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                        Text(
                            text = duration,
                            style = MaterialTheme.typography.bodyMedium,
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
                        color = if (LocalAuraDarkTheme.current) {
                            ErrorTextDark
                        } else {
                            ErrorTextLight
                        },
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
                        text = if (sessionShown && session != null) {
                            session.text
                        } else {
                            entry.text
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = if (sessionShown && session != null) {
                            Int.MAX_VALUE
                        } else {
                            3
                        },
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
                if (session != null) {
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable { sessionShown = !sessionShown },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            // The glyph follows the state (Neon
                            // audit D-4): up to fold while the
                            // session stands expanded, down to
                            // unfold while it stands folded.
                            imageVector = if (sessionShown) {
                                Icons.Filled.KeyboardArrowUp
                            } else {
                                Icons.Filled.KeyboardArrowDown
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(
                                if (sessionShown) {
                                    R.string.home_history_hide_session
                                } else {
                                    R.string.home_history_show_session
                                }
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(onClick = onExportSession),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.home_history_export_subtitles),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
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

// The entry chip: a tonal squircle keyed to the producing
// surface (the exact superellipse since the approved reference,
// 2026-12-24; a circle before), wearing the literal pairs §3.2
// fixes for the seat — the container step with the family's own
// ink over it, not the scheme's on-container roles: the
// waveform mark on the deep affirmative for the bubble, the
// note glyph on the amber container for file transcriptions,
// the microphone on the mint container for the rest, and the
// subtitles glyph on that same mint pair for a finished
// live-subtitle session (Neon audit D-8: the microphone is the
// dictation's own mark, §3.2, and a session is not a dictation).
@Composable
private fun EntryGlyphChip(surface: String?) {
    val glyph = HomeHistoryFormat.glyphFor(surface)
    val dark = LocalAuraDarkTheme.current
    val container = when (glyph) {
        HomeEntryGlyph.MARK -> AuraDesignTokens.Affirmative.Container
        HomeEntryGlyph.NOTE -> if (dark) TertiaryContainerDark else TertiaryContainerLight
        HomeEntryGlyph.MIC -> if (dark) SecondaryContainerDark else SecondaryContainerLight
        HomeEntryGlyph.SUBTITLES -> if (dark) SecondaryContainerDark else SecondaryContainerLight
    }
    val content = when (glyph) {
        HomeEntryGlyph.MARK -> AuraDesignTokens.Affirmative.ContentDark
        HomeEntryGlyph.NOTE -> if (dark) TertiaryDark else TertiaryLight
        HomeEntryGlyph.MIC -> if (dark) SecondaryDark else SecondaryLight
        HomeEntryGlyph.SUBTITLES -> if (dark) SecondaryDark else SecondaryLight
    }
    Box(
        modifier = Modifier.size(44.dp).background(container, AuraSquircleChip),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(
                when (glyph) {
                    HomeEntryGlyph.MARK -> R.drawable.ic_aura_mark
                    HomeEntryGlyph.NOTE -> R.drawable.ic_note
                    HomeEntryGlyph.MIC -> R.drawable.ic_mic
                    HomeEntryGlyph.SUBTITLES -> R.drawable.ic_subtitles
                }
            ),
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun NotesRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_note),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = stringResource(R.string.notes_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        )
        Text(
            text = stringResource(R.string.home_notes_open),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Icon(
            imageVector = Icons.Filled.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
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
        onModelsClick = {},
        onPipelineFixClick = {},
        onNotesClick = {},
        onDictateClick = {},
        bubbleEnabled = true,
        onBubbleToggle = {},
        onCopyEntry = {},
        onDeleteEntry = {},
        onClearHistory = {},
    )
}
