package com.marodriguezd.auratranscribe.ui.settings

import android.content.res.Configuration
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.AudioDeviceManager
import com.marodriguezd.auratranscribe.BuildConfig
import com.marodriguezd.auratranscribe.DeviceMemoryPolicy
import com.marodriguezd.auratranscribe.LocalePrefs
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.SubtitleDelayMode
import com.marodriguezd.auratranscribe.SubtitlePrefs
import com.marodriguezd.auratranscribe.ui.bubble.BubbleWaveform
import com.marodriguezd.auratranscribe.ui.components.AuraBarClearance
import com.marodriguezd.auratranscribe.ui.components.AuraBlockDivider
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraDialog
import com.marodriguezd.auratranscribe.ui.components.AuraSwitch
import com.marodriguezd.auratranscribe.ui.theme.AuraAcousticChamber
import com.marodriguezd.auratranscribe.ui.theme.AuraBubbleTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleMedium
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleShape
import com.marodriguezd.auratranscribe.ui.theme.AuraSurface
import com.marodriguezd.auratranscribe.ui.theme.AuraSurfaceTier
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

/** The Settings destination as MainActivity renders it: every value
 *  the old cards showed, already resolved (the voice status line, the
 *  connected-microphones text, the engine status line and the active
 *  local cleanup model's name are strings the activity composes). The
 *  mic test's live level is not here — it changes at audio rate and
 *  travels as its own parameter. */
data class SettingsState(
    val themeMode: Int = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
    val languageTag: String = LocalePrefs.AUTO,
    val voiceReady: Boolean = false,
    val voiceMessage: String = "",
    val voiceGrantVisible: Boolean = false,
    val voiceTryEnabled: Boolean = false,
    val floatingEnabled: Boolean = false,
    val fieldScopeEnabled: Boolean = false,
    val connectedMicsText: String = "",
    val micMode: String = AudioDeviceManager.MIC_MODE_BUILTIN_ONLY,
    val micTesting: Boolean = false,
    val micHeadset: Boolean = false,
    val micDeviceText: String = "",
    val modelStatus: String = "",
    val localLlmName: String? = null,
    // The Settings «recommended» preset row (Miguel's design,
    // 2026-12-25): this phone's recommended pack, named with its
    // total size, reappliable from here like the first run offered
    // it. Empty when no pack resolves for the phone.
    val recommendedPresetLabel: String = "",
    // The streaming surface's model (Nemotron) as the subtitles
    // group shows it: its name and size when installed, null when
    // the streaming surface still needs its model.
    val streamingModelLabel: String? = null,
    val idleUnload: DeviceMemoryPolicy.IdleUnloadPreference =
        DeviceMemoryPolicy.IdleUnloadPreference.UNSET,
    val subsStartEnabled: Boolean = true,
    val autoRecord: Boolean = false,
    val pauseAudio: Boolean = false,
    val selectTranscription: Boolean = false,
    val recordBackground: Boolean = false,
    val autoStop: Boolean = false,
    val dictationCleanup: Boolean = true,
    val subtitleLines: Int = 2,
    val subtitleDelay: SubtitleDelayMode = SubtitleDelayMode.AUTO,
)

private enum class SettingsPicker { THEME, LANGUAGE, IDLE_UNLOAD }

private val THEME_OPTIONS: List<Pair<Int, Int>> = listOf(
    AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM to R.string.theme_system,
    AppCompatDelegate.MODE_NIGHT_NO to R.string.theme_light,
    AppCompatDelegate.MODE_NIGHT_YES to R.string.theme_dark,
)

private val IDLE_UNLOAD_OPTIONS: List<Pair<DeviceMemoryPolicy.IdleUnloadPreference, Int>> =
    listOf(
        DeviceMemoryPolicy.IdleUnloadPreference.UNSET to R.string.pp_idle_unload_auto,
        DeviceMemoryPolicy.IdleUnloadPreference.IMMEDIATE to R.string.pp_idle_unload_immediate,
        DeviceMemoryPolicy.IdleUnloadPreference.TWO_MINUTES to R.string.pp_idle_unload_2min,
        DeviceMemoryPolicy.IdleUnloadPreference.FIVE_MINUTES to R.string.pp_idle_unload_5min,
        DeviceMemoryPolicy.IdleUnloadPreference.NEVER to R.string.pp_idle_unload_never,
    )

private val MIC_MODE_OPTIONS: List<Pair<String, Int>> = listOf(
    AudioDeviceManager.MIC_MODE_AUTO to R.string.mic_mode_auto,
    AudioDeviceManager.MIC_MODE_BLUETOOTH_ONLY to R.string.mic_mode_bluetooth,
    AudioDeviceManager.MIC_MODE_BUILTIN_ONLY to R.string.mic_mode_builtin,
)

private val SUBTITLE_LINE_OPTIONS: List<Pair<Int, Int>> = listOf(
    2 to R.string.subtitle_lines_2,
    4 to R.string.subtitle_lines_4,
    0 to R.string.subtitle_lines_all,
)

private val SUBTITLE_DELAY_OPTIONS: List<Pair<SubtitleDelayMode, Int>> = listOf(
    SubtitleDelayMode.AUTO to R.string.subtitle_delay_auto,
    SubtitleDelayMode.SHORT to R.string.subtitle_delay_short,
    SubtitleDelayMode.MEDIUM to R.string.subtitle_delay_medium,
    SubtitleDelayMode.LONG to R.string.subtitle_delay_long,
)

// The Settings destination in the visual phase's decided grammar
// (DV-6.4 · S1 «Grupos en cristal»): the title in the T3 screen
// register, then the destination's own groups (Appearance / Voice /
// Subtitles / AI / General) as tinted-glass cards under their small
// green headings — the same inventory in the same order as the flat
// list this skin replaces, each card holding its controls in their
// current form: label at the left, current value and chevron at the
// right for the pickers and the navigation rows, switches inline.
// Inside the groups, the old order stands: the voice status and its
// three actions, the floating card's permission buttons and
// field-scope switch, the microphone test with its live level in
// the acoustic chamber (wave 6), the six general switches, the
// backup pair. The state and every
// action stay in MainActivity; this is rendering only, and the
// lambdas run the old binds' exact writes and flows.
@Composable
fun SettingsScreen(
    state: SettingsState,
    micLevel: Float,
    onThemeChange: (Int) -> Unit,
    onLanguageChange: (String) -> Unit,
    onVoiceGrantClick: () -> Unit,
    onVoiceTryClick: () -> Unit,
    onVoiceHelpClick: () -> Unit,
    onFloatingChange: (Boolean) -> Unit,
    onOverlayPermissionClick: () -> Unit,
    onAccessibilityPermissionClick: () -> Unit,
    onFieldScopeChange: (Boolean) -> Unit,
    onMicModeChange: (String) -> Unit,
    onMicTestClick: () -> Unit,
    onSubsStartClick: () -> Unit,
    onModelsClick: () -> Unit,
    onRecommendedPresetClick: () -> Unit = {},
    onStreamingDownloadClick: () -> Unit = {},
    onPostProcessClick: () -> Unit,
    onIdleUnloadChange: (DeviceMemoryPolicy.IdleUnloadPreference) -> Unit,
    onImeSettingsClick: () -> Unit,
    onAutoRecordChange: (Boolean) -> Unit,
    onPauseAudioChange: (Boolean) -> Unit,
    onSelectTranscriptionChange: (Boolean) -> Unit,
    onRecordBackgroundChange: (Boolean) -> Unit,
    onAutoStopChange: (Boolean) -> Unit,
    onCleanupChange: (Boolean) -> Unit,
    onSubtitleLinesChange: (Int) -> Unit,
    onSubtitleDelayChange: (SubtitleDelayMode) -> Unit = {},
    onBackupExportClick: () -> Unit,
    onBackupImportClick: () -> Unit,
    onAboutClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var picker by remember { mutableStateOf<SettingsPicker?>(null) }
    val languageTags = remember { listOf(LocalePrefs.AUTO) + LocalePrefs.SUPPORTED }
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = AuraBarClearance),
    ) {
        item {
            Text(
                text = stringResource(R.string.nav_settings),
                style = AuraT3Type.ScreenHeadline,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
        }
        item {
            VoiceBanner(
                state = state,
                onVoiceGrantClick = onVoiceGrantClick,
                onVoiceTryClick = onVoiceTryClick,
                onVoiceHelpClick = onVoiceHelpClick,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        item {
            SettingsGroup(R.string.settings_tab_appearance, top = 8.dp) {
                ValueRow(
                    label = stringResource(R.string.setting_theme),
                    value = stringResource(
                        THEME_OPTIONS.firstOrNull { it.first == state.themeMode }?.second
                            ?: R.string.theme_system
                    ),
                    onClick = { picker = SettingsPicker.THEME },
                )
                AuraBlockDivider()
                ValueRow(
                    label = stringResource(R.string.setting_language),
                    value = languageLabel(state.languageTag),
                    onClick = { picker = SettingsPicker.LANGUAGE },
                )
            }
        }
        item {
            SettingsGroup(R.string.settings_tab_voice) {
                Row(
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.floating_card_title),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(start = 12.dp).weight(1f),
                    )
                    AuraSwitch(
                        checked = state.floatingEnabled,
                        onCheckedChange = onFloatingChange,
                    )
                }
                Text(
                    text = stringResource(R.string.floating_card_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                ValueRow(
                    label = stringResource(R.string.btn_overlay_permission),
                    value = null,
                    onClick = onOverlayPermissionClick,
                )
                AuraBlockDivider()
                ValueRow(
                    label = stringResource(R.string.btn_accessibility_permission),
                    value = null,
                    onClick = onAccessibilityPermissionClick,
                )
                Text(
                    text = stringResource(R.string.desc_floating_accessibility_gain),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                SwitchRow(
                    label = stringResource(R.string.switch_floating_field_scope),
                    desc = stringResource(R.string.desc_floating_field_scope),
                    checked = state.fieldScopeEnabled,
                    onCheckedChange = onFieldScopeChange,
                    modifier = Modifier.padding(top = 4.dp),
                )
                BlockTitle(R.drawable.ic_mic, R.string.section_audio_input)
                Text(
                    text = state.connectedMicsText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                for ((mode, labelRes) in MIC_MODE_OPTIONS) {
                    RadioRow(
                        label = stringResource(labelRes),
                        selected = state.micMode == mode,
                        onClick = { onMicModeChange(mode) },
                    )
                }
                AuraBlockDivider(
                    modifier = Modifier.padding(top = 12.dp, bottom = 12.dp),
                )
                Text(
                    text = stringResource(R.string.mic_test_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                Text(
                    text = stringResource(R.string.mic_test_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = 12.dp),
                ) {
                    // Listening seat #5 (§3.5, wave 6): the mic
                    // test's level leaves the classic level view
                    // — this seat was its last consumer in the
                    // app, and the view is retired with it — for
                    // the acoustic
                    // chamber: the medium squircle (§2.3 names
                    // the mic test its own token), the well at
                    // the 5 dp inset with its n = 3.5 curve, and
                    // inside it the one live wave of §2.6 at the
                    // seed's bar geometry, in the mark green on
                    // the well. The device text beside it still
                    // names the active device, as it did beside
                    // the old view.
                    AuraAcousticChamber(
                        modifier = Modifier.size(104.dp, 56.dp),
                        wellInset = 5.dp,
                        outerShape = AuraSquircleMedium,
                        wellShape = AuraSquircleShape(18.dp, 3.5f),
                    ) {
                        BubbleWaveform(
                            level = micLevel,
                            dimmed = false,
                            barColor = AuraDesignTokens.Acoustic.MarkAndWave,
                            barCount = AuraBubbleTokens.WaveBarCount,
                            barWidth = AuraBubbleTokens.WaveBarWidth,
                            barGap = AuraBubbleTokens.WaveBarGap,
                            minBarHeight = AuraBubbleTokens.WaveMinBarHeight,
                            maxBarHeight = AuraBubbleTokens.WaveMaxBarHeight,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(
                                    AuraBubbleTokens.WaveWidth,
                                    AuraBubbleTokens.WaveHeight,
                                ),
                        )
                    }
                    Text(
                        text = state.micDeviceText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                AuraButton(
                    onClick = onMicTestClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(
                            if (state.micTesting) {
                                R.string.mic_test_btn_stop
                            } else {
                                R.string.mic_test_btn_start
                            }
                        )
                    )
                }
            }
        }
        item {
            SettingsGroup(R.string.settings_tab_subtitles) {
                BlockTitle(R.drawable.ic_subtitles, R.string.section_subs)
                Text(
                    text = stringResource(R.string.desc_subs),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                AuraButton(
                    onClick = onSubsStartClick,
                    enabled = state.subsStartEnabled,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.btn_subs_start))
                }
                // A headed sub-part, like the subtitle-lines block
                // in General: it takes no hairline (the visual
                // contract's rule), its air is the title's padding.
                Text(
                    text = stringResource(R.string.settings_streaming_engine),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
                Text(
                    text = stringResource(R.string.settings_streaming_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                val streamingLabel = state.streamingModelLabel
                if (streamingLabel != null) {
                    Text(
                        text = streamingLabel,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                } else {
                    // The streaming surface without its model: the
                    // row reads greyed, names what is missing and
                    // offers the download right here (Miguel's
                    // design, 2026-12-25) — no invented latency
                    // figure stands in for the model.
                    Text(
                        text = stringResource(R.string.settings_streaming_needs_model),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    AuraButton(
                        onClick = onStreamingDownloadClick,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.settings_streaming_download))
                    }
                }
            }
        }
        item {
            SettingsGroup(R.string.settings_tab_ai) {
                BlockTitle(R.drawable.ic_model, R.string.models_section)
                Text(
                    text = stringResource(R.string.models_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Text(
                    text = state.modelStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                AuraButton(
                    onClick = onModelsClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.btn_models))
                }
                if (state.recommendedPresetLabel.isNotEmpty()) {
                    ValueRow(
                        label = stringResource(R.string.settings_preset_recommended),
                        value = state.recommendedPresetLabel,
                        supporting = stringResource(R.string.settings_preset_recommended_desc),
                        onClick = onRecommendedPresetClick,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                }
                ValueRow(
                    label = stringResource(R.string.pp_card_title),
                    value = state.localLlmName,
                    supporting = stringResource(R.string.pp_card_subtitle),
                    onClick = onPostProcessClick,
                    modifier = Modifier.padding(top = 16.dp),
                )
                AuraBlockDivider()
                ValueRow(
                    label = stringResource(R.string.pp_idle_unload_label),
                    value = stringResource(
                        IDLE_UNLOAD_OPTIONS.firstOrNull { it.first == state.idleUnload }?.second
                            ?: R.string.pp_idle_unload_auto
                    ),
                    supporting = stringResource(R.string.pp_idle_unload_desc),
                    onClick = { picker = SettingsPicker.IDLE_UNLOAD },
                )
                AuraBlockDivider()
                ValueRow(
                    label = stringResource(R.string.pp_long_texts_label),
                    value = stringResource(R.string.pp_long_texts_value),
                    onClick = null,
                )
            }
        }
        item {
            SettingsGroup(R.string.settings_tab_general) {
                BlockTitle(R.drawable.ic_keyboard_switch, R.string.section_ime)
                Text(
                    text = stringResource(R.string.desc_ime),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                AuraButton(
                    onClick = onImeSettingsClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.btn_ime_settings))
                }
                BlockTitle(R.drawable.ic_settings, R.string.section_settings)
                SwitchRow(
                    label = stringResource(R.string.setting_auto_record),
                    desc = stringResource(R.string.setting_auto_record_desc),
                    checked = state.autoRecord,
                    onCheckedChange = onAutoRecordChange,
                )
                AuraBlockDivider()
                SwitchRow(
                    label = stringResource(R.string.setting_pause_audio),
                    desc = stringResource(R.string.setting_pause_audio_desc),
                    checked = state.pauseAudio,
                    onCheckedChange = onPauseAudioChange,
                )
                AuraBlockDivider()
                SwitchRow(
                    label = stringResource(R.string.setting_select_transcription),
                    desc = stringResource(R.string.setting_select_transcription_desc),
                    checked = state.selectTranscription,
                    onCheckedChange = onSelectTranscriptionChange,
                )
                AuraBlockDivider()
                SwitchRow(
                    label = stringResource(R.string.setting_record_background),
                    desc = stringResource(R.string.setting_record_background_desc),
                    checked = state.recordBackground,
                    onCheckedChange = onRecordBackgroundChange,
                )
                AuraBlockDivider()
                SwitchRow(
                    label = stringResource(R.string.setting_auto_stop),
                    desc = stringResource(R.string.setting_auto_stop_desc),
                    checked = state.autoStop,
                    onCheckedChange = onAutoStopChange,
                )
                AuraBlockDivider()
                SwitchRow(
                    label = stringResource(R.string.setting_dictation_cleanup),
                    desc = stringResource(R.string.setting_dictation_cleanup_desc),
                    checked = state.dictationCleanup,
                    onCheckedChange = onCleanupChange,
                )
                Column(Modifier.padding(top = 8.dp)) {
                    Text(
                        text = stringResource(R.string.setting_subtitle_lines),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.setting_subtitle_lines_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                    )
                    Row {
                        for ((lines, labelRes) in SUBTITLE_LINE_OPTIONS) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable { onSubtitleLinesChange(lines) }
                                    .padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = state.subtitleLines == lines,
                                    onClick = { onSubtitleLinesChange(lines) },
                                    colors = RadioButtonDefaults.colors(
                                        unselectedColor =
                                            MaterialTheme.colorScheme.outline,
                                    ),
                                )
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }
                Column(Modifier.padding(top = 8.dp)) {
                    Text(
                        text = stringResource(R.string.setting_subtitle_delay),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(
                        text = stringResource(R.string.setting_subtitle_delay_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                    )
                    FlowRow {
                        for ((mode, labelRes) in SUBTITLE_DELAY_OPTIONS) {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable { onSubtitleDelayChange(mode) }
                                    .padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = state.subtitleDelay == mode,
                                    onClick = { onSubtitleDelayChange(mode) },
                                    colors = RadioButtonDefaults.colors(
                                        unselectedColor =
                                            MaterialTheme.colorScheme.outline,
                                    ),
                                )
                                Text(
                                    text = stringResource(labelRes),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }
                    }
                }
                BlockTitle(R.drawable.ic_dictionary, R.string.backup_title)
                Text(
                    text = stringResource(R.string.backup_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 12.dp),
                )
                AuraButton(
                    onClick = onBackupExportClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.backup_export))
                }
                AuraButton(
                    onClick = onBackupImportClick,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Text(stringResource(R.string.backup_import))
                }
                BlockTitle(R.drawable.ic_aura_mark, R.string.about_title)
                AuraButton(
                    onClick = onAboutClick,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.about_open))
                }
            }
        }
        item {
            Text(
                text = stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME +
                    " · " + stringResource(R.string.settings_footer_on_device),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 24.dp),
            )
        }
    }
    when (picker) {
        SettingsPicker.THEME -> PickerDialog(
            titleRes = R.string.setting_theme,
            options = THEME_OPTIONS.map { stringResource(it.second) },
            selectedIndex = THEME_OPTIONS.indexOfFirst { it.first == state.themeMode }
                .coerceAtLeast(0),
            onSelect = { index ->
                picker = null
                onThemeChange(THEME_OPTIONS[index].first)
            },
            onDismiss = { picker = null },
        )
        SettingsPicker.LANGUAGE -> PickerDialog(
            titleRes = R.string.setting_language,
            options = languageTags.map { languageLabel(it) },
            selectedIndex = languageTags.indexOf(state.languageTag).coerceAtLeast(0),
            onSelect = { index ->
                picker = null
                onLanguageChange(languageTags[index])
            },
            onDismiss = { picker = null },
        )
        SettingsPicker.IDLE_UNLOAD -> PickerDialog(
            titleRes = R.string.pp_idle_unload_label,
            options = IDLE_UNLOAD_OPTIONS.map { stringResource(it.second) },
            selectedIndex = IDLE_UNLOAD_OPTIONS.indexOfFirst { it.first == state.idleUnload }
                .coerceAtLeast(0),
            onSelect = { index ->
                picker = null
                onIdleUnloadChange(IDLE_UNLOAD_OPTIONS[index].first)
            },
            onDismiss = { picker = null },
        )
        null -> {}
    }
}

@Composable
private fun languageLabel(tag: String): String =
    if (tag == LocalePrefs.AUTO) {
        stringResource(R.string.language_auto)
    } else {
        LocalePrefs.nativeName(tag)
    }

// One group of the S1 grammar: the group's green heading over its
// card (the kit's AuraSurface in its squircle, on the step that
// reads — flat in the similarity pass, 2026-12-19, glass in the
// approved visual reference, 2026-12-24, and the opaque monolith
// since wave 1 of the Verdigrís Acústico language; since wave 6
// the card is the flow tier itself, §3.5's MonolithFlow fill —
// the surfaceContainer role fill the earlier waves rode on is
// gone; the voice
// banner above keeps the filled register redesign A gave it),
// the controls inside keeping their list form with the card's
// own inset. The five groups render through this one shape, in
// the pinned order the contract test holds
// (SettingsVisualContractTest).
/** The voice state as a filled banner (redesign A, 2026-12-21):
 *  the most actionable fact in Settings — is the voice ready —
 *  stops whispering from a 28 dp icon inside a group and heads
 *  the screen instead. Ready wears the secondary register (the
 *  live colour) with the state sentence as its title and the
 *  active model under it; not ready wears the tertiary
 *  container, the attention register. Since wave 6 the banner
 *  also wears its state ring (§3.5): the mint hairline of §2.2
 *  when ready, the amber gradient when incomplete — the one
 *  seat in Settings the design rings in its state colour, as
 *  Home's amber card does. Its actions are text
 *  buttons on the banner: Try when ready, Grant when the grant
 *  is missing, Help always. */
@Composable
private fun VoiceBanner(
    state: SettingsState,
    onVoiceGrantClick: () -> Unit,
    onVoiceTryClick: () -> Unit,
    onVoiceHelpClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ready = state.voiceReady
    val dark = LocalAuraDarkTheme.current
    val content = if (ready) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onTertiaryContainer
    }
    AuraSurface(
        modifier = modifier.fillMaxWidth(),
        tier = AuraSurfaceTier.MonolithFlow,
        containerColor = if (ready) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.tertiaryContainer
        },
        borderBrush = Brush.verticalGradient(
            if (ready) {
                if (dark) {
                    AuraDesignTokens.Mint.BorderDark
                } else {
                    AuraDesignTokens.Mint.BorderLight
                }
            } else {
                if (dark) {
                    AuraDesignTokens.Amber.BorderDark
                } else {
                    AuraDesignTokens.Amber.BorderLight
                }
            }
        ),
    ) {
        Column {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(
                        if (ready) R.drawable.ic_check_circle else R.drawable.ic_error
                    ),
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(28.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        text = state.voiceMessage,
                        style = MaterialTheme.typography.titleMedium,
                        color = content,
                    )
                    if (state.modelStatus.isNotBlank()) {
                        Text(
                            text = state.modelStatus,
                            style = MaterialTheme.typography.bodyMedium,
                            color = content,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                if (state.voiceGrantVisible) {
                    AuraTextButton(onClick = onVoiceGrantClick) {
                        Text(stringResource(R.string.btn_voice_grant), color = content)
                    }
                }
                if (ready) {
                    AuraTextButton(
                        onClick = onVoiceTryClick,
                        enabled = state.voiceTryEnabled,
                    ) {
                        Text(stringResource(R.string.btn_voice_try), color = content)
                    }
                }
                AuraTextButton(onClick = onVoiceHelpClick) {
                    Text(stringResource(R.string.btn_voice_help), color = content)
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    @StringRes headingRes: Int,
    top: Dp = 24.dp,
    content: @Composable () -> Unit,
) {
    Column {
        GroupHeading(headingRes, top = top)
        AuraSurface(
            modifier = Modifier.fillMaxWidth(),
            tier = AuraSurfaceTier.MonolithFlow,
        ) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun GroupHeading(@StringRes textRes: Int, top: Dp = 24.dp) {
    Text(
        text = stringResource(textRes).uppercase(),
        style = AuraT3Type.SectionHeader,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = top, bottom = 8.dp),
    )
}

@Composable
private fun BlockTitle(
    @DrawableRes iconRes: Int,
    @StringRes titleRes: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Text(
            // An in-card group header takes title-small, the
            // in-card register Mountain's settings headers use —
            // never the display face (VC-3, 2026-12-19).
            text = stringResource(titleRes),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

// One row of a group card: the label at the left (with its optional
// supporting line), the current value and a chevron at the right when
// the row acts. A null onClick makes it a plain information row.
//
// The value seat is proportionally bounded (R-07, Neon re-audit nº 2):
// measured unbounded, a long single-line value took its whole
// intrinsic width before the weighted label column saw a pixel —
// the residency row's «Automático (según la memoria del dispositivo)»
// measured 61 % of the row and crushed its label and description
// into the remaining 19 % (19 lines). The value now holds a weighted
// share smaller than the label's, wraps to two lines inside it and
// ellipsizes there, end-aligned against the chevron as before.
@Composable
private fun ValueRow(
    label: String,
    value: String?,
    supporting: String? = null,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (supporting != null) {
                Text(
                    text = supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (value != null) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(0.9f).padding(start = 16.dp),
            )
        }
        if (onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    desc: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (desc != null) {
                Text(
                    text = desc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        AuraSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun RadioRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                unselectedColor = MaterialTheme.colorScheme.outline,
            ),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

// The pickers of the frame's value rows: the same options in the same
// order the spinners and radio groups offered, applied on tap — the
// write the old controls made the moment a choice landed.
@Composable
private fun PickerDialog(
    @StringRes titleRes: Int,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AuraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            Column {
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
                            colors = RadioButtonDefaults.colors(
                                unselectedColor = MaterialTheme.colorScheme.outline,
                            ),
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
private fun SettingsScreenLightPreview() {
    AuraTheme(darkTheme = false) {
        SettingsScreenPreviewContent()
    }
}

@Preview(showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SettingsScreenDarkPreview() {
    AuraTheme(darkTheme = true) {
        SettingsScreenPreviewContent()
    }
}

@Composable
private fun SettingsScreenPreviewContent() {
    SettingsScreen(
        state = SettingsState(
            themeMode = AppCompatDelegate.MODE_NIGHT_YES,
            languageTag = "es",
            voiceReady = true,
            voiceMessage = "Voice input is ready.",
            micMode = AudioDeviceManager.MIC_MODE_AUTO,
            micDeviceText = "Active device: Phone microphone",
            modelStatus = "Ready",
            localLlmName = "Qwen3.5 0.8B",
            idleUnload = DeviceMemoryPolicy.IdleUnloadPreference.TWO_MINUTES,
            autoRecord = true,
            recordBackground = true,
            dictationCleanup = true,
            subtitleLines = SubtitlePrefs.DEFAULT_MAX_LINES,
        ),
        micLevel = 0.4f,
        onThemeChange = {},
        onLanguageChange = {},
        onVoiceGrantClick = {},
        onVoiceTryClick = {},
        onVoiceHelpClick = {},
        onFloatingChange = {},
        onOverlayPermissionClick = {},
        onAccessibilityPermissionClick = {},
        onFieldScopeChange = {},
        onMicModeChange = {},
        onMicTestClick = {},
        onSubsStartClick = {},
        onModelsClick = {},
        onPostProcessClick = {},
        onIdleUnloadChange = {},
        onImeSettingsClick = {},
        onAutoRecordChange = {},
        onPauseAudioChange = {},
        onSelectTranscriptionChange = {},
        onRecordBackgroundChange = {},
        onAutoStopChange = {},
        onCleanupChange = {},
        onSubtitleLinesChange = {},
        onBackupExportClick = {},
        onBackupImportClick = {},
        onAboutClick = {},
    )
}
