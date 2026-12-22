package dev.violet.music.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class CatalogueSearchKeyTest {
    @Test
    fun foldsCaseAccentsAndSpacingButKeepsLiteralPunctuation() {
        assertEquals("кино", catalogueSearchKey("КИНО"))
        assertEquals("beyonce live", catalogueSearchKey("  Beyoncé\u00a0Live  "))
        assertEquals("strasse", catalogueSearchKey("Straße"))
        assertEquals("100%_!", catalogueSearchKey("100％_!"))
    }

    @Test
    fun bestMatchPrefersWholeNamesThenPrefixes() {
        assertEquals(0, catalogueNameMatch("beyonce", "Beyoncé"))
        assertEquals(1, catalogueNameMatch("beyonce", "Beyoncé Live"))
        assertEquals(2, catalogueNameMatch("beyonce", "Live With Beyoncé"))
    }
}
