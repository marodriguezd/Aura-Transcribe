package com.marodriguezd.auratranscribe.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.marodriguezd.auratranscribe.BuildConfig
import com.marodriguezd.auratranscribe.R
import com.marodriguezd.auratranscribe.ui.components.AuraBlockDivider
import com.marodriguezd.auratranscribe.ui.theme.AuraDesignTokens
import com.marodriguezd.auratranscribe.ui.theme.AuraSquircleSmall
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.LocalAuraDarkTheme

/**
 * About & licenses (the fleet's bibliography screen): the app's
 * identity and version, its GPL line, the packaged third-party
 * notices rendered as text, and every license text that travels
 * with the app, expandable in place. The content is the packaged
 * assets themselves — what the licence gates verify is what the
 * reader sees.
 */
@Composable
fun AboutScreen(
    noticeBlocks: List<AboutNotices.Block>,
    licenses: List<Pair<String, String>>,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    trojanStatus: String? = null,
) {
    var expanded by remember { mutableStateOf<String?>(null) }
    val dark = LocalAuraDarkTheme.current
    Scaffold(
        modifier = modifier,
        // Transparent over the shell's canvas, like the Notes
        // screen's Scaffold (§3.8: the N0 canvas shows through).
        containerColor = Color.Transparent,
        // A transparent container establishes no content colour
        // of its own (contentColorFor finds no scheme match), so
        // the scaffold names it: the scheme's onBackground, the
        // canvas text colour (§2.7). Left unnamed, every bare
        // Text/Icon below inherited black and the screen was
        // illegible on the dark canvas — reaudit N-01. The
        // shell provides the same colour ambiently; the screen
        // states it at its own root as well, and the seats that
        // reaudit measured carry explicit colours on top.
        contentColor = MaterialTheme.colorScheme.onBackground,
        // The activity draws edge to edge: the scaffold's
        // insets keep the header below the status bar and the
        // list's end above the gesture pill (R-04) — the same
        // union NotesScreen and LiveSubtitleScreen consume.
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout),
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        ) {
            item {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.about_back),
                        // Explicit, like the Notes close glyph
                        // (R-02): left to the ambient content
                        // colour the arrow rendered black and
                        // vanished on the dark canvas (N-01).
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = stringResource(R.string.about_title),
                    style = AuraT3Type.ScreenHeadline,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                Text(
                    text = stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
                // The trojan build declares itself here (the
                // «Caballo de Troya» seam, src/trojan): the recorder's
                // registry census, or nothing at all in a normal
                // build, whose status is always null.
                if (trojanStatus != null) {
                    Text(
                        text = trojanStatus,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                Text(
                    text = stringResource(R.string.about_gpl_line),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
                Text(
                    text = stringResource(R.string.about_notices_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            items(noticeBlocks) { block ->
                when (block) {
                    is AboutNotices.Block.Header -> Text(
                        text = block.text,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )
                    is AboutNotices.Block.Body -> Text(
                        text = block.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }
            item {
                Text(
                    text = stringResource(R.string.about_licenses_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
                )
            }
            itemsIndexed(licenses) { index, (name, text) ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { expanded = if (expanded == name) null else name }
                            .padding(vertical = 8.dp),
                    )
                    if (expanded == name) {
                        // §3.8: the expanded licence rests in the
                        // surfaceWell monolith (the acoustic well on
                        // dark, the container step on light) in the
                        // small squircle, read in the MonoLicense
                        // register — the Style example strip's own
                        // well build.
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    color = if (dark) {
                                        AuraDesignTokens.Acoustic.Well
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainer
                                    },
                                    shape = AuraSquircleSmall,
                                )
                                .padding(12.dp),
                        ) {
                            Text(
                                text = text,
                                style = AuraT3Type.MonoLicense,
                            )
                        }
                    }
                    if (index < licenses.lastIndex) {
                        AuraBlockDivider(
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                }
            }
        }
    }
}
