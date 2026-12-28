package com.sbf.lightspeed.system

/**
 * Pure-Kotlin Recents task card matching and selection logic for [RecentsFallbackCloser].
 *
 * Handles OEM Recents formatting differences on Samsung One UI (e.g. "YouTube, Not locked",
 * "YouTube, Button", bottom dock/suggested-app icons sharing the app name) and Infinix XOS
 * (Transsion Launcher cards that may omit ACTION_DISMISS and require an upward swipe gesture).
 */
internal object RecentsCardMatcher {

    enum class MatchQuality {
        NONE,
        OEM_QUALIFIED,
        EXACT
    }

    data class NodeCandidate(
        val index: Int,
        val text: String?,
        val contentDescription: String?,
        val dismissTargetKey: Int?, // Unique key of self or ancestor exposing a dismiss action
        val boundsLeft: Int,
        val boundsTop: Int,
        val boundsRight: Int,
        val boundsBottom: Int,
        val isVisibleToUser: Boolean = true,
        val cardBoundsLeft: Int = boundsLeft,
        val cardBoundsTop: Int = boundsTop,
        val cardBoundsRight: Int = boundsRight,
        val cardBoundsBottom: Int = boundsBottom
    ) {
        val width: Int get() = (boundsRight - boundsLeft).coerceAtLeast(0)
        val height: Int get() = (boundsBottom - boundsTop).coerceAtLeast(0)
        val area: Long get() = width.toLong() * height.toLong()
        val centerX: Int get() = boundsLeft + width / 2
        val centerY: Int get() = boundsTop + height / 2

        val cardWidth: Int get() = (cardBoundsRight - cardBoundsLeft).coerceAtLeast(0)
        val cardHeight: Int get() = (cardBoundsBottom - cardBoundsTop).coerceAtLeast(0)
        val cardArea: Long get() = cardWidth.toLong() * cardHeight.toLong()
        val cardCenterX: Int get() = cardBoundsLeft + cardWidth / 2
        val cardCenterY: Int get() = cardBoundsTop + cardHeight / 2
    }

    sealed class Selection {
        data class DismissActionTarget(val dismissTargetKey: Int, val candidateIndex: Int) : Selection()
        data class SwipeUpCardTarget(val candidateIndex: Int, val centerX: Int, val centerY: Int, val cardTop: Int, val cardHeight: Int) : Selection()
        data class Ambiguous(val reason: String) : Selection()
        data class NotFound(val reason: String) : Selection()
    }

    private val QUALIFIED_SEPARATORS = charArrayOf(',', '،', ' ', '\n', ':', '-', '·', '|', '(', '[')

    fun matchLabel(targetLabel: String, rawCandidate: String?): MatchQuality {
        val label = targetLabel.trim()
        val candidate = rawCandidate?.trim()
        if (label.isEmpty() || candidate.isNullOrEmpty()) return MatchQuality.NONE
        if (candidate.equals(label, ignoreCase = true)) return MatchQuality.EXACT

        val candLower = candidate.lowercase()
        val labelLower = label.lowercase()

        // Samsung One UI / Infinix XOS: "YouTube, Not locked", "YouTube, Button", "YouTube\nUnlocked",
        // "YouTube، غير مقفل"
        if (candLower.startsWith(labelLower) && candLower.length > labelLower.length) {
            val nextChar = candLower[labelLower.length]
            if (nextChar in QUALIFIED_SEPARATORS) {
                return MatchQuality.OEM_QUALIFIED
            }
        }

        // Prefix action format: "Close YouTube", "Dismiss YouTube", "Remove YouTube"
        if (candLower.endsWith(labelLower) && candLower.length > labelLower.length) {
            val prevChar = candLower[candLower.length - labelLower.length - 1]
            if (prevChar in QUALIFIED_SEPARATORS) {
                return MatchQuality.OEM_QUALIFIED
            }
        }

        return MatchQuality.NONE
    }

    fun selectTarget(
        candidates: List<NodeCandidate>,
        targetLabel: String,
        screenWidth: Int,
        screenHeight: Int
    ): Selection {
        val label = targetLabel.trim()
        if (label.isEmpty() || candidates.isEmpty()) {
            return Selection.NotFound("No matching card found in Recents")
        }

        val scored = candidates.mapNotNull { c ->
            val qText = matchLabel(label, c.text)
            val qDesc = matchLabel(label, c.contentDescription)
            val best = if (qText.ordinal >= qDesc.ordinal) qText else qDesc
            if (best == MatchQuality.NONE) null else c to best
        }

        if (scored.isEmpty()) {
            return Selection.NotFound("No matching card found in Recents")
        }

        // 1. Prefer nodes with a dismissable self/ancestor (ACTION_DISMISS or close/dismiss/remove).
        // Non-dismissable dock / taskbar / suggested-app icons with the same label are ignored
        // whenever a dismissable Recents card is present.
        val dismissableByKey = LinkedHashMap<Int, Pair<NodeCandidate, MatchQuality>>()
        for ((cand, quality) in scored) {
            val key = cand.dismissTargetKey ?: continue
            val existing = dismissableByKey[key]
            if (existing == null || quality.ordinal > existing.second.ordinal || cand.area > existing.first.area) {
                dismissableByKey[key] = cand to quality
            }
        }

        if (dismissableByKey.size == 1) {
            val (key, pair) = dismissableByKey.entries.first()
            return Selection.DismissActionTarget(dismissTargetKey = key, candidateIndex = pair.first.index)
        }
        if (dismissableByKey.size > 1) {
            val exactOnly = dismissableByKey.filterValues { it.second == MatchQuality.EXACT }
            if (exactOnly.size == 1) {
                val (key, pair) = exactOnly.entries.first()
                return Selection.DismissActionTarget(dismissTargetKey = key, candidateIndex = pair.first.index)
            }
            // Pick the largest card-sized match if one clearly dominates (e.g. main card vs small header)
            val sortedByArea = dismissableByKey.entries.sortedByDescending { it.value.first.area }
            val top = sortedByArea[0]
            val second = sortedByArea[1]
            if (top.value.first.area > 0L && top.value.first.area >= second.value.first.area * 2L) {
                return Selection.DismissActionTarget(dismissTargetKey = top.key, candidateIndex = top.value.first.index)
            }
            return Selection.Ambiguous("Multiple distinct cards (${dismissableByKey.size}) found matching $label")
        }

        // 2. Swipe-up fallback for OEM Recents (Samsung One UI / Infinix XOS) that expose the
        // matching card or header node without ACTION_DISMISS.
        val minCardW = (screenWidth * 0.22f).toInt().coerceAtLeast(1)
        val minCardH = (screenHeight * 0.18f).toInt().coerceAtLeast(1)
        val swipeableCards = scored
            .filter { (c, _) -> c.isVisibleToUser && c.cardWidth >= minCardW && c.cardHeight >= minCardH }
            .sortedWith(
                compareByDescending<Pair<NodeCandidate, MatchQuality>> { it.second.ordinal }
                    .thenByDescending { it.first.cardArea }
            )

        val bestSwipeCard = swipeableCards.firstOrNull()?.first
        if (bestSwipeCard != null) {
            return Selection.SwipeUpCardTarget(
                candidateIndex = bestSwipeCard.index,
                centerX = bestSwipeCard.cardCenterX.coerceIn((screenWidth * 0.12f).toInt(), (screenWidth * 0.88f).toInt()),
                centerY = bestSwipeCard.cardCenterY.coerceIn((screenHeight * 0.25f).toInt(), (screenHeight * 0.78f).toInt()),
                cardTop = bestSwipeCard.cardBoundsTop,
                cardHeight = bestSwipeCard.cardHeight
            )
        }

        // 3. Header-only fallback for OEM Recents (e.g. Infinix XOSLauncher on Android 16) that
        // expose only a small TextView header ("Brawl Stars", dismiss=false) above an untitled
        // task thumbnail surface. Exclude bottom dock/suggested-app icons (top >= 72% screenH)
        // and swipe up from the card thumbnail body directly below the matched header.
        val maxHeaderTop = (screenHeight * 0.72f).toInt()
        val screenCenterX = screenWidth / 2
        val headerMatches = scored
            .filter { (c, _) ->
                c.isVisibleToUser &&
                    c.width > 0 &&
                    c.height > 0 &&
                    c.boundsTop >= 0 &&
                    c.boundsTop < maxHeaderTop &&
                    c.boundsRight > 0 &&
                    c.boundsLeft < screenWidth
            }
            .sortedWith(
                compareByDescending<Pair<NodeCandidate, MatchQuality>> { it.second.ordinal }
                    .thenBy { kotlin.math.abs(it.first.centerX - screenCenterX) }
                    .thenByDescending { it.first.area }
            )

        val bestHeader = headerMatches.firstOrNull()?.first
        if (bestHeader != null) {
            val swipeX = bestHeader.centerX.coerceIn((screenWidth * 0.15f).toInt(), (screenWidth * 0.85f).toInt())
            val swipeY = (bestHeader.boundsBottom + (screenHeight * 0.18f).toInt())
                .coerceIn((screenHeight * 0.30f).toInt(), (screenHeight * 0.72f).toInt())
            val estCardH = (screenHeight * 0.42f).toInt().coerceAtLeast(minCardH)
            return Selection.SwipeUpCardTarget(
                candidateIndex = bestHeader.index,
                centerX = swipeX,
                centerY = swipeY,
                cardTop = bestHeader.boundsTop,
                cardHeight = estCardH
            )
        }

        return Selection.NotFound("Matching node for $label found, but ancestor exposes no dismiss action")
    }
}
