package com.lioravrahami.souschef.ui.settings

import com.lioravrahami.souschef.core.chef.ClaudeTaskLink.Found
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeGuideTest {
    private val address = "https://api.anthropic.com/v1/claude_code/routines/trig_01ABCDEFGHJKLMNOPQRSTUVW/fire"
    private val otherAddress = "https://api.anthropic.com/v1/claude_code/routines/trig_01ZZZZZZZZZZZZZZZZZZZZZZ/fire"

    @Test
    fun theHalvesComeInAnyOrder() {
        assertEquals(Found(address, "t"), NOTHING_KNOWN.with(Found(null, "t")).with(Found(address, null)))
        assertEquals(Found(address, "t"), NOTHING_KNOWN.with(Found(address, null)).with(Found(null, "t")))
        assertEquals("a new token for the same task", Found(address, "new"), Found(address, "old").with(Found(null, "new")))
        assertEquals("pasted again", Found(address, "t"), Found(address, "t").with(Found(address, null)))
    }

    @Test
    fun aTokenNeverMovesToAnotherTask() {
        assertEquals(Found(otherAddress, null), Found(address, "t").with(Found(otherAddress, null)))
        assertEquals(Found(otherAddress, "new"), Found(address, "t").with(Found(otherAddress, "new")))
    }

    @Test
    fun theGuideGoesOnWithWhatIsMissing() {
        assertEquals(GuidePage.ADDRESS_OF_NEW, GuidePage.TOKEN_OF_NEW.goOn(Found(null, "t")))
        assertEquals(GuidePage.ADDRESS, GuidePage.TOKEN.goOn(Found(null, "t")))
        assertEquals("still no token", GuidePage.TOKEN_OF_NEW, GuidePage.TOKEN_OF_NEW.goOn(Found(address, null)))
        assertEquals("the token went with the other task", GuidePage.TOKEN, GuidePage.ADDRESS.goOn(Found(otherAddress, null)))
        assertEquals(GuidePage.HELLO, GuidePage.TOKEN.goOn(Found(address, "t")))
        assertEquals("a new phone has the settings, but not the secrets", GuidePage.TOKEN, GuidePage.HELLO.goOn(NOTHING_KNOWN))
        assertEquals("nothing to fetch yet", GuidePage.WRITE, GuidePage.WRITE.goOn(NOTHING_KNOWN))
    }

    @Test
    fun everyPageLeadsBackToTheFirst() {
        GuidePage.entries.forEach { page ->
            val way = generateSequence(page) { it.previous }.take(20).toList()
            assertEquals(GuidePage.OPEN, way.last())
            assertTrue("the steps only count down", way.zipWithNext().all { (a, b) -> a.step >= b.step })
        }
        assertNull(GuidePage.OPEN.previous)
        assertEquals(GuidePage.STEPS, GuidePage.entries.maxOf { it.step })
    }

    @Test
    fun starsComeInPairs() = GuidePage.entries.forEach { page ->
        page.words.points.forEach { point -> assertEquals(point, 0, point.count { it == '*' } % 2) }
    }

    @Test
    fun hintsNameWhatIsWanted() {
        assertTrue("token" in PasteHint.SOMETHING_ELSE.on(GuidePage.TOKEN))
        assertTrue("address" in PasteHint.SOMETHING_ELSE.on(GuidePage.ADDRESS_OF_NEW))
        assertEquals("Got the token! Now the address.", PasteHint.OTHER_HALF.on(GuidePage.ADDRESS))
    }
}
