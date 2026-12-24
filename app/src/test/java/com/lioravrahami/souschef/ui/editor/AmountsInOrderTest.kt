package com.lioravrahami.souschef.ui.editor

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Amounts in Hebrew sentences are marked so that they can be read, and the cursor still ends up where the finger points. */
class AmountsInOrderTest {
    /** The invisible marks, made visible. */
    private fun shown(text: String) = AmountsInOrder.filter(AnnotatedString(text)).text.text.replace('\u2066', '<').replace('\u2069', '>')

    @Test
    fun onlyWhatWouldBeReadBackToFrontIsMarked() {
        assertEquals("אופים 40 דקות ב-<180 °C>", shown("אופים 40 דקות ב-180 °C"))
        assertEquals("מוסיפים <1 1/2> כוסות מים ו-<250 ml> חלב", shown("מוסיפים 1 1/2 כוסות מים ו-250 ml חלב"))
        assertEquals("<2-3 cups> מים", shown("2-3 cups מים"))
        assertEquals("Bake at 180 °C for 40 min", shown("Bake at 180 °C for 40 min"))
        assertEquals("", shown(""))
        val english = AnnotatedString("Add 2 cups flour")
        assertSame(english, AmountsInOrder.filter(english).text)
    }

    @Test
    fun theCursorDoesNotNoticeTheMarks() {
        val text = "מוסיפים 1 1/2 כוסות מים ו-250 ml חלב, אופים ב-180 °C"
        val transformed = AmountsInOrder.filter(AnnotatedString(text))
        val mapping = transformed.offsetMapping
        var last = -1
        for (at in 0..text.length) {
            val there = mapping.originalToTransformed(at)
            assertTrue("always forward", there > last)
            assertEquals("there and back", at, mapping.transformedToOriginal(there))
            if (at < text.length) assertEquals("the same letter", text[at], transformed.text.text.substring(there).first { it != '\u2066' && it != '\u2069' })
            last = there
        }
        assertEquals(transformed.text.length, last)
        assertTrue((0..transformed.text.length).all { mapping.transformedToOriginal(it) in 0..text.length })
    }

    @Test
    fun plainSentences() = assertEquals("\u20661 1/2 cups\u2069 מים", inOrder("1 1/2 cups מים"))
}
