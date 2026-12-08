package com.sbf.lightspeed.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SearchMathEvaluatorTest {

    @Test
    fun evaluatesPrecedenceParenthesesPowersAndPostfixPercent() {
        assertEquals("14", SearchMathEvaluator.evaluate("2 + 3 * 4"))
        assertEquals("20", SearchMathEvaluator.evaluate("(2 + 3) * 4"))
        assertEquals("512", SearchMathEvaluator.evaluate("2^3^2"))
        assertEquals("18", SearchMathEvaluator.evaluate("2 * 3 ^ 2"))
        assertEquals("30", SearchMathEvaluator.evaluate("200 * 15%"))
        assertEquals("5.1", SearchMathEvaluator.evaluate("10% + 5"))
    }

    @Test
    fun normalizesUnicodeOperatorsAndDecimalComma() {
        assertEquals("15", SearchMathEvaluator.evaluate("6 × 2,5"))
        assertEquals("4.5", SearchMathEvaluator.evaluate("9 ÷ 2"))
        assertEquals("-6", SearchMathEvaluator.evaluate("-(2 + 4)"))
    }

    @Test
    fun formatsCleanDecimalsAndRejectsInvalidOrZeroDivision() {
        assertEquals("0.3", SearchMathEvaluator.evaluate("0.1 + 0.2"))
        assertNull(SearchMathEvaluator.evaluate("5 / 0"))
        assertNull(SearchMathEvaluator.evaluate("42"))
        assertNull(SearchMathEvaluator.evaluate("-5"))
        assertNull(SearchMathEvaluator.evaluate("abc + 1"))
        assertNull(SearchMathEvaluator.evaluate("2 + * 3"))
    }
}
