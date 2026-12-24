package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.RatingAxis
import org.junit.Assert.assertEquals
import org.junit.Test

class KitchenSenseTest {
    private fun more(ingredient: String, low: String, high: String) = KitchenSense.effect(RatingAxis("own", low, high), ingredient)

    /** What the cook asks after dinner tells which ingredient it is about, in either direction. */
    @Test
    fun questionsOfTheCookAreUnderstood() {
        assertEquals(1.0, more("brown sugar", "Not sweet enough", "Too sweet"), 0.0)
        assertEquals("asked the other way round", -1.0, more("sugar", "Too sweet", "Not sweet enough"), 0.0)
        assertEquals("only one side says it", 1.0, more("cayenne pepper", "Boring", "Way too spicy"), 0.0)
        assertEquals(1.0, more("lemon juice", "Flat", "Too sour"), 0.0)
        assertEquals("sugar hides it", -1.0, more("sugar", "Flat", "Too sour"), 0.0)
        assertEquals("by its own name", 1.0, more("garlic", "Too little garlic", "Too much garlic"), 0.0)
        assertEquals(-1.0, more("flour", "Too thick", "Too thin"), 0.0)
        assertEquals("no idea", 0.0, more("flour", "Falls apart", "Rubbery"), 0.0)
        assertEquals("has nothing to do with it", 0.0, more("flour", "Not sweet enough", "Too sweet"), 0.0)
    }

    @Test
    fun alsoInHebrew() {
        assertEquals(1.0, more("סוכר", "לא מתוק מספיק", "מתוק מדי"), 0.0)
        assertEquals(1.0, more("מיץ לימון", "לא חמוץ", "חמוץ מדי"), 0.0)
        assertEquals(1.0, more("שום", "מעט שום", "יותר מדי שום"), 0.0)
        assertEquals(0.0, more("קמח", "לא מתוק מספיק", "מתוק מדי"), 0.0)
    }
}
