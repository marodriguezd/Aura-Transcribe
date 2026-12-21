package com.marodriguezd.auratranscribe

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest
import com.marodriguezd.auratranscribe.ui.components.AuraBlockDivider
import com.marodriguezd.auratranscribe.ui.components.AuraButton
import com.marodriguezd.auratranscribe.ui.components.AuraGlassSurface
import com.marodriguezd.auratranscribe.ui.components.AuraTextButton
import com.marodriguezd.auratranscribe.ui.theme.AuraT3Type
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import com.marodriguezd.auratranscribe.ui.theme.HeroInteriorBrush
import com.marodriguezd.auratranscribe.ui.theme.PrimaryGradientBrush
import com.marodriguezd.auratranscribe.ui.theme.PrimaryGradientStart
import java.util.Locale

/**
 * Redesign prototypes for the UX review (2026-12-21), rendered by
 * the same goldens harness as the production screens — real Compose
 * against the real Verdigrís theme, never generated images, so what
 * the maintainer approves here is what a later piece builds. The
 * prototypes live only in this source set; production code is
 * untouched. Strings are literals on purpose (the production piece
 * wires the real resources in all six locales).
 *
 * The application rules every prototype follows (audit §C):
 * content cards sit on surfaceContainer, the step that reads;
 * the primaryContainer selection fill marks ONE semantic per
 * screen — the active thing (in Style A, the single thread from
 * the viewed context to its resolved profile); secondaryContainer
 * carries live/ready state; the gradient is spent on the control
 * that acts, never on decoration; at most one line of explanation
 * per section.
 */

private const val PROTO_WIDTH = 393
private const val PROTO_HEIGHT = 851

@Composable
private fun ProtoFrame(content: @Composable () -> Unit) {
    Locale.setDefault(Locale.US)
    AuraTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) { content() }
        }
    }
}

@Composable
private fun ProtoHeadline(text: String) {
    Text(
        text = text,
        style = AuraT3Type.ScreenHeadline,
        modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
    )
}

@Composable
private fun ProtoSectionHeader(text: String, action: String? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text.uppercase(Locale.ROOT),
            style = AuraT3Type.SectionHeader,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        if (action != null) {
            Text(
                text = action,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun ProtoEntryCard(time: String, text: String) {
    AuraGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        flat = true,
        tint = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_mic),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp),
            ) {
                Text(
                    text = time,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Icon(
                imageVector = Icons.Filled.Delete,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ProtoSearchField(hint: String) {
    AuraGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        flat = true,
        tint = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

// Home A — content first: the hero disc is gone; a compact status
// band carries state + stats + the way to Models, Notes sits right
// under it, and the history owns the first screenful.
@PreviewTest
@Preview(
    name = "Prototype Home A content first, dark Verdigris",
    showBackground = true,
    widthDp = PROTO_WIDTH,
    heightDp = PROTO_HEIGHT,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun PrototypeHomeAContentFirstScreenshotTest() {
    ProtoFrame {
        ProtoHeadline("Aura")
        AuraGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            flat = true,
            tint = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_aura_mark),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(28.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        text = "Ready · Cohere Nano",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "20 words spoken · 2 dictations",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Notes",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "Open",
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
        ProtoSectionHeader("History", "Clear history")
        ProtoSearchField("Search history")
        ProtoEntryCard(
            "Hoy · 9:41 AM",
            "Esto es una nota de prueba para ver cómo queda el historial.",
        )
        ProtoEntryCard(
            "Hoy · 8:17 AM",
            "Recuerda que mañana hay que revisar la presentación.",
        )
        ProtoEntryCard(
            "Ayer · 7:02 PM",
            "Comprar las gotas de Kiri y el pan antes de que cierre.",
        )
    }
}

// Home B — the functional hero: the focal circle IS the dictation
// control (mic protagonist, state word inside, the ring as state),
// stats demoted to one quiet line, history right below.
@PreviewTest
@Preview(
    name = "Prototype Home B functional hero, dark Verdigris",
    showBackground = true,
    widthDp = PROTO_WIDTH,
    heightDp = PROTO_HEIGHT,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun PrototypeHomeBFunctionalHeroScreenshotTest() {
    ProtoFrame {
        Spacer(Modifier.height(16.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(176.dp)
                    .clip(CircleShape)
                    .background(HeroInteriorBrush)
                    .border(6.dp, PrimaryGradientBrush, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = null,
                        tint = PrimaryGradientStart,
                        modifier = Modifier.size(56.dp),
                    )
                    Text(
                        text = "Ready",
                        style = AuraT3Type.StateWord,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
            Text(
                text = "Tap to dictate",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
            Text(
                text = "20 words · 2 dictations · Your text comes out cleaned up",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        ProtoSectionHeader("History", "Clear history")
        ProtoSearchField("Search history")
        ProtoEntryCard(
            "Hoy · 9:41 AM",
            "Esto es una nota de prueba para ver cómo queda el historial.",
        )
        ProtoEntryCard(
            "Hoy · 8:17 AM",
            "Recuerda que mañana hay que revisar la presentación.",
        )
    }
}

// Dictionary A — the dictionary first: the pending candidate is the
// screen's one filled card, terms and words share one section
// grammar, and auto-learn is a compact row at the foot.
@PreviewTest
@Preview(
    name = "Prototype Dictionary A content first, dark Verdigris",
    showBackground = true,
    widthDp = PROTO_WIDTH,
    heightDp = PROTO_HEIGHT,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun PrototypeDictionaryAContentFirstScreenshotTest() {
    ProtoFrame {
        ProtoHeadline("Dictionary")
        AuraGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            flat = true,
            tint = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "AURA IS LEARNING",
                    style = AuraT3Type.SectionHeader,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "astel",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    AuraButton(onClick = {}) { Text("Add") }
                    AuraTextButton(onClick = {}) {
                        Text(
                            "Discard",
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Text(
                    text = "You corrected this word twice after dictating.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        ProtoSectionHeader("Terms", "+ Add")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (term in listOf("Kiri", "Clara", "Project Mountain")) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = term, style = MaterialTheme.typography.labelLarge)
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            modifier = Modifier
                                .size(16.dp)
                                .padding(start = 6.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        ProtoSectionHeader("Words", "+ Add")
        ProtoSearchField("Search words")
        for (word in listOf("mullidito", "verdigris")) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = word,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            AuraBlockDivider()
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Auto-learn corrected words",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    text = "Learns a word after two corrections.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = true, onCheckedChange = {})
        }
    }
}

// Style A — one language for "active": the context tabs keep the
// house selection fill, the active resolution is one filled summary
// line, and the profile cards differ by that same fill alone.
@PreviewTest
@Preview(
    name = "Prototype Style A one active language, dark Verdigris",
    showBackground = true,
    widthDp = PROTO_WIDTH,
    heightDp = PROTO_HEIGHT,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun PrototypeStyleAOneActiveScreenshotTest() {
    ProtoFrame {
        ProtoHeadline("Style")
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            Row(Modifier.padding(4.dp)) {
                for ((label, selected) in listOf(
                    "Personal" to true,
                    "Work" to false,
                    "Email" to false,
                    "Other" to false,
                )) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color.Transparent
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
            }
        }
        AuraGlassSurface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp),
            flat = true,
            tint = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "Personal → Formal",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "Picked automatically by app",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        ProtoProfileCard(
            name = "Formal",
            desc = "Caps + Punctuation",
            resolved = true,
        )
        ProtoProfileCard(
            name = "Casual",
            desc = "Light punctuation",
            resolved = false,
        )
        ProtoProfileCard(
            name = "Very casual",
            desc = "No caps, no punctuation",
            resolved = false,
        )
    }
}

@Composable
private fun ProtoProfileCard(name: String, desc: String, resolved: Boolean) {
    AuraGlassSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        flat = true,
        tint = if (resolved) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleLarge,
                color = if (resolved) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            Text(
                text = desc,
                style = MaterialTheme.typography.bodyMedium,
                color = if (resolved) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(top = 2.dp),
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier.padding(top = 12.dp),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "hey are you free for lunch tomorrow lets do 12",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .size(18.dp)
                            .padding(horizontal = 4.dp),
                    )
                    Text(
                        text = "Hey, are you free for lunch tomorrow? Let's do 12.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

// Settings A — groups with faces: the voice state is a filled
// banner, group headings carry an icon, rows carry leading glyphs,
// and not one full primary button competes in the first screenful.
@PreviewTest
@Preview(
    name = "Prototype Settings A grouped faces, dark Verdigris",
    showBackground = true,
    widthDp = PROTO_WIDTH,
    heightDp = PROTO_HEIGHT,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
    locale = "en-rUS",
)
@Composable
fun PrototypeSettingsAGroupedScreenshotTest() {
    ProtoFrame {
        ProtoHeadline("Settings")
        AuraGlassSurface(
            modifier = Modifier.fillMaxWidth(),
            flat = true,
            tint = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.secondary)
                        .padding(4.dp),
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        text = "Voice is ready",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "Cohere Nano · microphone OK",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                AuraTextButton(onClick = {}) {
                    Text(
                        "Try it",
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
        ProtoSettingsGroup(
            title = "APPEARANCE",
            rows = listOf("Theme" to "System default", "App language" to "Automatic"),
        )
        ProtoSettingsGroup(
            title = "VOICE",
            rows = listOf(
                "Floating bubble" to "On",
                "Models" to "Cohere Nano",
                "AI correction" to "Qwen3-0.6B",
            ),
        )
        ProtoSettingsGroup(
            title = "SUBTITLES",
            rows = listOf("Live subtitles" to "Start", "Subtitle lines" to "2"),
        )
    }
}

@Composable
private fun ProtoSettingsGroup(title: String, rows: List<Pair<String, String>>) {
    ProtoSectionHeader(title)
    AuraGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        flat = true,
        tint = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column {
            rows.forEachIndexed { index, (label, value) ->
                if (index > 0) AuraBlockDivider()
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = value,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
