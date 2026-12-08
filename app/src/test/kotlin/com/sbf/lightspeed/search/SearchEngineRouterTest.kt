package com.sbf.lightspeed.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchEngineRouterTest {

    private val wiki = SearchEngine(
        id = "wiki",
        name = "Wikipedia",
        aliases = listOf("wk", "wiki"),
        urlTemplate = "https://en.wikipedia.org/wiki/Special:Search?search={q}",
        categoryId = "reference"
    )

    private val ddg = SearchEngine(
        id = "ddg",
        name = "DuckDuckGo",
        aliases = listOf("ddg", "d"),
        urlTemplate = "https://duckduckgo.com/?q={q}",
        categoryId = "web"
    )

    private val github = SearchEngine(
        id = "gh",
        name = "GitHub",
        aliases = listOf("gh"),
        urlTemplate = "https://github.com/search?q={q}",
        categoryId = "code"
    )

    private val catalog = listOf(wiki, ddg, github)

    @Test
    fun emptyOrLeadingSpaceDoesNotRoute() {
        val empty = SearchEngineRouter.route("", catalog)
        assertNull(empty.lockedEngine)
        assertNull(empty.speculativeEngine)
        assertEquals("", empty.query)

        val spaces = SearchEngineRouter.route("   ", catalog)
        assertNull(spaces.lockedEngine)
        assertNull(spaces.speculativeEngine)
        assertEquals("   ", spaces.query)
    }

    @Test
    fun leadingAliasWithSpaceLocksEngineAndStripsPrefix() {
        val route = SearchEngineRouter.route("WK   mars rover", catalog)
        assertEquals(wiki, route.lockedEngine)
        assertEquals("mars rover", route.query)
        assertNull(route.speculativeEngine)
    }

    @Test
    fun leadingAliasWithTrailingSpaceLocksWithEmptyQuery() {
        val route = SearchEngineRouter.route("gh ", catalog)
        assertEquals(github, route.lockedEngine)
        assertEquals("", route.query)
        assertNull(route.speculativeEngine)
    }

    @Test
    fun trailingTwoToThreeCharAliasLocksAndStripsSuffix() {
        val route = SearchEngineRouter.route("kotlin coroutines   ddg", catalog)
        assertEquals(ddg, route.lockedEngine)
        assertEquals("kotlin coroutines", route.query)
        assertNull(route.speculativeEngine)

        // Single-char aliases do not suffix-lock (below SUFFIX_MIN = 2)
        val singleChar = SearchEngineRouter.route("kotlin d", catalog)
        assertNull(singleChar.lockedEngine)
        assertEquals("kotlin d", singleChar.query)
        assertNull(singleChar.speculativeEngine)
    }

    @Test
    fun trailingWordAboveSuffixMaxDoesNotLock() {
        val route = SearchEngineRouter.route("mars wiki", catalog)
        assertNull(route.lockedEngine)
        assertEquals("mars wiki", route.query)
        assertNull(route.speculativeEngine)
    }

    @Test
    fun loneFirstTokenWithinThreeCharsProducesSpeculativeHintWithoutLocking() {
        val partial = SearchEngineRouter.route("w", catalog)
        assertNull(partial.lockedEngine)
        assertEquals(wiki, partial.speculativeEngine)
        assertEquals("w", partial.query)

        val exactShort = SearchEngineRouter.route("wk", catalog)
        assertNull(exactShort.lockedEngine)
        assertEquals(wiki, exactShort.speculativeEngine)
        assertEquals("wk", exactShort.query)

        val fourChars = SearchEngineRouter.route("wiki", catalog)
        assertNull(fourChars.lockedEngine)
        assertNull(fourChars.speculativeEngine)
        assertEquals("wiki", fourChars.query)
    }
}
