package com.sbf.lightspeed.search

import java.net.URLEncoder

/** Result of routing raw input through prefix/suffix shortcuts. */
data class SearchRoute(
    /** Engine locked by a `w query` prefix or `query wk` suffix (null = none). */
    val lockedEngine: SearchEngine?,
    /** Query with the shortcut stripped. */
    val query: String,
    /** Engine the wheel should speculatively spin toward while the first token is still ambiguous. */
    val speculativeEngine: SearchEngine?
)

/** Pure routing logic for prefix/suffix triggers and speculative wheel targets (no Android deps). */
object SearchEngineRouter {
    private const val SUFFIX_MIN = 2
    private const val SUFFIX_MAX = 3

    fun route(input: String, engines: List<SearchEngine>): SearchRoute {
        if (input.isEmpty() || engines.isEmpty()) return SearchRoute(null, input, null)

        // Prefix: "<alias> <query>" locks on the space and strips the alias.
        val firstSpace = input.indexOf(' ')
        if (firstSpace > 0) {
            val token = input.substring(0, firstSpace)
            engines.firstOrNull { e -> e.aliases.any { it.equals(token, ignoreCase = true) } }?.let {
                return SearchRoute(it, input.substring(firstSpace + 1).trimStart(), null)
            }
        }

        // Suffix: "<query> <2-3 char alias>" locks while it is the final token.
        val lastSpace = input.lastIndexOf(' ')
        if (lastSpace > 0 && lastSpace < input.length - 1) {
            val token = input.substring(lastSpace + 1)
            if (token.length in SUFFIX_MIN..SUFFIX_MAX) {
                engines.firstOrNull { e -> e.aliases.any { it.length in SUFFIX_MIN..SUFFIX_MAX && it.equals(token, ignoreCase = true) } }?.let {
                    return SearchRoute(it, input.substring(0, lastSpace).trimEnd(), null)
                }
            }
        }

        // Speculative: a lone first token (no space yet) of 1-3 chars that prefixes an alias.
        if (firstSpace < 0 && input.length <= SUFFIX_MAX) {
            val spec = engines.firstOrNull { e -> e.aliases.any { it.startsWith(input, ignoreCase = true) } }
            return SearchRoute(null, input, spec)
        }
        return SearchRoute(null, input, null)
    }

    /**
     * Formats a user-configured Custom Tabs website or query template (`https://...` or `https://...{query}`).
     * Supports both `{query}` and `{q}` placeholders using pure JVM URL encoding.
     */
    fun buildCustomTabsUrl(template: String, query: String): String {
        val clean = template.trim()
        if (clean.isEmpty()) return ""
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        return clean
            .replace("{query}", encoded)
            .replace("{q}", encoded)
    }
}
