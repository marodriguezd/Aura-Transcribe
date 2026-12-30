package com.marodriguezd.auratranscribe.ui.notes

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.NotesStore
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraDialog
import com.marodriguezd.auratranscribe.ui.components.AuraTextField
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** The two dialogs of the screen; the editor carries the note being
 *  edited, or null when writing a new one. */
private sealed interface NotesDialog {
    data class Edit(val existing: NotesStore.Entry?) : NotesDialog
    data class Delete(val note: NotesStore.Entry) : NotesDialog
}

// The Notes screen in the N1 grammar (DV-6.5 · «Lectura primero»): a
// reading room. The close button keeps its corner, the title is the
// screen's own headline in the T3 register with the new-note pill
// beside it, and each note is a wide MonolithFlow reading card —
// its first line as a generous title, the rest as body, the date
// quiet at the foot. The store holds only timestamp and text, so
// the card shows nothing else: no origin, no duration, no invented
// metadata. The state and every action stay in NotesActivity; this
// is rendering only, and the save lambda runs the old dialog's
// exact validation. The old screen had no search and no row
// dividers; the reading room has neither either.
@Composable
fun NotesScreen(
    notes: List<NotesStore.Entry>,
    onBack: () -> Unit,
    onCopyNote: (String) -> Unit,
    onSaveNote: (existing: NotesStore.Entry?, typed: String) -> Unit,
    onDeleteNote: (NotesStore.Entry) -> Unit,
    modifier: Modifier = Modifier,
) {
    var dialog by remember { mutableStateOf<NotesDialog?>(null) }
    val timeFormat = remember {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault())
    }
    Scaffold(
        modifier = modifier,
        // Transparent over the shell's canvas (§3.7: the N0
        // canvas with its zenithal breath shows through, the
        // cohesion with Home the seat asks for — the Models
        // screen's own wiring over AuraAuroraShell).
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        // The close glyph takes the scheme's
                        // onSurface explicitly: left to the
                        // ambient content colour it rendered in a
                        // fixed near-black and vanished on the
                        // dark canvas — reaudit R-02.
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
            ) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.notes_title),
                            style = AuraT3Type.ScreenHeadline,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        AuraButton(
                            onClick = { dialog = NotesDialog.Edit(null) },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.notes_add))
                        }
                    }
                }
                item {
                    Text(
                        text = stringResource(R.string.notes_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 20.dp),
                    )
                }
                if (notes.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.notes_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                                .padding(top = 48.dp, bottom = 16.dp),
                        )
                    }
                } else {
                    items(notes, key = { it.timestampMillis }) { note ->
                        NoteCard(
                            note = note,
                            timeLabel = timeFormat.format(Date(note.timestampMillis)),
                            onCopy = { onCopyNote(note.text) },
                            onEdit = { dialog = NotesDialog.Edit(note) },
                            onDelete = { dialog = NotesDialog.Delete(note) },
                        )
                    }
                }
            }
        }
    }
    when (val current = dialog) {
        is NotesDialog.Edit -> NoteEditDialog(
            existing = current.existing,
            onConfirm = { typed ->
                onSaveNote(current.existing, typed)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        is NotesDialog.Delete -> NoteDeleteDialog(
            onConfirm = {
                onDeleteNote(current.note)
                dialog = null
            },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun NoteCard(
    note: NotesStore.Entry,
    timeLabel: String,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val card = NoteCardPresentation.cardFor(note.text)
    AuraSurface(Modifier.fillMaxWidth().padding(bottom = 16.dp), tier = AuraSurfaceTier.MonolithFlow) {
        Column(
            Modifier.clickable(onClick = onCopy).padding(20.dp)
        ) {
            Text(
                // A card title takes title-medium, the register
                // Mountain's own note cards use — never the
                // display face (VC-3, 2026-12-19).
                text = card.title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (card.body != null) {
                Text(
                    text = card.body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = stringResource(R.string.notes_edit),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = stringResource(R.string.notes_delete),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteEditDialog(
    existing: NotesStore.Entry?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember {
        val initial = existing?.text ?: ""
        mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    }
    AuraDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (existing != null) R.string.notes_edit_title else R.string.notes_add_title
                )
            )
        },
        text = {
            AuraTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.notes_hint)) },
                minLines = 3,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Text,
                    capitalization = KeyboardCapitalization.Sentences,
                ),
            )
        },
        confirmButton = {
            AuraTextButton(onClick = { onConfirm(text.text) }) {
                Text(stringResource(R.string.cw_save))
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
private fun NoteDeleteDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.notes_delete_title)) },
        text = { Text(stringResource(R.string.notes_delete_message)) },
        confirmButton = {
            AuraTextButton(onClick = onConfirm) {
                Text(stringResource(R.string.notes_delete))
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
private fun NotesScreenLightPreview() {
    AuraTheme(darkTheme = false) {
        NotesScreenPreviewContent()
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NotesScreenDarkPreview() {
    AuraTheme(darkTheme = true) {
        NotesScreenPreviewContent()
    }
}

@Composable
private fun NotesScreenPreviewContent() {
    NotesScreen(
        notes = listOf(
            NotesStore.Entry(
                1765962000000L,
                "Lista de la compra\nFruta, verdura y pan de masa madre. " +
                    "Revisar el aceite y el café antes del jueves.",
            ),
            NotesStore.Entry(1765875600000L, "Dictado que acabó en el portapapeles"),
        ),
        onBack = {},
        onCopyNote = {},
        onSaveNote = { _, _ -> },
        onDeleteNote = {},
    )
}
