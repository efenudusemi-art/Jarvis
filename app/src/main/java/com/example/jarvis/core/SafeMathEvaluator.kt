package com.example.jarvis.core

import java.text.DecimalFormat
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

object SafeMathEvaluator {
    fun evaluate(rawExpression: String): Result<Double> = runCatching {
        val cleaned = rawExpression
            .replace("×", "*")
            .replace("÷", "/")
            .replace("−", "-")
            .replace(",", "")
            .replace("π", "pi")
            .trim()
        require(cleaned.isNotEmpty()) { "Empty expression." }
        val parser = Parser(cleaned)
        val result = parser.parseExpression()
        parser.skipWhitespace()
        if (!parser.isAtEnd()) {
            throw IllegalArgumentException("Unexpected token near '${cleaned.substring(parser.pos)}'")
        }
        if (result.isNaN() || result.isInfinite()) {
            throw IllegalArgumentException("Result is undefined or infinite.")
        }
        result
    }

    fun format(value: Double): String {
        val df = DecimalFormat("#,##0.######")
        return if (abs(value - round(value)) < 1e-10 && abs(value) < 1e15) {
            DecimalFormat("#,##0").format(round(value))
        } else {
            df.format(value)
        }
    }

    private class Parser(private val input: String) {
        var pos = 0

        fun isAtEnd(): Boolean = pos >= input.length

        fun skipWhitespace() {
            while (pos < input.length && input[pos].isWhitespace()) pos++
        }

        private fun consume(ch: Char): Boolean {
            skipWhitespace()
            if (pos < input.length && input[pos] == ch) {
                pos++
                return true
            }
            return false
        }

        fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                x = when {
                    consume('+') -> x + parseTerm()
                    consume('-') -> x - parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                x = when {
                    consume('*') -> x * parseFactor()
                    consume('/') -> {
                        val d = parseFactor()
                        if (d == 0.0) throw ArithmeticException("Division by zero.")
                        x / d
                    }
                    consume('%') -> x % parseFactor()
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (consume('+')) return parseFactor()
            if (consume('-')) return -parseFactor()
            var x = parsePrimary()
            if (consume('^')) {
                x = x.pow(parseFactor())
            }
            return x
        }

        private fun parsePrimary(): Double {
            skipWhitespace()
            if (consume('(')) {
                val inner = parseExpression()
                if (!consume(')')) throw IllegalArgumentException("Missing closing parenthesis.")
                return inner
            }
            if (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) {
                val start = pos
                while (pos < input.length && (input[pos].isDigit() || input[pos] == '.')) pos++
                return input.substring(start, pos).toDouble()
            }
            if (pos < input.length && (input[pos].isLetter() || input[pos] == '_')) {
                val start = pos
                while (pos < input.length && (input[pos].isLetterOrDigit() || input[pos] == '_')) pos++
                val name = input.substring(start, pos).lowercase()
                if (name == "pi") return Math.PI
                if (name == "e") return Math.E
                if (!consume('(')) throw IllegalArgumentException("Unknown identifier '$name'.")
                val args = mutableListOf<Double>()
                if (!consume(')')) {
                    do {
                        args.add(parseExpression())
                    } while (consume(','))
                    if (!consume(')')) throw IllegalArgumentException("Missing ')' after '$name'.")
                }
                return applyFunction(name, args)
            }
            throw IllegalArgumentException("Unexpected character at position $pos.")
        }

        private fun applyFunction(name: String, args: List<Double>): Double {
            val a = args.getOrNull(0) ?: throw IllegalArgumentException("Function '$name' requires an argument.")
            return when (name) {
                "sqrt" -> sqrt(a)
                "abs" -> abs(a)
                "sin" -> sin(a)
                "cos" -> cos(a)
                "tan" -> tan(a)
                "log", "log10" -> log10(a)
                "ln" -> ln(a)
                "floor" -> floor(a)
                "ceil" -> ceil(a)
                "round" -> round(a)
                "pow" -> a.pow(args.getOrElse(1) { throw IllegalArgumentException("pow requires 2 arguments.") })
                "min" -> min(a, args.getOrElse(1) { a })
                "max" -> max(a, args.getOrElse(1) { a })
                else -> throw IllegalArgumentException("Unsupported math function '$name'.")
            }
        }
    }
}
