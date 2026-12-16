package com.focus.launcher.ui.drawer

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/** A sum typed into the app search (issue 60): the sum as shown ("12 × 3") and its answer ("36"), which a tap copies. */
data class Calculation(val expression: String, val result: String)

/**
 * The query as a sum, or null when it is not one. A sum is digits, a decimal point, + - * / × ÷ %
 * and brackets, with at least two numbers and an operator between them: "12*3", "(2+3)×4",
 * "-5 + 2.5". A trailing "=" is allowed. "%" divides by a hundred ("15% × 80" = 12); after + or −
 * it is a share of what comes before, as on a pocket calculator ("80 − 25%" = 60).
 * Division by zero, a word, "5 % 3" or anything else it cannot read gives null: no answer rather
 * than a wrong one. Pure, no Android types: unit tested.
 */
fun calculate(query: String): Calculation? {
    val text = query.trim().removeSuffix("=").trimEnd()
    if (text.isEmpty() || text.length > MAX_LENGTH) return null
    // Most searches are names: one letter and it is not a sum.
    if (text.any { it !in SUM_CHARS && !it.isWhitespace() }) return null
    val tokens = tokenize(text) ?: return null
    if (tokens.count { it is Token.Num } < 2) return null
    val parser = Parser(tokens)
    val value = parser.parse() ?: return null
    if (parser.binaryOps == 0) return null
    return Calculation(display(tokens), format(value))
}

private const val MAX_LENGTH = 200
private const val SUM_CHARS = "0123456789.+-*/×÷%()−"
/** Working precision: exact for + − ×, 34 digits for ÷. */
private val WORKING = MathContext.DECIMAL128
/** What is shown: 15 significant digits, so 0.1 + 0.2 is 0.3 and 2 ÷ 3 ends in …667. */
private val SHOWN = MathContext(15, RoundingMode.HALF_UP)
private val PLAIN_MAX = BigDecimal("1e15")
private val PLAIN_MIN = BigDecimal("1e-9")
private val HUNDRED = BigDecimal(100)

private sealed interface Token {
    class Num(val text: String, val value: BigDecimal) : Token
    /** One of + - * / % ( ) (× ÷ − are read as * / -). */
    class Op(val op: Char) : Token
}

private fun tokenize(text: String): List<Token>? {
    val out = ArrayList<Token>()
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        when {
            ch.isWhitespace() -> i++
            ch in '0'..'9' || ch == '.' -> {
                val start = i
                while (i < text.length && (text[i] in '0'..'9' || text[i] == '.')) i++
                val digits = text.substring(start, i)
                if (digits.count { it == '.' } > 1 || digits.none { it in '0'..'9' }) return null
                out += Token.Num(digits, BigDecimal(digits))
            }
            else -> {
                out += Token.Op(
                    when (ch) {
                        '×' -> '*'
                        '÷' -> '/'
                        '−' -> '-'
                        else -> ch
                    },
                )
                i++
            }
        }
    }
    return out
}

/**
 * Recursive descent, usual precedence: sum := term (± term)*, term := unary (×÷ unary)*,
 * unary := ± unary | postfix, postfix := primary %*, primary := number | ( sum ).
 */
private class Parser(private val tokens: List<Token>) {
    private var at = 0
    /** Operators found between two operands; "-5" alone has none. */
    var binaryOps = 0
        private set

    /** A value, and whether it was written as a percentage ("25%"), for the pocket-calculator rule. */
    private class Value(val value: BigDecimal, val percent: Boolean = false)

    fun parse(): BigDecimal? {
        val v = sum() ?: return null
        return if (at == tokens.size) v.value else null
    }

    private fun peek(): Char? = (tokens.getOrNull(at) as? Token.Op)?.op

    private fun sum(): Value? {
        var left = term() ?: return null
        while (true) {
            val op = peek()
            if (op != '+' && op != '-') return left
            at++
            binaryOps++
            val right = term() ?: return null
            // "80 − 25%" takes 25 % of 80 off.
            val amount = if (right.percent) left.value.multiply(right.value, WORKING) else right.value
            left = Value(if (op == '+') left.value.add(amount, WORKING) else left.value.subtract(amount, WORKING))
        }
    }

    private fun term(): Value? {
        var left = unary() ?: return null
        while (true) {
            val op = peek()
            if (op != '*' && op != '/') return left
            at++
            binaryOps++
            val right = unary() ?: return null
            left = Value(
                if (op == '*') left.value.multiply(right.value, WORKING)
                else if (right.value.signum() == 0) return null // division by zero: no answer
                else left.value.divide(right.value, WORKING),
            )
        }
    }

    private fun unary(): Value? {
        val op = peek()
        if (op == '+' || op == '-') {
            at++
            val v = unary() ?: return null
            return if (op == '-') Value(v.value.negate(), v.percent) else v
        }
        return postfix()
    }

    private fun postfix(): Value? {
        var v = primary() ?: return null
        while (peek() == '%') {
            at++
            v = Value(v.value.divide(HUNDRED, WORKING), percent = true)
        }
        return v
    }

    private fun primary(): Value? {
        val token = tokens.getOrNull(at) ?: return null
        if (token is Token.Num) {
            at++
            return Value(token.value)
        }
        if (peek() != '(') return null
        at++
        val inside = sum() ?: return null
        if (peek() != ')') return null
        at++
        return Value(inside.value)
    }
}

/** The sum as typed, tidied: spaces around operators, × and ÷ for * and /. "12*3" → "12 × 3". */
private fun display(tokens: List<Token>): String = buildString {
    var prev: Token? = null
    for (t in tokens) {
        when (t) {
            is Token.Num -> append(t.text)
            is Token.Op -> when (t.op) {
                '(', ')', '%' -> append(t.op)
                else -> {
                    // A sign at the start, after an operator or after "(" belongs to the number: "-5", "3 × -4".
                    val sign = prev == null || (prev is Token.Op && prev.op != ')' && prev.op != '%')
                    val shown = when (t.op) {
                        '*' -> '×'
                        '/' -> '÷'
                        else -> t.op
                    }
                    if (sign) append(shown) else append(' ').append(shown).append(' ')
                }
            }
        }
        prev = t
    }
}

/** Up to 15 significant digits, no trailing zeros; very large or very small numbers as 1.5E+20. */
private fun format(value: BigDecimal): String {
    val shown = value.round(SHOWN).stripTrailingZeros()
    val size = shown.abs()
    return if (shown.signum() != 0 && (size >= PLAIN_MAX || size < PLAIN_MIN)) shown.toString() else shown.toPlainString()
}
