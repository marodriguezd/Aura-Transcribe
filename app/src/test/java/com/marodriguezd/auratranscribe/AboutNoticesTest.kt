package com.marodriguezd.auratranscribe

import com.marodriguezd.auratranscribe.ui.about.AboutNotices
import org.junit.Assert.assertEquals
import org.junit.Test

class AboutNoticesTest {

    @Test
    fun headersParagraphsAndBulletsParseStructurally() {
        val blocks = AboutNotices.parse(
            "# Title\n\nIntro line one\nline two.\n\n## Section\n\n- first bullet\n- second\n\nClosing."
        )
        assertEquals(
            listOf(
                AboutNotices.Block.Header("Title"),
                AboutNotices.Block.Body("Intro line one line two."),
                AboutNotices.Block.Header("Section"),
                AboutNotices.Block.Body("• first bullet"),
                AboutNotices.Block.Body("• second"),
                AboutNotices.Block.Body("Closing."),
            ),
            blocks,
        )
    }

    @Test
    fun emptyAndBlankInputDegradeToNothing() {
        assertEquals(emptyList<AboutNotices.Block>(), AboutNotices.parse(""))
        assertEquals(emptyList<AboutNotices.Block>(), AboutNotices.parse("\n\n  \n"))
    }
}
