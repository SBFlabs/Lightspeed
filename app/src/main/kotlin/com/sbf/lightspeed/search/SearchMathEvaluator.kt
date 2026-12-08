package com.sbf.lightspeed.search

import java.math.BigDecimal
import java.math.MathContext
import kotlin.math.pow

/** Tiny dependency-free arithmetic evaluator: + - * / ^ % and parentheses. */
object SearchMathEvaluator {
    /** Returns the formatted result when [input] is a genuine expression (has an operator), else null. */
    fun evaluate(input: String): String? {
        val s = input.replace('×', '*').replace('÷', '/').replace(" ", "")
        if (s.length < 3 || !s.any { it.isDigit() }) return null
        if (!s.any { it in "+-*/^%" && !(it == '-' && s.indexOf(it) == 0) }) return null
        if (!s.all { it.isDigit() || it in "+-*/^%().," }) return null
        return try {
            val p = Parser(s.replace(',', '.'))
            val v = p.parseExpression()
            if (!p.atEnd() || v.isNaN() || v.isInfinite()) null else format(v)
        } catch (_: Exception) {
            null
        }
    }

    private fun format(v: Double): String {
        val bd = BigDecimal(v).round(MathContext(12)).stripTrailingZeros()
        return if (bd.scale() < 0) bd.setScale(0).toPlainString() else bd.toPlainString()
    }

    private class Parser(val s: String) {
        var i = 0
        fun atEnd() = i >= s.length
        fun parseExpression(): Double {
            var v = parseTerm()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i++]
                val r = parseTerm()
                v = if (op == '+') v + r else v - r
            }
            return v
        }
        fun parseTerm(): Double {
            var v = parsePower()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]
                val r = parsePower()
                v = if (op == '*') v * r else v / r
            }
            return v
        }
        fun parsePower(): Double {
            val base = parseUnary()
            return if (i < s.length && s[i] == '^') { i++; base.pow(parsePower()) } else base
        }
        fun parseUnary(): Double {
            if (i < s.length && s[i] == '-') { i++; return -parseUnary() }
            if (i < s.length && s[i] == '+') { i++; return parseUnary() }
            return parsePostfix()
        }
        fun parsePostfix(): Double {
            var v = parseAtom()
            while (i < s.length && s[i] == '%') { i++; v /= 100.0 }
            return v
        }
        fun parseAtom(): Double {
            if (i < s.length && s[i] == '(') {
                i++
                val v = parseExpression()
                require(i < s.length && s[i] == ')')
                i++
                return v
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            require(i > start)
            return s.substring(start, i).toDouble()
        }
    }
}
