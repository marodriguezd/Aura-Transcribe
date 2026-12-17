package com.marodriguezd.auratranscribe.ui.models

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraCard
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme

/** One installed-model row: the file name, its formatted size, the
 *  surface/device badge line (null when the model carries no badge)
 *  and whether it is the engine's active model. */
data class ModelRowState(
    val fileName: String,
    val sizeLabel: String,
    val badgeLine: String?,
    val active: Boolean,
)

/** One row of the downloads dialog: display name, size label, the
 *  description and the per-language grade line (null when hidden). */
data class LinkRowState(
    val name: String,
    val sizeLabel: String,
    val desc: String,
    val gradeLine: String?,
)

/** One real pack row of the recommendations dialog. */
data class PackRowState(
    val title: String,
    val sizeLabel: String,
    val desc: String,
    val statusLine: String,
)

/** One loose-model pick row of the recommendations dialog. */
data class PickRowState(
    val name: String,
    val sizeLabel: String,
    val desc: String,
    val gradeLine: String?,
)

/** The two row groups of the recommendations dialog. */
data class RecommendationsRows(
    val packs: List<PackRowState>,
    val picks: List<PickRowState>,
)

/** Everything the Models screen renders, already resolved by the
 *  activity: the engine status line, the installed rows, the active
 *  pack line, both progress areas, the local-LLM summary and every
 *  control's labels and selection. The cloud form's three field
 *  values travel as their own parameters — they change per keystroke
 *  and the activity stages them exactly as the old fields did. */
data class ModelsState(
    val statusText: String = "",
    val models: List<ModelRowState> = emptyList(),
    val activePackLine: String? = null,
    val importVisible: Boolean = false,
    val importIndeterminate: Boolean = true,
    val importPercent: Int = 0,
    val importText: String = "",
    val importEnabled: Boolean = true,
    val downloadVisible: Boolean = false,
    val downloadIndeterminate: Boolean = true,
    val downloadPercent: Int = 0,
    val downloadText: String = "",
    val llmSummary: String = "",
    val llmManageEnabled: Boolean = true,
    val translateChecked: Boolean = false,
    val languageLabels: List<String> = emptyList(),
    val languageIndex: Int = 0,
    val latencyLabels: List<String> = emptyList(),
    val latencyIndex: Int = 0,
    val threadsLabels: List<String> = emptyList(),
    val threadsIndex: Int = 0,
    val cloudEngineIndex: Int = 0,
    val cloudAreaVisible: Boolean = false,
    val cloudProviderLabels: List<String> = emptyList(),
    val cloudProviderIndex: Int = 0,
    val cloudUrlVisible: Boolean = false,
    val cloudKeyError: String? = null,
)

private enum class ModelsPicker { LANGUAGE, LATENCY, THREADS, CLOUD_ENGINE, CLOUD_PROVIDER }

// The Models screen in the house's Compose language: the toolbar, then
// the old ScrollView's sections in their old order — the local models
// card, the companion-LLM card, the cloud-ASR card under its section
// heading, and the engine card (language + translate, then advanced).
// The state and every action stay in ModelsActivity; this is rendering
// only, and the lambdas run the old controls' exact writes and flows.
// The concept frame for this surface (ia-paquetes) draws the pack
// presentation — segmented engine choice, piece rows with sizes, the
// big download button — which lives in the recommendations dialog and
// the engine-choice dialog below, in the same language.
@Composable
fun ModelsScreen(
    state: ModelsState,
    cloudUrl: String,
    cloudModel: String,
    cloudKey: String,
    links: List<LinkRowState>?,
    recommendations: RecommendationsRows?,
    engineOptions: List<String>?,
    deleteTarget: String?,
    importBadVisible: Boolean,
    unverifiedPackTitle: String?,
    onBack: () -> Unit,
    onModelSelect: (String) -> Unit,
    onModelDelete: (String) -> Unit,
    onDeleteConfirm: () -> Unit,
    onDeleteDismiss: () -> Unit,
    onDownloadCancel: () -> Unit,
    onRecommendationsClick: () -> Unit,
    onPackClick: (Int) -> Unit,
    onPickClick: (Int) -> Unit,
    onRecommendationsDismiss: () -> Unit,
    onImportClick: () -> Unit,
    onImportBadDismiss: () -> Unit,
    onLinksClick: () -> Unit,
    onLinkClick: (Int) -> Unit,
    onLinksDismiss: () -> Unit,
    onEngineOptionClick: (Int) -> Unit,
    onEngineOptionsDismiss: () -> Unit,
    onUnverifiedConfirm: () -> Unit,
    onUnverifiedDismiss: () -> Unit,
    onManageLlmClick: () -> Unit,
    onLanguageSelect: (Int) -> Unit,
    onTranslateChange: (Boolean) -> Unit,
    onLatencySelect: (Int) -> Unit,
    onThreadsSelect: (Int) -> Unit,
    onCloudEngineSelect: (Int) -> Unit,
    onCloudProviderSelect: (Int) -> Unit,
    onCloudUrlChange: (String) -> Unit,
    onCloudModelChange: (String) -> Unit,
    onCloudKeyChange: (String) -> Unit,
    onCloudSaveClick: () -> Unit,
    onCloudOpenFileClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var picker by remember { mutableStateOf<ModelsPicker?>(null) }
    var keyVisible by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.models_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = null)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            item { SectionHeading(R.string.models_section_local, top = 8.dp) }
            item {
                AuraCard(Modifier.padding(bottom = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_active_section),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        state.models.forEach { row ->
                            ModelRow(
                                row = row,
                                onSelect = { onModelSelect(row.fileName) },
                                onDelete = { onModelDelete(row.fileName) },
                            )
                        }
                        Text(
                            text = state.statusText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp),
                        )
                        if (state.activePackLine != null) {
                            Text(
                                text = state.activePackLine,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                        if (state.importVisible) {
                            Text(
                                text = state.importText,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (state.importIndeterminate) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = { state.importPercent / 100f },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                )
                            }
                        }
                        if (state.downloadVisible) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = state.downloadText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f),
                                )
                                AuraTextButton(onClick = onDownloadCancel) {
                                    Text(stringResource(R.string.model_download_cancel))
                                }
                            }
                            if (state.downloadIndeterminate) {
                                LinearProgressIndicator(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                )
                            } else {
                                LinearProgressIndicator(
                                    progress = { state.downloadPercent / 100f },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                )
                            }
                        }
                        AuraButton(
                            onClick = onRecommendationsClick,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        ) {
                            Text(stringResource(R.string.models_recommendations))
                        }
                        OutlinedButton(
                            onClick = onImportClick,
                            enabled = state.importEnabled,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            shape = CircleShape,
                        ) {
                            Text(stringResource(R.string.models_import))
                        }
                        Text(
                            text = stringResource(R.string.models_import_unverified_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        AuraTextButton(
                            onClick = onLinksClick,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.models_links))
                        }
                    }
                }
            }
            item {
                AuraCard(Modifier.padding(bottom = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_llm_section),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_llm_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = state.llmSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        AuraButton(
                            onClick = onManageLlmClick,
                            enabled = state.llmManageEnabled,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(stringResource(R.string.pp_local_model_manage))
                        }
                    }
                }
            }
            item { SectionHeading(R.string.models_section_api, top = 0.dp) }
            item {
                AuraCard(Modifier.padding(bottom = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_cloud_asr_section),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_cloud_asr_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_cloud_asr_disclosure),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        PickerRow(
                            label = null,
                            value = stringResource(
                                if (state.cloudEngineIndex == 1) {
                                    R.string.models_cloud_asr_engine_cloud
                                } else {
                                    R.string.models_cloud_asr_engine_local
                                }
                            ),
                            onClick = { picker = ModelsPicker.CLOUD_ENGINE },
                        )
                        if (state.cloudAreaVisible) {
                            PickerRow(
                                label = stringResource(R.string.pp_provider),
                                value = state.cloudProviderLabels.getOrNull(
                                    state.cloudProviderIndex
                                ) ?: "",
                                onClick = { picker = ModelsPicker.CLOUD_PROVIDER },
                                modifier = Modifier.padding(top = 12.dp),
                            )
                            if (state.cloudUrlVisible) {
                                OutlinedTextField(
                                    value = cloudUrl,
                                    onValueChange = onCloudUrlChange,
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                    label = { Text(stringResource(R.string.pp_api_url)) },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                    ),
                                    singleLine = true,
                                )
                            }
                            OutlinedTextField(
                                value = cloudModel,
                                onValueChange = onCloudModelChange,
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                label = { Text(stringResource(R.string.models_cloud_asr_model)) },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Text,
                                ),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = cloudKey,
                                onValueChange = onCloudKeyChange,
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                label = { Text(stringResource(R.string.pp_api_key)) },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Password,
                                ),
                                singleLine = true,
                                visualTransformation = if (keyVisible) {
                                    VisualTransformation.None
                                } else {
                                    PasswordVisualTransformation()
                                },
                                trailingIcon = {
                                    IconButton(onClick = { keyVisible = !keyVisible }) {
                                        Icon(
                                            imageVector = if (keyVisible) {
                                                Icons.Filled.VisibilityOff
                                            } else {
                                                Icons.Filled.Visibility
                                            },
                                            contentDescription = null,
                                        )
                                    }
                                },
                                isError = state.cloudKeyError != null,
                                supportingText = state.cloudKeyError?.let { error ->
                                    { Text(error, color = MaterialTheme.colorScheme.error) }
                                },
                            )
                            AuraButton(
                                onClick = onCloudSaveClick,
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                            ) {
                                Text(stringResource(R.string.models_cloud_asr_save))
                            }
                        }
                        AuraButton(
                            onClick = onCloudOpenFileClick,
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        ) {
                            Text(stringResource(R.string.models_cloud_asr_open_file))
                        }
                    }
                }
            }
            item { SectionHeading(R.string.models_section_engine, top = 0.dp) }
            item {
                AuraCard(Modifier.padding(bottom = 16.dp)) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_language_section),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_language_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        PickerRow(
                            label = null,
                            value = state.languageLabels.getOrNull(state.languageIndex) ?: "",
                            onClick = { picker = ModelsPicker.LANGUAGE },
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.models_translate),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                Text(
                                    text = stringResource(R.string.models_translate_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = state.translateChecked,
                                onCheckedChange = onTranslateChange,
                            )
                        }
                    }
                }
            }
            item {
                AuraCard {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_advanced_section),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_stream_latency_section),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_stream_latency_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        PickerRow(
                            label = null,
                            value = state.latencyLabels.getOrNull(state.latencyIndex) ?: "",
                            onClick = { picker = ModelsPicker.LATENCY },
                        )
                        Text(
                            text = stringResource(R.string.models_threads_section),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_threads_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        PickerRow(
                            label = null,
                            value = state.threadsLabels.getOrNull(state.threadsIndex) ?: "",
                            onClick = { picker = ModelsPicker.THREADS },
                        )
                        Text(
                            text = stringResource(R.string.models_backend_section),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_backend_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_backend_cpu),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        }
    }
    when (picker) {
        ModelsPicker.LANGUAGE -> PickerDialog(
            titleRes = R.string.models_language_section,
            options = state.languageLabels,
            selectedIndex = state.languageIndex,
            onSelect = { index ->
                picker = null
                onLanguageSelect(index)
            },
            onDismiss = { picker = null },
        )
        ModelsPicker.LATENCY -> PickerDialog(
            titleRes = R.string.models_stream_latency_section,
            options = state.latencyLabels,
            selectedIndex = state.latencyIndex,
            onSelect = { index ->
                picker = null
                onLatencySelect(index)
            },
            onDismiss = { picker = null },
        )
        ModelsPicker.THREADS -> PickerDialog(
            titleRes = R.string.models_threads_section,
            options = state.threadsLabels,
            selectedIndex = state.threadsIndex,
            onSelect = { index ->
                picker = null
                onThreadsSelect(index)
            },
            onDismiss = { picker = null },
        )
        ModelsPicker.CLOUD_ENGINE -> PickerDialog(
            titleRes = R.string.models_cloud_asr_section,
            options = listOf(
                stringResource(R.string.models_cloud_asr_engine_local),
                stringResource(R.string.models_cloud_asr_engine_cloud),
            ),
            selectedIndex = state.cloudEngineIndex,
            onSelect = { index ->
                picker = null
                onCloudEngineSelect(index)
            },
            onDismiss = { picker = null },
        )
        ModelsPicker.CLOUD_PROVIDER -> PickerDialog(
            titleRes = R.string.pp_provider,
            options = state.cloudProviderLabels,
            selectedIndex = state.cloudProviderIndex,
            onSelect = { index ->
                picker = null
                onCloudProviderSelect(index)
            },
            onDismiss = { picker = null },
        )
        null -> Unit
    }
    if (links != null) {
        AlertDialog(
            onDismissRequest = onLinksDismiss,
            title = { Text(stringResource(R.string.models_links_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    links.forEachIndexed { index, row ->
                        LinkRow(row = row, onClick = { onLinkClick(index) })
                    }
                }
            },
            confirmButton = {
                AuraTextButton(onClick = onLinksDismiss) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
    if (recommendations != null) {
        AlertDialog(
            onDismissRequest = onRecommendationsDismiss,
            title = { Text(stringResource(R.string.models_recommendations)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DialogHeader(R.string.modelpack_dialog_title)
                    recommendations.packs.forEachIndexed { index, row ->
                        LinkRow(
                            row = LinkRowState(row.title, row.sizeLabel, row.desc, row.statusLine),
                            onClick = { onPackClick(index) },
                        )
                    }
                    DialogHeader(R.string.models_recommended_models)
                    recommendations.picks.forEachIndexed { index, row ->
                        LinkRow(
                            row = LinkRowState(row.name, row.sizeLabel, row.desc, row.gradeLine),
                            onClick = { onPickClick(index) },
                        )
                    }
                }
            },
            confirmButton = {
                AuraTextButton(onClick = onRecommendationsDismiss) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
    if (engineOptions != null) {
        AlertDialog(
            onDismissRequest = onEngineOptionsDismiss,
            title = { Text(stringResource(R.string.modelpack_choose_engine_title)) },
            text = {
                Column {
                    engineOptions.forEachIndexed { index, label ->
                        Row(
                            modifier = Modifier.fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onEngineOptionClick(index) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                AuraTextButton(onClick = onEngineOptionsDismiss) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = onDeleteDismiss,
            title = { Text(stringResource(R.string.models_delete)) },
            text = { Text(stringResource(R.string.models_delete_confirm, deleteTarget)) },
            confirmButton = {
                AuraTextButton(onClick = onDeleteConfirm) {
                    Text(stringResource(android.R.string.ok))
                }
            },
            dismissButton = {
                AuraTextButton(onClick = onDeleteDismiss) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
    if (importBadVisible) {
        AlertDialog(
            onDismissRequest = onImportBadDismiss,
            title = { Text(stringResource(R.string.models_import_bad_title)) },
            text = { Text(stringResource(R.string.models_import_bad_body)) },
            confirmButton = {
                AuraTextButton(onClick = onImportBadDismiss) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
    if (unverifiedPackTitle != null) {
        AlertDialog(
            onDismissRequest = onUnverifiedDismiss,
            title = { Text(unverifiedPackTitle) },
            text = { Text(stringResource(R.string.modelpack_unverified_confirm)) },
            confirmButton = {
                AuraTextButton(onClick = onUnverifiedConfirm) {
                    Text(stringResource(R.string.modelpack_redownload))
                }
            },
            dismissButton = {
                AuraTextButton(onClick = onUnverifiedDismiss) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun SectionHeading(textRes: Int, top: androidx.compose.ui.unit.Dp) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier.padding(top = top, bottom = 4.dp),
    )
}

@Composable
private fun ModelRow(
    row: ModelRowState,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = row.active, onClick = null)
        Column(
            Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            Text(text = row.fileName, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = row.sizeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (row.badgeLine != null) {
                Text(
                    text = row.badgeLine,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = stringResource(R.string.models_delete),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One row of the downloads / recommendations dialogs: name and size
 *  on the first line, the description under it and the grade or pack
 *  status line in the theme's primary colour when present. */
@Composable
private fun LinkRow(
    row: LinkRowState,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = row.sizeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = row.desc,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (row.gradeLine != null) {
            Text(
                text = row.gradeLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun DialogHeader(textRes: Int) {
    Text(
        text = stringResource(textRes),
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

// A flat picker row of the house language: the label at the left when
// the control has one (the provider), the current value and a chevron
// at the right; tapping opens the picker dialog with the same options
// in the same order the spinner offered.
@Composable
private fun PickerRow(
    label: String?,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (label == null) Modifier.weight(1f) else Modifier.padding(start = 16.dp),
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// The pickers of the value rows: the same options in the same order
// the spinners offered, applied on tap — the write the old control
// made the moment a choice landed.
@Composable
private fun PickerDialog(
    titleRes: Int,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { index, label ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelect(index) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = index == selectedIndex,
                            onClick = { onSelect(index) },
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            AuraTextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}

@Preview(showBackground = true)
@Composable
private fun ModelsScreenLightPreview() {
    AuraTheme(darkTheme = false) {
        ModelsScreenPreviewContent()
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ModelsScreenDarkPreview() {
    AuraTheme(darkTheme = true) {
        ModelsScreenPreviewContent()
    }
}

@Composable
private fun ModelsScreenPreviewContent() {
    ModelsScreen(
        state = ModelsState(
            statusText = "Ready",
            models = listOf(
                ModelRowState(
                    "nemotron-3.5-asr-streaming-0.6b-q8_0.gguf",
                    "496 MB",
                    "Best for the floating bubble · Recommended",
                    true,
                ),
                ModelRowState("canary-180m-flash-Q8_0.gguf", "210 MB", null, false),
            ),
            activePackLine = "Active pack: Standard",
            llmSummary = "Qwen3 0.6B",
            languageLabels = listOf("Automatic", "English (en-US)", "Español (es-ES)"),
            latencyLabels = listOf("Balanced", "Fast", "Faster", "Lowest"),
            threadsLabels = listOf("Automatic", "2", "4"),
            cloudProviderLabels = listOf("OpenAI", "Groq", "Custom"),
        ),
        cloudUrl = "",
        cloudModel = "whisper-1",
        cloudKey = "",
        links = null,
        recommendations = null,
        engineOptions = null,
        deleteTarget = null,
        importBadVisible = false,
        unverifiedPackTitle = null,
        onBack = {},
        onModelSelect = {},
        onModelDelete = {},
        onDeleteConfirm = {},
        onDeleteDismiss = {},
        onDownloadCancel = {},
        onRecommendationsClick = {},
        onPackClick = {},
        onPickClick = {},
        onRecommendationsDismiss = {},
        onImportClick = {},
        onImportBadDismiss = {},
        onLinksClick = {},
        onLinkClick = {},
        onLinksDismiss = {},
        onEngineOptionClick = {},
        onEngineOptionsDismiss = {},
        onUnverifiedConfirm = {},
        onUnverifiedDismiss = {},
        onManageLlmClick = {},
        onLanguageSelect = {},
        onTranslateChange = {},
        onLatencySelect = {},
        onThreadsSelect = {},
        onCloudEngineSelect = {},
        onCloudProviderSelect = {},
        onCloudUrlChange = {},
        onCloudModelChange = {},
        onCloudKeyChange = {},
        onCloudSaveClick = {},
        onCloudOpenFileClick = {},
    )
}
