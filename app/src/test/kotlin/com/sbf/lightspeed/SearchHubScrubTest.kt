package com.sbf.lightspeed

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHubScrubTest {

    @Test
    fun horizontalInwardScrubSelectsAgendaTasksAndNotesAcrossSteps() {
        val startFlankDist = 100f
        val stepPx = 44f * 3f // 132px at 3x density

        // Entry and slight outward drift stay on Tab 0 (Agenda)
        assertEquals(0, computeSearchHubScrubTabIndex(flankDistance = 80f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))
        assertEquals(0, computeSearchHubScrubTabIndex(flankDistance = 100f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))
        assertEquals(0, computeSearchHubScrubTabIndex(flankDistance = 231f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))

        // Crossing 1 step inward selects Tab 1 (Tasks)
        assertEquals(1, computeSearchHubScrubTabIndex(flankDistance = 232f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))
        assertEquals(1, computeSearchHubScrubTabIndex(flankDistance = 363f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))

        // Crossing 2 steps inward selects Tab 2 (Notes)
        assertEquals(2, computeSearchHubScrubTabIndex(flankDistance = 364f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))
        assertEquals(2, computeSearchHubScrubTabIndex(flankDistance = 495f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))

        // Crossing 3+ steps inward selects and clamps at Stop 3 (Quick Note)
        assertEquals(3, computeSearchHubScrubTabIndex(flankDistance = 496f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))
        assertEquals(3, computeSearchHubScrubTabIndex(flankDistance = 900f, scrubStartFlankDist = startFlankDist, stepPx = stepPx))
    }

    @Test
    fun zeroOrNegativeStepGuardsToDefaultAgendaTab() {
        assertEquals(0, computeSearchHubScrubTabIndex(flankDistance = 300f, scrubStartFlankDist = 100f, stepPx = 0f))
        assertEquals(0, computeSearchHubScrubTabIndex(flankDistance = 300f, scrubStartFlankDist = 100f, stepPx = -10f))
    }
}
