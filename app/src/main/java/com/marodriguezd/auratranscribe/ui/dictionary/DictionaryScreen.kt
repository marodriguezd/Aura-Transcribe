package com.marodriguezd.auratranscribe.ui.dictionary

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraBarClearance
import com.marodriguezd.auratranscribe.ui.components.AuraBlockDivider
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraDialog
import com.marodriguezd.auratranscribe.ui.components.AuraSecondaryButton
import com.marodriguezd.auratranscribe.ui.components.AuraSwitch
import com.marodriguezd.auratranscribe.ui.components.AuraTextField
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraSpacing
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleChip
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme
import java.util.Locale

/** The dictionary editor as MainActivity renders it: the load state
 *  (the controls stay disabled until the first load lands, as the old
 *  screen's did), the auto-learn switch with its honest status line,
 *  and the three lists — pending candidates, words/pairs and terms.
 *  [candidates] keeps the learner file's order; [words] and [terms]
 *  keep their files' line order. */
data class DictionaryState(
    val loaded: Boolean = false,
    val autoLearn: Boolean = false,
    @StringRes val autoLearnStatusRes: Int? = null,
    val words: List<String> = emptyList(),
    val learnedOrigins: Set<String> = emptySet(),
    val candidates: List<String> = emptyList(),
    val terms: List<String> = emptyList(),
)

/** The four dialogs of the editor; the word/term editors carry the
 *  entry being edited, or null when adding. */
private sealed interface DictionaryDialog {
    data class WordEdit(val existing: String?) : DictionaryDialog
    data class WordDelete(val word: String) : DictionaryDialog
    data class TermEdit(val existing: String?) : DictionaryDialog
    data class TermDelete(val term: String) : DictionaryDialog
    data class CandidateDiscard(val candidate: String) : DictionaryDialog
}

// The Dictionary destination in the C1 grammar of the visual phase
// (DV-6.2): two families, each with its own shape and its own add
// action in its header. TÉRMINOS come first as green-tinted glass
// chips carrying the house glyph — tap one to edit it, its × deletes
// it. CORRECCIONES follow as glass cards in the from → to shape: the
// misheard form muted, an arrow, the intended form plain; the pill
// search sits under that family's header and filters its list, as
// it always did. The pending candidates stay with the corrections
// they would join, and the auto-learn switch keeps its place under
// the subtitle. Nothing here promises the recogniser a bias: both
// families feed the same deterministic final stage they always fed.
// The screen's air is the shared AuraSpacing rhythm (the visual
// correction pass, 2026-12-19): this destination is the app's one
// true wall of text — lead, learning block and two family sections
// stacked on bare canvas — so its paragraphs separate at the M
// step, its lead closes at Xl and its sections open at the Xxl
// chapter break, where before every gap sat at one density.
// The state and every action stay in MainActivity; this is rendering
// only, and the save lambdas run the old dialogs' exact validation.
@Composable
fun DictionaryScreen(
    state: DictionaryState,
    onAutoLearnChange: (Boolean) -> Unit,
    onSaveWord: (existing: String?, typed: String) -> Unit,
    onDeleteWord: (String) -> Unit,
    onSaveTerm: (existing: String?, typed: String) -> Unit,
    onDeleteTerm: (String) -> Unit,
    onAcceptCandidate: (String) -> Unit,
    onDiscardCandidate: (String) -> Unit,
    onSnippetsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var dialog by remember { mutableStateOf<DictionaryDialog?>(null) }
    val visibleWords = remember(state.words, query) { filterWords(state.words, query) }
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = AuraBarClearance),
    ) {
        item {
            Text(
                text = stringResource(R.string.nav_dictionary),
                style = AuraT3Type.ScreenHeadline,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        if (state.candidates.isNotEmpty()) {
            itemsIndexed(state.candidates, key = { _, candidate -> "candidate:$candidate" }) {
                _, candidate ->
                CandidateCard(
                    candidate = candidate,
                    onAccept = { onAcceptCandidate(candidate) },
                    onDiscard = { dialog = DictionaryDialog.CandidateDiscard(candidate) },
                    modifier = Modifier.padding(top = AuraSpacing.M),
                )
            }
        }
        item {
            DictionarySectionHeader(
                titleRes = R.string.cw_terms_title,
                addDescription = stringResource(R.string.cw_terms_add),
                addEnabled = state.loaded,
                onAdd = { dialog = DictionaryDialog.TermEdit(null) },
                modifier = Modifier.padding(top = AuraSpacing.Xxl),
            )
        }
        if (state.terms.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.cw_terms_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                        .padding(top = AuraSpacing.S, bottom = AuraSpacing.S),
                )
            }
        } else {
            item {
                TermsFlow(
                    terms = state.terms,
                    deleteDescription = stringResource(R.string.cw_delete_word),
                    onEdit = { term -> dialog = DictionaryDialog.TermEdit(term) },
                    onDelete = { term -> dialog = DictionaryDialog.TermDelete(term) },
                )
            }
        }
        item {
            DictionarySectionHeader(
                titleRes = R.string.cw_corrections_title,
                addDescription = stringResource(R.string.cw_add_word),
                addEnabled = state.loaded,
                onAdd = { dialog = DictionaryDialog.WordEdit(null) },
                modifier = Modifier.padding(top = AuraSpacing.Xxl),
            )
        }
        item {
            // The corrections search is the kit's field
            // (AuraTextField, wave 3): the recessed well of
            // SS3.3 with its hairline ring, over the same query
            // state and hint as the flat filled field of the
            // similarity pass (2026-12-19) it succeeds. The
            // filter behaviour is the old field's exactly.
            AuraTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth()
                    .padding(top = AuraSpacing.M, bottom = AuraSpacing.S),
                placeholder = { Text(stringResource(R.string.cw_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                enabled = state.loaded,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (state.words.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .padding(top = AuraSpacing.Huge, bottom = AuraSpacing.L),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = stringResource(R.string.cw_empty_title),
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.cw_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        } else if (visibleWords.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.cw_no_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                        .padding(top = AuraSpacing.Huge, bottom = AuraSpacing.L),
                )
            }
        } else {
            itemsIndexed(visibleWords, key = { _, word -> "word:$word" }) { _, word ->
                CorrectionRow(
                    line = word,
                    learned = word in state.learnedOrigins,
                    editDescription = stringResource(R.string.cw_edit_word),
                    deleteDescription = stringResource(R.string.cw_delete_word),
                    onEdit = { dialog = DictionaryDialog.WordEdit(word) },
                    onDelete = { dialog = DictionaryDialog.WordDelete(word) },
                )
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = AuraSpacing.Xxl),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.cw_auto_learn_enable),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.cw_auto_learn_line),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                AuraSwitch(
                    checked = state.autoLearn,
                    onCheckedChange = onAutoLearnChange,
                    enabled = state.loaded,
                )
            }
            val statusRes = state.autoLearnStatusRes
            if (statusRes != null) {
                Text(
                    text = stringResource(statusRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = AuraSpacing.S),
                )
            }
        }
        item {
            AuraSecondaryButton(
                onClick = onSnippetsClick,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Text(stringResource(R.string.snip_card_button))
            }
        }
    }
    when (val current = dialog) {
        is DictionaryDialog.WordEdit -> EntryEditDialog(
            title = stringResource(
                if (current.existing != null) R.string.cw_edit_title else R.string.cw_add_title
            ),
            message = stringResource(R.string.cw_pair_hint),
            hint = stringResource(R.string.cw_word_hint),
            initial = current.existing ?: "",
            confirmLabel = stringResource(
                if (current.existing != null) R.string.cw_save else R.string.cw_add
            ),
            onConfirm = { typed ->
                onSaveWord(current.existing, typed)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is DictionaryDialog.WordDelete -> EntryDeleteDialog(
            title = stringResource(R.string.cw_delete_title),
            message = stringResource(R.string.cw_delete_message, current.word),
            onConfirm = {
                onDeleteWord(current.word)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is DictionaryDialog.TermEdit -> EntryEditDialog(
            title = stringResource(
                if (current.existing != null) {
                    R.string.cw_term_edit_title
                } else {
                    R.string.cw_term_add_title
                }
            ),
            message = null,
            hint = stringResource(R.string.cw_term_hint),
            initial = current.existing ?: "",
            confirmLabel = stringResource(
                if (current.existing != null) R.string.cw_save else R.string.cw_add
            ),
            onConfirm = { typed ->
                onSaveTerm(current.existing, typed)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is DictionaryDialog.CandidateDiscard -> EntryDeleteDialog(
            title = stringResource(R.string.cw_candidate_discard_title),
            message = stringResource(R.string.cw_candidate_discard_message, current.candidate),
            confirmLabel = stringResource(R.string.cw_candidate_discard),
            onConfirm = {
                onDiscardCandidate(current.candidate)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is DictionaryDialog.TermDelete -> EntryDeleteDialog(
            title = stringResource(R.string.cw_term_delete_title),
            message = stringResource(R.string.cw_term_delete_message, current.term),
            onConfirm = {
                onDeleteTerm(current.term)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

/** The old screen's filter, unchanged: a case-insensitive substring
 *  match over the full list, in file order. */
private fun filterWords(words: List<String>, query: String): List<String> {
    val needle = query.trim().lowercase(Locale.ROOT)
    if (needle.isEmpty()) return words
    return words.filter { it.lowercase(Locale.ROOT).contains(needle) }
}

/** One family's header: its name and its own add action, a text
 *  button whose spoken label is the action's own string (add a
 *  term, add a word) while the visible label stays the short
 *  "Add" both families share. */
@Composable
private fun DictionarySectionHeader(
    @StringRes titleRes: Int,
    addDescription: String,
    addEnabled: Boolean,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            // A section header is a small-caps label, not a
            // headline (VC-3, 2026-12-19): the section register
            // carries Mountain's measured form — label scale,
            // primary tint, the platform face.
            text = stringResource(titleRes).uppercase(Locale.ROOT),
            style = AuraT3Type.SectionHeader,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        AuraTextButton(
            onClick = onAdd,
            enabled = addEnabled,
            modifier = Modifier.semantics { contentDescription = addDescription },
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.cw_add),
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** The terms as a wrapping flow of chips, in file order. */
@OptIn(ExperimentalLayoutApi::class)
/** One learned candidate as the screen's filled card (redesign
 *  A, 2026-12-21): the dictionary's most alive element is its one
 *  primaryContainer surface — the selection register spent on
 *  the thing asking for a decision — with the word as its title,
 *  its two actions at hand and a single line of explanation. The
 *  discard keeps its confirmation dialog, as decided. Since
 *  wave 6 (§3.3) the card wears the affirmative hairline at
 *  1 dp, and its «Añadir» button takes the button's contrast
 *  variant: on the dark scheme the card's fill is the button's
 *  own container, so the variant steps it to the confirmation
 *  well with the mark-green ring instead of melting in. */
@Composable
private fun CandidateCard(
    candidate: String,
    onAccept: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dark = LocalAuraDarkTheme.current
    AuraSurface(
        modifier = modifier.fillMaxWidth(),
        tier = AuraSurfaceTier.MonolithFlow,
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        borderBrush = Brush.verticalGradient(
            if (dark) {
                AuraDesignTokens.Affirmative.Border
            } else {
                AuraDesignTokens.Affirmative.BorderLight
            }
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.cw_candidates_title)
                    .uppercase(Locale.ROOT),
                style = AuraT3Type.SectionHeader,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = candidate,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                AuraButton(onClick = onAccept, contrastVariant = true) {
                    Text(stringResource(R.string.cw_add))
                }
                AuraTextButton(onClick = onDiscard) {
                    Text(
                        stringResource(R.string.cw_candidate_discard),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(
                text = stringResource(R.string.cw_candidate_card_line),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun TermsFlow(
    terms: List<String>,
    deleteDescription: String,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        terms.forEach { term ->
            TermChip(
                term = term,
                deleteDescription = deleteDescription,
                onEdit = { onEdit(term) },
                onDelete = { onDelete(term) },
            )
        }
    }
}

/** One term: a squircle chip carrying the house glyph. The body
 *  (glyph and word) is the edit action; the × at the end deletes,
 *  behind the same confirm dialog the rows used. The outline is
 *  the house squircle since the visual correction pass
 *  (2026-12-19) — the chip is a clickable, and clickables are not
 *  capsules in this house. The register is the QUIET step since
 *  redesign A (2026-12-21): the maintainer's A choice spends the
 *  screen's one filled register on the candidate card, so the
 *  terms — content, not a decision — sit on surfaceContainer in
 *  the plain on-surface tone. This supersedes the D1 tonal
 *  register (2026-12-20) for this screen. Wave 6 (§3.3) fixes
 *  the chip's own edge and glyph: the hairline is the scheme's
 *  outlineVariant, read solid, and the house mark rides in
 *  primary — the word itself keeps the plain tone.
 */
@Composable
private fun TermChip(
    term: String,
    deleteDescription: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    AuraSurface(
        shape = AuraSquircleChip,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        borderBrush = SolidColor(MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .clickable(role = Role.Button, onClick = onEdit)
                    .padding(start = 14.dp, end = 2.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_aura_mark),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = term,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = deleteDescription,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** One correction as a row (redesign A, 2026-12-21): the pair
 *  reading is the card's exactly — its misheard form muted, the
 *  arrow, its intended form plain; a line that is not a pair
 *  shows as it is, with no arrow invented for it. The learned
 *  caption rides under the line, and edit/delete keep their
 *  visible buttons at the end — the same dialogs behind them as
 *  the cards had. The card surface goes: the words are a list,
 *  and the kit's block hairline closes each row. */
@Composable
private fun CorrectionRow(
    line: String,
    learned: Boolean,
    editDescription: String,
    deleteDescription: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth()
                .padding(start = 4.dp, top = 10.dp, bottom = 10.dp, end = 0.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                when (val card = DictionaryWordPresentation.cardFor(line)) {
                    is DictionaryWordCard.Pair -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = card.wrong,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp).size(20.dp),
                        )
                        Text(
                            text = card.right,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    is DictionaryWordCard.Single -> Text(
                        text = card.text,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
                if (learned) {
                    Text(
                        text = stringResource(R.string.cw_origin_learned),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = editDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = deleteDescription,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        AuraBlockDivider()
    }
}

@Composable
private fun EntryEditDialog(
    title: String,
    message: String?,
    hint: String,
    initial: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (message != null) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                }
                AuraTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(hint) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        autoCorrectEnabled = false,
                    ),
                )
            }
        },
        confirmButton = {
            AuraTextButton(onClick = { onConfirm(text) }) { Text(confirmLabel) }
        },
        dismissButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Composable
private fun EntryDeleteDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmLabel: String? = null,
) {
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            AuraTextButton(onClick = onConfirm) {
                Text(confirmLabel ?: stringResource(R.string.cw_delete))
            }
        },
        dismissButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun DictionaryScreenLightPreview() {
    AuraTheme(darkTheme = false) {
        DictionaryScreenPreviewContent()
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun DictionaryScreenDarkPreview() {
    AuraTheme(darkTheme = true) {
        DictionaryScreenPreviewContent()
    }
}

@Composable
private fun DictionaryScreenPreviewContent() {
    DictionaryScreen(
        state = DictionaryState(
            loaded = true,
            autoLearn = true,
            autoLearnStatusRes = R.string.cw_auto_learn_status_active,
            words = listOf("madriz => Madrid", "Korda"),
            learnedOrigins = setOf("Korda"),
            candidates = listOf("madrí => Madrid"),
            terms = listOf("Verdigrís", "Astel"),
        ),
        onAutoLearnChange = {},
        onSaveWord = { _, _ -> },
        onDeleteWord = {},
        onSaveTerm = { _, _ -> },
        onDeleteTerm = {},
        onAcceptCandidate = {},
        onDiscardCandidate = {},
        onSnippetsClick = {},
    )
}
