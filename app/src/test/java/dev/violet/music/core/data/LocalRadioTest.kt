package dev.violet.music.core.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalRadioTest {
    @Test
    fun startsWithTheSeedAndAvoidsDuplicateTracks() {
        assertEquals(
            listOf("seed", "related", "favourite", "added"),
            localRadioOrder("seed", listOf("related", "seed"), listOf("favourite", "related"), listOf("added")),
        )
    }

    @Test
    fun worksForEmptyAndLargeCatalogues() {
        assertEquals(emptyList<String>(), localRadioOrder(null))
        assertEquals(listOf("only"), localRadioOrder(null, listOf("only")))
        assertEquals(32, localRadioOrder(null, List(50) { "track-$it" }).size)
    }
}
