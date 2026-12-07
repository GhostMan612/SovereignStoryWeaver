package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.EntityIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** M-07 gates: the entity extractor indexes multi-word names, first mention wins. */
class EntityIndexTest {

    @Test
    fun extractsMultiWordNamesWithFirstMentionOrder() {
        val facts = EntityIndex.extractEntities(
            listOf(
                0 to "Elena Voss arrived at the lighthouse archive.",
                4 to "Bram Hale had kept the archive since the harbour fire.",
                7 to "Elena Voss copied the tide tables into her notebook.",
                43 to "She introduced herself as Clementine Hale, the sister."
            )
        )
        assertEquals(3, facts.size)
        val byKey = facts.associateBy { it.entityKey }
        assertEquals("Elena Voss", byKey["elena voss"]!!.displayName)
        assertEquals(0, byKey["elena voss"]!!.sourceOrder)
        assertEquals("Bram Hale", byKey["bram hale"]!!.displayName)
        assertEquals(4, byKey["bram hale"]!!.sourceOrder)
        assertEquals("Clementine Hale", byKey["clementine hale"]!!.displayName)
        assertEquals(43, byKey["clementine hale"]!!.sourceOrder)
        // fact_text is the first-mention sentence.
        assertTrue(byKey["elena voss"]!!.factText.contains("lighthouse archive"))
    }

    @Test
    fun ignoresSingleCapitalisedWordsAndSentenceInitials() {
        val facts = EntityIndex.extractEntities(
            listOf(
                0 to "She hung her coat by the door.",
                1 to "Outside, the foghorn counted the minutes.",
                2 to "Tomas wrote that their mother had sold the orchard.",
                3 to "Every book on the third shelf faced backward."
            )
        )
        assertTrue("no multi-word names here", facts.isEmpty())
    }

    @Test
    fun emptyInputYieldsNoFacts() {
        assertTrue(EntityIndex.extractEntities(emptyList()).isEmpty())
    }
}
