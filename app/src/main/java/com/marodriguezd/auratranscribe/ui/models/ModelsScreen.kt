@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.marodriguezd.auratranscribe.ui.models


import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraBlockDivider
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraChip
import com.marodriguezd.auratranscribe.ui.components.AuraDialog
import com.marodriguezd.auratranscribe.ui.components.AuraSecondaryButton
import com.marodriguezd.auratranscribe.ui.components.AuraSwitch
import com.marodriguezd.auratranscribe.ui.components.AuraTextField
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme
import java.util.Locale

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
 *  description and the per-language grade line (null when hidden).
 *  [installed] is the catalogue's own criterion (the file is here
 *  with the entry's exact size) and drives the card's ring;
 *  [showRing] is false for the one row that is not a model at all —
 *  the organisation page that still browses. */
data class LinkRowState(
    val name: String,
    val sizeLabel: String,
    val desc: String,
    val gradeLine: String?,
    val installed: Boolean = false,
    val showRing: Boolean = true,
)

/** One real pack row of the recommendations dialog. [cardState]
 *  and [completeness] are the ring's readings, resolved by the
 *  activity through `ModelRingPolicy` from the pack's own state. */
data class PackRowState(
    val title: String,
    val sizeLabel: String,
    val desc: String,
    val statusLine: String,
    val cardState: ModelCardState = ModelCardState.AVAILABLE,
    val completeness: Float = 0f,
)

/** One loose-model pick row of the recommendations dialog.
 *  [showRing] is false for the post-processing shortcut, which is
 *  not a model and carries no size to show as a number. */
data class PickRowState(
    val name: String,
    val sizeLabel: String,
    val desc: String,
    val gradeLine: String?,
    val installed: Boolean = false,
    val showRing: Boolean = true,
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
    val downloadVerifying: Boolean = false,
    val downloadTitle: String = "",
    val downloadPieceLine: String? = null,
    val downloadSizeLabel: String? = null,
    val llmSummary: String = "",
    val llmManageEnabled: Boolean = true,
    val translateChecked: Boolean = false,
    val languageLabels: List<String> = emptyList(),
    val languageIndex: Int = 0,
    val latencyLabels: List<String> = emptyList(),
    val latencyIndex: Int = 0,
    val threadsLabels: List<String> = emptyList(),
    val threadsIndex: Int = 0,
    // The engine's own measurements of its last completed generation
    // (LocalLlmRouter.PRODUCTION.lastGenerationStats), preformatted
    // for display; null until a generation has completed in this
    // process.
    val lastGenerationText: String? = null,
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
// section, the companion-LLM card, the cloud-ASR card under its section
// heading, and the engine card (language + translate, then advanced).
// The state and every action stay in ModelsActivity; this is rendering
// only, and the lambdas run the old controls' exact writes and flows.
// Since V4 the surface speaks the visual phase's P1 grammar (DV-6.6):
// the section cards are the kit's flat cards (the similarity pass,
// 2026-12-19: in flow, the flat register; the grammar's shapes are
// unchanged), every installed model is its own card with the
// state ring (arc = state/progress, size = the number at its
// centre — ModelRingPolicy), the running download is a protagonist
// card of the same grammar, and both catalogues' dialog rows stay
// glass cards of the floating grammar — they render inside dialogs,
// where the glass register lives. The approved visual reference
// (2026-12-24) moves the model family — the installed cards and
// the download card — into that same glass register and gives the
// import its glass bar; the section cards keep the flat step.
// The pack flows — the recommendations dialog, the engine-choice
// dialog — keep their exact shapes underneath it.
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
            // §3.6 (wave 6): the bar is transparent over the
            // canvas N0 the scaffold paints, and its title takes
            // the Syne headline register (headlineSmall), not
            // the stock bar's title style.
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.models_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = null)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        ) {
            item { SectionHeading(R.string.models_section_local, top = 8.dp) }
            item {
                Column(Modifier.padding(bottom = 16.dp)) {
                    Text(
                        text = stringResource(R.string.models_active_section),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    Text(
                        text = stringResource(R.string.models_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    if (state.downloadVisible) {
                        DownloadCard(
                            state = state,
                            onCancel = onDownloadCancel,
                        )
                    }
                    state.models.forEach { row ->
                        InstalledModelCard(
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
                            LinearWavyProgressIndicator(
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            )
                        } else {
                            LinearWavyProgressIndicator(
                                progress = { state.importPercent / 100f },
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
                    // The import bar (§3.6, wave 6): the flow
                    // tier's monolith with its hairline — the
                    // reference drew it in glass (2026-12-24);
                    // the language seats it on MonolithFlow —
                    // the label at the leading edge,
                    // the chevron at the trailing one, the whole
                    // bar the old button's tap — dimmed and deaf
                    // while an import runs, as the button was.
                    AuraSurface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .alpha(if (state.importEnabled) 1f else 0.5f),
                        tier = AuraSurfaceTier.MonolithFlow,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    enabled = state.importEnabled,
                                    onClick = onImportClick,
                                )
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.models_import),
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
            item {
                AuraSurface(Modifier.padding(bottom = 16.dp), tier = AuraSurfaceTier.MonolithFlow) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_llm_section),
                            style = MaterialTheme.typography.titleSmall,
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
                AuraSurface(Modifier.padding(bottom = 16.dp), tier = AuraSurfaceTier.MonolithFlow) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_cloud_asr_section),
                            style = MaterialTheme.typography.titleSmall,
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
                                AuraTextField(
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
                            AuraTextField(
                                value = cloudModel,
                                onValueChange = onCloudModelChange,
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                                label = { Text(stringResource(R.string.models_cloud_asr_model)) },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Text,
                                ),
                                singleLine = true,
                            )
                            AuraTextField(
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
                AuraSurface(Modifier.padding(bottom = 16.dp), tier = AuraSurfaceTier.MonolithFlow) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_language_section),
                            style = MaterialTheme.typography.titleSmall,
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
                        AuraBlockDivider()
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
                            AuraSwitch(
                                checked = state.translateChecked,
                                onCheckedChange = onTranslateChange,
                            )
                        }
                    }
                }
            }
            item {
                AuraSurface(tier = AuraSurfaceTier.MonolithFlow) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            text = stringResource(R.string.models_advanced_section),
                            style = MaterialTheme.typography.titleSmall,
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
                            text = stringResource(R.string.models_backend_desc_litert),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.models_backend_litert_cpu),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        state.lastGenerationText?.let { stats ->
                            Text(
                                text = stats,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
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
        AuraDialog(
            onDismissRequest = onLinksDismiss,
            title = { Text(stringResource(R.string.models_links_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    links.forEachIndexed { index, row ->
                        if (row.showRing) {
                            CatalogueCard(
                                name = row.name,
                                desc = row.desc,
                                footnote = row.gradeLine,
                                presentation = ModelCardPresentation(
                                    state = if (row.installed) {
                                        ModelCardState.INSTALLED
                                    } else {
                                        ModelCardState.AVAILABLE
                                    },
                                    sizeLabel = row.sizeLabel,
                                ),
                                onClick = { onLinkClick(index) },
                            )
                        } else {
                            PlainLinkRow(
                                name = row.name,
                                desc = row.desc,
                                onClick = { onLinkClick(index) },
                            )
                        }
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
        AuraDialog(
            onDismissRequest = onRecommendationsDismiss,
            title = { Text(stringResource(R.string.models_recommendations)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    DialogHeader(R.string.modelpack_dialog_title)
                    recommendations.packs.forEachIndexed { index, row ->
                        CatalogueCard(
                            name = row.title,
                            desc = row.desc,
                            footnote = row.statusLine,
                            presentation = ModelCardPresentation(
                                state = row.cardState,
                                completeness = row.completeness,
                                sizeLabel = row.sizeLabel,
                            ),
                            onClick = { onPackClick(index) },
                        )
                    }
                    DialogHeader(R.string.models_recommended_models)
                    recommendations.picks.forEachIndexed { index, row ->
                        if (row.showRing) {
                            CatalogueCard(
                                name = row.name,
                                desc = row.desc,
                                footnote = row.gradeLine,
                                presentation = ModelCardPresentation(
                                    state = if (row.installed) {
                                        ModelCardState.INSTALLED
                                    } else {
                                        ModelCardState.AVAILABLE
                                    },
                                    sizeLabel = row.sizeLabel,
                                ),
                                onClick = { onPickClick(index) },
                            )
                        } else {
                            PlainLinkRow(
                                name = row.name,
                                desc = row.desc,
                                onClick = { onPickClick(index) },
                            )
                        }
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
        AuraDialog(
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
        AuraDialog(
            onDismissRequest = onDeleteDismiss,
            title = { Text(stringResource(R.string.models_delete)) },
            text = {
                Text(stringResource(R.string.models_delete_confirm, deleteTarget))
            },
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
        AuraDialog(
            onDismissRequest = onImportBadDismiss,
            title = { Text(stringResource(R.string.models_import_bad_title)) },
            text = {
                Text(stringResource(R.string.models_import_bad_body))
            },
            confirmButton = {
                AuraTextButton(onClick = onImportBadDismiss) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
    if (unverifiedPackTitle != null) {
        AuraDialog(
            onDismissRequest = onUnverifiedDismiss,
            title = { Text(unverifiedPackTitle) },
            text = {
                Text(stringResource(R.string.modelpack_unverified_confirm))
            },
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
    // A section header is a small-caps label, not a headline
    // (VC-3, 2026-12-19): the section register carries Mountain's
    // measured form — label scale, primary tint, platform face.
    Text(
        text = stringResource(textRes).uppercase(Locale.ROOT),
        style = AuraT3Type.SectionHeader,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = top, bottom = 4.dp),
    )
}

/** One installed model as its own card (DV-6.6 · P1; the flat
 *  register of the similarity pass, 2026-12-19, until the
 *  approved visual reference, 2026-12-24, drew the model cards
 *  in glass and superseded it for this family — the section
 *  cards below keep the flat step): the ring at the left reads
 *  INSTALLED — a full arc, whatever the model's weight — with
 *  the size as the number at its centre; the active model's arc
 *  is the primary green, the rest read in the house mint. The
 *  selection tap, the radio and the delete button are the old
 *  row's exact controls. Since wave 6 (§3.6) the card is the
 *  elevated tier, and the active model's card adds the seat's
 *  own marks on top of the arc: the affirmative hairline at
 *  1 dp and the slight tint of the Monolith tokens
 *  (#1C2B26 / #EDF6F0), so the current model reads by frame
 *  and fill as well as by the ring and the radio. */
@Composable
private fun InstalledModelCard(
    row: ModelRowState,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val dark = LocalAuraDarkTheme.current
    AuraSurface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        containerColor = if (row.active) {
            if (dark) {
                AuraDesignTokens.Monolith.ActiveTintDark
            } else {
                AuraDesignTokens.Monolith.ActiveTintLight
            }
        } else {
            Color.Unspecified
        },
        borderBrush = if (row.active) {
            Brush.verticalGradient(
                if (dark) {
                    AuraDesignTokens.Affirmative.Border
                } else {
                    AuraDesignTokens.Affirmative.BorderLight
                }
            )
        } else {
            null
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .clickable(onClick = onSelect)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModelRingBadge(
                presentation = ModelCardPresentation(
                    state = ModelCardState.INSTALLED,
                    sizeLabel = row.sizeLabel,
                ),
                size = 64.dp,
                arcColor = if (row.active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.secondary
                },
            )
            Column(
                Modifier.weight(1f).padding(horizontal = 12.dp),
            ) {
                Text(text = row.fileName, style = MaterialTheme.typography.bodyLarge)
                if (row.badgeLine != null) {
                    Text(
                        text = row.badgeLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            RadioButton(selected = row.active, onClick = null)
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.models_delete),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** The working card (DV-6.6 · P1 + DV-3's working register; in
 *  the glass register since the approved visual reference,
 *  2026-12-24, like the installed cards): while a download runs,
 *  its card is the section's protagonist — the pack's (or
 *  model's) name as the card title, the piece currently moving
 *  named quietly under it, the ring reading the live percent
 *  with the moving piece's exact size as the number at its
 *  centre, the wide bar under both, and the shipped progress
 *  sentence as the largest type on the card. The cancel is the
 *  old area's exact action. The service reports progress per
 *  piece, so the card follows the piece; a pack-aggregate
 *  percent is not data this screen has (see the piece report).
 *  The reference's speed and remaining-time figures are not
 *  painted either: the state carries neither reading. The
 *  card's frame is §3.6's mint hairline — the Mint token of
 *  §2.2, the stops the Settings voice banner wears — while
 *  the phrase's «primary» already lives in the ring's arc
 *  and the progress bar below. */
@Composable
private fun DownloadCard(
    state: ModelsState,
    onCancel: () -> Unit,
) {
    val dark = LocalAuraDarkTheme.current
    val presentation = ModelCardPresentation(
        state = if (state.downloadVerifying) {
            ModelCardState.VERIFYING
        } else {
            ModelCardState.DOWNLOADING
        },
        percent = if (state.downloadIndeterminate) -1 else state.downloadPercent,
        sizeLabel = state.downloadSizeLabel
            ?: if (state.downloadPercent >= 0 && !state.downloadIndeterminate) {
                "${state.downloadPercent} %"
            } else {
                ""
            },
    )
    AuraSurface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
        borderBrush = Brush.verticalGradient(
            if (dark) {
                AuraDesignTokens.Mint.BorderDark
            } else {
                AuraDesignTokens.Mint.BorderLight
            }
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModelRingBadge(presentation = presentation, size = 76.dp)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(
                        text = state.downloadTitle,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (state.downloadPieceLine != null) {
                        Text(
                            text = state.downloadPieceLine,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (state.downloadIndeterminate) {
                LinearWavyProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            } else {
                LinearWavyProgressIndicator(
                    progress = { state.downloadPercent / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
            Text(
                text = state.downloadText,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(top = 12.dp),
            )
            // The reference's wide cancel bar (2026-12-24): the
            // old area's exact action at the card's full width,
            // wearing the kit's secondary button since wave 3
            // (SS3.6 unifies the cancel on AuraSecondaryButton).
            // Its pause sibling is not painted — the download
            // has no pause action to wire it to.
            AuraSecondaryButton(
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Text(stringResource(R.string.model_download_cancel))
            }
        }
    }
}

/** One catalogue card of the downloads / recommendations dialogs
 *  (DV-6.6 · P1): the shared grammar of both catalogues — glass
 *  (kept: the card renders inside a dialog, the floating register),
 *  the ring with the size as its centre number, the name with its
 *  state pill, the description in calm, and the grade or pack
 *  status line in the theme's primary colour when present. The
 *  whole card is the old row's tap. */
@Composable
private fun CatalogueCard(
    name: String,
    desc: String,
    footnote: String?,
    presentation: ModelCardPresentation,
    onClick: () -> Unit,
) {
    AuraSurface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModelRingBadge(presentation = presentation, size = 64.dp)
            Column(Modifier.padding(start = 12.dp)) {
                // The name and its state pill share a flow row, not a
                // weighted row: measured side by side in a plain Row,
                // a long pill («Instalado parcialmente») starved the
                // weighted name down to a one-letter column in the
                // recommendations sheet (v1.3.12 device pass, 25 Dec
                // 2026). In a flow row the name keeps the width its
                // words need and the pill wraps whole underneath when
                // the two do not fit on one line.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    val pillRes = when (presentation.state) {
                        ModelCardState.INSTALLED -> R.string.modelpack_status_installed
                        ModelCardState.PARTIAL -> R.string.model_card_partial
                        ModelCardState.AVAILABLE -> R.string.model_card_available
                        else -> null
                    }
                    if (pillRes != null) {
                        // §3.6 enumerates the pill's three fills —
                        // installed, partial, available — which the
                        // chip's binary selected/unselected pair
                        // cannot express (partial lost its amber
                        // family and available its highest step), so
                        // the card hands the static chip this seat's
                        // own fill pair per state.
                        val pillContainer = when (presentation.state) {
                            ModelCardState.INSTALLED ->
                                MaterialTheme.colorScheme.primaryContainer
                            ModelCardState.PARTIAL ->
                                MaterialTheme.colorScheme.tertiaryContainer
                            ModelCardState.AVAILABLE ->
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            else -> Color.Unspecified
                        }
                        val pillContent = when (presentation.state) {
                            ModelCardState.INSTALLED ->
                                MaterialTheme.colorScheme.onPrimaryContainer
                            ModelCardState.PARTIAL ->
                                MaterialTheme.colorScheme.onTertiaryContainer
                            ModelCardState.AVAILABLE ->
                                MaterialTheme.colorScheme.onSurface
                            else -> Color.Unspecified
                        }
                        AuraChip(
                            label = stringResource(pillRes),
                            selected = presentation.state == ModelCardState.INSTALLED,
                            onClick = null,
                            containerColor = pillContainer,
                            contentColor = pillContent,
                        )
                    }
                }
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (footnote != null) {
                    Text(
                        text = footnote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

/** A dialog row that is not a model — the organisation page that
 *  still browses, the post-processing shortcut — keeps the old
 *  flat row: a ring around it would promise a size and a state it
 *  does not have. */
@Composable
private fun PlainLinkRow(
    name: String,
    desc: String,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
    ) {
        Text(text = name, style = MaterialTheme.typography.titleSmall)
        Text(
            text = desc,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    AuraDialog(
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
                    "751 MB",
                    "Best for the floating bubble · Recommended",
                    true,
                ),
                ModelRowState("canary-180m-flash-Q4_K_M.gguf", "139 MB", null, false),
            ),
            activePackLine = "Active pack: Standard",
            llmSummary = "Qwen3.5 0.8B",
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
