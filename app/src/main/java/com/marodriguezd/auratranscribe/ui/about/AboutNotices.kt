package com.marodriguezd.auratranscribe.ui.about

/**
 * The About screen's reading of the packaged THIRD_PARTY_NOTICES.md:
 * a light structural parse (headers, paragraphs, bullets) so the
 * bibliography renders in the house typography instead of as raw
 * markdown. Pure and JVM-tested; anything unrecognized degrades to
 * body text, never to a crash or a dropped line.
 */
object AboutNotices {

    sealed interface Block {
        data class Header(val text: String) : Block
        data class Body(val text: String) : Block
    }

    fun parse(markdown: String): List<Block> {
        val blocks = mutableListOf<Block>()
        val paragraph = StringBuilder()
        fun flush() {
            val text = paragraph.toString().trim()
            if (text.isNotEmpty()) blocks += Block.Body(text)
            paragraph.clear()
        }
        for (raw in markdown.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("## ") || line.startsWith("# ") -> {
                    flush()
                    blocks += Block.Header(line.trimStart('#').trim())
                }
                line.startsWith("- ") -> {
                    flush()
                    blocks += Block.Body("• " + line.removePrefix("- ").trim())
                }
                line.isEmpty() -> flush()
                else -> {
                    if (paragraph.isNotEmpty()) paragraph.append(' ')
                    paragraph.append(line)
                }
            }
        }
        flush()
        return blocks
    }
}
