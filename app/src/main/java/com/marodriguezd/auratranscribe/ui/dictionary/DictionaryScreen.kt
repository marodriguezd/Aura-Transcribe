package com.marodriguezd.auratranscribe.ui.dictionary

import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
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
}

// The Dictionary destination in the Wispr schema of the Figma frame:
// the title with the round + button, the pill search and the words
// list with its centred empty state. Below the frame's fold the old
// editor's remaining sections keep their order and behaviour — the
// auto-learn switch, the pending candidates and the terms — and the
// snippets entry the destination always carried closes the screen.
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
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.nav_dictionary),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f),
                )
                FilledIconButton(
                    onClick = { dialog = DictionaryDialog.WordEdit(null) },
                    enabled = state.loaded,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.cw_add_word),
                    )
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.cw_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.cw_auto_learn_enable),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = state.autoLearn,
                    onCheckedChange = onAutoLearnChange,
                    enabled = state.loaded,
                )
            }
            Text(
                text = stringResource(R.string.cw_auto_learn_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
            )
            val statusRes = state.autoLearnStatusRes
            if (statusRes != null) {
                Text(
                    text = stringResource(statusRes),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
                placeholder = { Text(stringResource(R.string.cw_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                enabled = state.loaded,
                shape = RoundedCornerShape(50),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            )
        }
        if (state.candidates.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.cw_candidates_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
                Text(
                    text = stringResource(R.string.cw_candidates_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            itemsIndexed(state.candidates, key = { _, candidate -> "candidate:$candidate" }) {
                _, candidate ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = candidate,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    AuraButton(onClick = { onAcceptCandidate(candidate) }) {
                        Text(stringResource(R.string.cw_add))
                    }
                    AuraTextButton(onClick = { onDiscardCandidate(candidate) }) {
                        Text(stringResource(R.string.cw_candidate_discard))
                    }
                }
            }
        }
        if (state.words.isEmpty()) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 16.dp),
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
                    modifier = Modifier.fillMaxWidth().padding(top = 48.dp, bottom = 16.dp),
                )
            }
        } else {
            itemsIndexed(visibleWords, key = { _, word -> "word:$word" }) { index, word ->
                EntryRow(
                    text = word,
                    learned = word in state.learnedOrigins,
                    editDescription = stringResource(R.string.cw_edit_word),
                    deleteDescription = stringResource(R.string.cw_delete_word),
                    onEdit = { dialog = DictionaryDialog.WordEdit(word) },
                    onDelete = { dialog = DictionaryDialog.WordDelete(word) },
                )
                if (index < visibleWords.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.cw_terms_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 24.dp, bottom = 4.dp),
            )
            Text(
                text = stringResource(R.string.cw_terms_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.terms.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.cw_terms_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp),
                )
            }
        } else {
            itemsIndexed(state.terms, key = { _, term -> "term:$term" }) { index, term ->
                EntryRow(
                    text = term,
                    learned = false,
                    editDescription = stringResource(R.string.cw_edit_word),
                    deleteDescription = stringResource(R.string.cw_delete_word),
                    onEdit = { dialog = DictionaryDialog.TermEdit(term) },
                    onDelete = { dialog = DictionaryDialog.TermDelete(term) },
                )
                if (index < state.terms.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
        item {
            AuraButton(
                onClick = { dialog = DictionaryDialog.TermEdit(null) },
                enabled = state.loaded,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) {
                Text(stringResource(R.string.cw_terms_add))
            }
            AuraButton(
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

@Composable
private fun EntryRow(
    text: String,
    learned: Boolean,
    editDescription: String,
    deleteDescription: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = text, style = MaterialTheme.typography.bodyLarge)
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
    AlertDialog(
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
                OutlinedTextField(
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
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            AuraTextButton(onClick = onConfirm) {
                Text(stringResource(R.string.cw_delete))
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
