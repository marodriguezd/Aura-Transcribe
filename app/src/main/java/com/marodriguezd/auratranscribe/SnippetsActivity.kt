package com.marodriguezd.auratranscribe

import android.content.res.ColorStateList
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.textfield.TextInputEditText
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Snippets screen (Wispr Flow Snippets, adapted): a searchable list of
 * voice-triggered snippets with a + button to add one and edit/delete per
 * row, mirroring the dictionary editor. Snippets live in the
 * `snippets` marker ([SnippetStore]); expansion happens in
 * [SnippetExpander] on the overlay's final text, with or without
 * post-processing.
 */
class SnippetsActivity : AppCompatActivity() {

    private val snippets: MutableList<SnippetStore.Snippet> = ArrayList()
    private var query: String = ""
    private var listContainer: LinearLayout? = null
    private lateinit var txtEmpty: TextView
    private lateinit var txtNoResults: TextView
    private val bgExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        val t = Thread(r, "snippets-io")
        t.isDaemon = true
        t
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_snippets)

        SystemBars.pad(findViewById(R.id.snippets_root))

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        if (toolbar != null) toolbar.setNavigationOnClickListener { finish() }

        val editSearch = findViewById<TextInputEditText>(R.id.edit_search)
        listContainer = findViewById(R.id.list_snippets)
        txtEmpty = findViewById(R.id.txt_empty)
        txtNoResults = findViewById(R.id.txt_no_results)
        val fabAdd = findViewById<FloatingActionButton>(R.id.fab_add_snippet)

        // §3.14 (Neon re-audit nº 2, R-11): the FAB wears the
        // house Lamé corners at the bubble span
        // (AuraSquircleBubble, §3.14), not the circular
        // approximation — applied before the stroke below so the
        // stroke lands on the background that finally paints.
        AuraLameShapes.applyFab(fabAdd)

        // §3.14 (wave 8, the wave-2 critic's prepared fix): the
        // FAB's Affirmative.Border stroke — 1 dp in the classic
        // primary stroke colour, the flat reading of the border
        // gradient the primary button wears (§4.3) — set on the
        // FAB's own MaterialShapeDrawable background; the 12 dp
        // shadow is the layout's elevation.
        (fabAdd.background as? MaterialShapeDrawable)?.setStroke(
            resources.displayMetrics.density,
            ColorStateList.valueOf(
                ContextCompat.getColor(this, R.color.aura_button_primary_stroke)
            ),
        )

        editSearch.isEnabled = false
        fabAdd.isEnabled = false

        editSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?, start: Int, count: Int, after: Int
            ) {
            }

            override fun onTextChanged(
                s: CharSequence?, start: Int, before: Int, count: Int
            ) {
            }

            override fun afterTextChanged(s: Editable?) {
                query = if (s != null) s.toString().trim() else ""
                renderList()
            }
        })
        fabAdd.setOnClickListener { showSnippetDialog(null) }

        bgExecutor.execute {
            val loaded = SnippetStore.load(filesDir)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    snippets.clear()
                    snippets.addAll(loaded)
                    editSearch.isEnabled = true
                    fabAdd.isEnabled = true
                    renderList()
                }
            }
        }
    }

    private fun renderList() {
        val container = listContainer ?: return
        container.removeAllViews()
        val visible = visibleSnippets()
        txtEmpty.visibility = if (snippets.isEmpty()) View.VISIBLE else View.GONE
        txtNoResults.visibility = if (!snippets.isEmpty() && visible.isEmpty())
            View.VISIBLE
        else
            View.GONE
        val inflater = LayoutInflater.from(this)
        for (snippet in visible) {
            val row = inflater.inflate(R.layout.item_snippet, container, false)
            val txtTrigger = row.findViewById<TextView>(R.id.txt_trigger)
            txtTrigger.setText(snippet.trigger)
            val txtExpansion = row.findViewById<TextView>(R.id.txt_expansion)
            txtExpansion.setText(snippet.expansion)
            val btnEdit = row.findViewById<ImageButton>(R.id.btn_edit_snippet)
            btnEdit.setOnClickListener { showSnippetDialog(snippet) }
            val btnDelete = row.findViewById<ImageButton>(R.id.btn_delete_snippet)
            btnDelete.setOnClickListener { confirmDeleteSnippet(snippet) }
            container.addView(row)
        }
    }

    private fun visibleSnippets(): List<SnippetStore.Snippet> {
        val visible = ArrayList<SnippetStore.Snippet>()
        val needle = query.lowercase(Locale.ROOT)
        for (snippet in snippets) {
            if (needle.isEmpty()
                || snippet.trigger.lowercase(Locale.ROOT).contains(needle)
                || snippet.expansion.lowercase(Locale.ROOT).contains(needle)
            ) {
                visible.add(snippet)
            }
        }
        return visible
    }

    private fun showSnippetDialog(existing: SnippetStore.Snippet?) {
        val isEdit = existing != null
        val density = resources.displayMetrics.density
        val padding = (24 * density).toInt()

        val inputTrigger = EditText(this)
        inputTrigger.setHint(R.string.snip_trigger_hint)
        inputTrigger.setSingleLine(true)
        inputTrigger.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

        val inputExpansion = EditText(this)
        inputExpansion.setHint(R.string.snip_expansion_hint)
        inputExpansion.inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        inputExpansion.minLines = 3
        inputExpansion.gravity = Gravity.TOP

        if (existing != null) {
            inputTrigger.setText(existing.trigger)
            inputTrigger.setSelection(existing.trigger.length)
            inputExpansion.setText(existing.expansion)
        }

        val fields = LinearLayout(this)
        fields.orientation = LinearLayout.VERTICAL
        fields.addView(
            inputTrigger, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val expansionParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        expansionParams.topMargin = (12 * density).toInt()
        fields.addView(inputExpansion, expansionParams)

        val container = FrameLayout(this)
        container.setPadding(padding, padding / 2, padding, 0)
        container.addView(
            fields, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        MaterialAlertDialogBuilder(this)
            .setTitle(if (isEdit) R.string.snip_edit_title else R.string.snip_add_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (isEdit) R.string.snip_save else R.string.snip_add) { _, _ ->
                if (!isFinishing && !isDestroyed) {
                    val trigger = inputTrigger.text?.toString() ?: ""
                    val expansion = inputExpansion.text?.toString() ?: ""
                    val problem = SnippetStore.validate(trigger, expansion)
                    if (problem != SnippetStore.Problem.NONE) {
                        UiNotify.shortToast(this, problemToast(problem))
                    } else {
                        val key = SnippetStore.triggerKey(trigger)
                        var duplicate = false
                        for (snippet in snippets) {
                            if (snippet !== existing
                                && SnippetStore.triggerKey(snippet.trigger) == key
                            ) {
                                duplicate = true
                                break
                            }
                        }
                        if (duplicate) {
                            UiNotify.shortToast(this, R.string.snip_duplicate)
                        } else {
                            val updated = ArrayList(snippets)
                            if (existing != null) updated.remove(existing)
                            updated.add(
                                SnippetStore.Snippet(
                                    SnippetStore.normalizeTrigger(trigger), expansion
                                )
                            )
                            persistSnippets(updated, R.string.snip_saved)
                        }
                    }
                }
            }
            .show()
    }

    private fun confirmDeleteSnippet(snippet: SnippetStore.Snippet) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.snip_delete_title)
            .setMessage(getString(R.string.snip_delete_message, snippet.trigger))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.snip_delete) { _, _ ->
                if (!isFinishing && !isDestroyed) {
                    val updated = ArrayList(snippets)
                    updated.remove(snippet)
                    // The deleted toast rides the persist success
                    // path (B9): announced here, before the async
                    // save, it could confirm a deletion the disk
                    // then refused.
                    persistSnippets(updated, R.string.snip_deleted)
                }
            }
            .show()
    }

    private fun persistSnippets(
        updated: List<SnippetStore.Snippet>,
        successToast: Int?
    ) {
        bgExecutor.execute {
            val saved = SnippetStore.save(filesDir, updated)
            runOnUiThread {
                if (!isFinishing && !isDestroyed) {
                    if (saved) {
                        snippets.clear()
                        snippets.addAll(updated)
                        renderList()
                        if (successToast != null) {
                            UiNotify.shortToast(this, successToast)
                        }
                    } else {
                        UiNotify.shortToast(this, R.string.snip_save_error)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        bgExecutor.shutdown()
    }

    companion object {
        private fun problemToast(problem: SnippetStore.Problem): Int {
            return when (problem) {
                SnippetStore.Problem.EMPTY_TRIGGER -> R.string.snip_trigger_empty
                SnippetStore.Problem.TRIGGER_TOO_LONG -> R.string.snip_trigger_too_long
                SnippetStore.Problem.EMPTY_EXPANSION -> R.string.snip_expansion_empty
                SnippetStore.Problem.EXPANSION_TOO_LONG ->
                    R.string.snip_expansion_too_long
                else -> R.string.snip_save_error
            }
        }
    }
}
