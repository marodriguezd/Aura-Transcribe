package com.marodriguezd.auratranscribe

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.marodriguezd.auratranscribe.trojan.TrojanRecorder
import com.marodriguezd.auratranscribe.ui.about.AboutNotices
import com.marodriguezd.auratranscribe.ui.about.AboutScreen
import com.marodriguezd.auratranscribe.ui.theme.AuraAuroraShell
import com.marodriguezd.auratranscribe.ui.theme.AuraTheme
import java.util.concurrent.Executors

/**
 * About & licenses: renders the packaged bibliography — the
 * THIRD_PARTY_NOTICES.md and license texts the licence gates pin
 * into the APK's assets — so what ships is what the reader sees.
 * Asset I/O runs on a background executor, like the notes screen.
 */
class AboutActivity : AppCompatActivity() {

    private var noticeBlocks by mutableStateOf<List<AboutNotices.Block>>(emptyList())
    private var licenses by mutableStateOf<List<Pair<String, String>>>(emptyList())
    private var trojanStatus by mutableStateOf<String?>(null)
    private val bgExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "about-io").apply { isDaemon = true }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AuraTheme {
                AuraAuroraShell {
                    AboutScreen(
                        noticeBlocks = noticeBlocks,
                        licenses = licenses,
                        onBack = { finish() },
                        trojanStatus = trojanStatus,
                    )
                }
            }
        }
        bgExecutor.execute {
            val notices = assets.open("THIRD_PARTY_NOTICES.md")
                .bufferedReader().use { it.readText() }
            val texts = assets.list("licenses").orEmpty().sorted().map { name ->
                name to assets.open("licenses/$name").bufferedReader().use { it.readText() }
            }
            // The trojan recorder's census (null in a normal build).
            val status = TrojanRecorder.statusSummary(this)
            runOnUiThread {
                noticeBlocks = AboutNotices.parse(notices)
                licenses = texts
                trojanStatus = status
            }
        }
    }
}
