package com.example.jarvis.core

import org.json.JSONObject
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
import kotlin.random.Random

/**
 * Pure-Kotlin sandboxed interpreter for user-approved Jarvis self-programmed tools.
 * Supports a safe JavaScript-like subset (let/const/var, if/else, arithmetic, comparisons,
 * strings, template literals, Math.*, return) with zero network, filesystem, reflection,
 * or dynamic bytecode execution (strictly Google Play policy compliant).
 */
object SafeScriptSandbox {
    private const val MAX_STEPS = 2_000

    fun execute(code: String, inputsJson: String): Result<String> = runCatching {
        val inputs = mutableMapOf<String, Any?>()
        if (inputsJson.isNotBlank()) {
            runCatching {
                val obj = JSONObject(inputsJson)
                obj.keys().forEach { key ->
                    val v = obj.opt(key)
                    inputs[key] = when (v) {
                        is Number -> v.toDouble()
                        is Boolean -> v
                        JSONObject.NULL, null -> null
                        else -> v.toString()
                    }
                }
            }
        }
        val env = mutableMapOf<String, Any?>("input" to inputs)
        // Expose inputs directly as convenience variables too if not reserved
        inputs.forEach { (k, v) -> env.putIfAbsent(k, v) }

        val cleaned = stripComments(code)
            .replace(Regex("""^\s*function\s+\w+\s*\([^)]*\)\s*\{"""), "")
            .let { src ->
                if (Regex("""^\s*function\s+\w+""").containsMatchIn(stripComments(code)) && src.trimEnd().endsWith("}")) {
                    src.trimEnd().dropLast(1)
                } else {
                    src
                }
            }

        val tokens = tokenize(cleaned)
        val runner = Interpreter(tokens, env)
        val outcome = runner.executeBlock(stopAtBrace = false)
        formatOutput(outcome.value)
    }

    private fun formatOutput(value: Any?): String = when (value) {
        null -> "Done (no return value)"
        is Double -> SafeMathEvaluator.format(value)
        is Boolean -> if (value) "true" else "false"
        is Map<*, *> -> JSONObject(value.entries.associate { it.key.toString() to it.value }).toString(2)
        else -> value.toString()
    }

    private fun stripComments(src: String): String {
        val sb = StringBuilder()
        var i = 0
        var inStr: Char? = null
        while (i < src.length) {
            val c = src[i]
            if (inStr != null) {
                sb.append(c)
                if (c == '\\' && i + 1 < src.length) {
                    sb.append(src[++i])
                } else if (c == inStr) {
                    inStr = null
                }
                i++
            } else if (c == '"' || c == '\'' || c == '`') {
                inStr = c
                sb.append(c)
                i++
            } else if (c == '/' && i + 1 < src.length && src[i + 1] == '/') {
                while (i < src.length && src[i] != '\n') i++
            } else if (c == '/' && i + 1 < src.length && src[i + 1] == '*') {
                i += 2
                while (i + 1 < src.length && !(src[i] == '*' && src[i + 1] == '/')) i++
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private enum class TokenType { NUMBER, STRING, TEMPLATE, IDENT, OP, EOF }
    private data class Token(val type: TokenType, val text: String)

    private fun tokenize(src: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < src.length) {
            val c = src[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || (c == '.' && i + 1 < src.length && src[i + 1].isDigit()) -> {
                    val start = i
                    while (i < src.length && (src[i].isDigit() || src[i] == '.')) i++
                    tokens.add(Token(TokenType.NUMBER, src.substring(start, i)))
                }
                c == '"' || c == '\'' -> {
                    val quote = c
                    i++
                    val sb = StringBuilder()
                    while (i < src.length && src[i] != quote) {
                        if (src[i] == '\\' && i + 1 < src.length) {
                            sb.append(
                                when (val esc = src[++i]) {
                                    'n' -> '\n'
                                    't' -> '\t'
                                    else -> esc
                                }
                            )
                        } else {
                            sb.append(src[i])
                        }
                        i++
                    }
                    if (i < src.length) i++
                    tokens.add(Token(TokenType.STRING, sb.toString()))
                }
                c == '`' -> {
                    i++
                    val sb = StringBuilder()
                    while (i < src.length && src[i] != '`') {
                        if (src[i] == '\\' && i + 1 < src.length) {
                            sb.append(src[++i])
                        } else {
                            sb.append(src[i])
                        }
                        i++
                    }
                    if (i < src.length) i++
                    tokens.add(Token(TokenType.TEMPLATE, sb.toString()))
                }
                c.isLetter() || c == '_' || c == '$' -> {
                    val start = i
                    while (i < src.length && (src[i].isLetterOrDigit() || src[i] == '_' || src[i] == '$')) i++
                    tokens.add(Token(TokenType.IDENT, src.substring(start, i)))
                }
                else -> {
                    val three = if (i + 3 <= src.length) src.substring(i, i + 3) else ""
                    val two = if (i + 2 <= src.length) src.substring(i, i + 2) else ""
                    when {
                        three in listOf("===", "!==") -> {
                            tokens.add(Token(TokenType.OP, three)); i += 3
                        }
                        two in listOf("==", "!=", "<=", ">=", "&&", "||") -> {
                            tokens.add(Token(TokenType.OP, two)); i += 2
                        }
                        else -> {
                            tokens.add(Token(TokenType.OP, c.toString())); i++
                        }
                    }
                }
            }
        }
        tokens.add(Token(TokenType.EOF, ""))
        return tokens
    }

    private data class ExecResult(val returned: Boolean, val value: Any?)

    private class Interpreter(
        private val tokens: List<Token>,
        private val env: MutableMap<String, Any?>,
    ) {
        private var pos = 0
        private var steps = 0

        private fun tick() {
            if (++steps > MAX_STEPS) throw IllegalStateException("Execution budget exceeded.")
        }

        private fun peek(): Token = tokens.getOrElse(pos) { Token(TokenType.EOF, "") }
        private fun next(): Token = peek().also { if (pos < tokens.size) pos++ }

        private fun matchOp(op: String): Boolean {
            if (peek().type == TokenType.OP && peek().text == op) {
                pos++; return true
            }
            return false
        }

        private fun matchIdent(id: String): Boolean {
            if (peek().type == TokenType.IDENT && peek().text == id) {
                pos++; return true
            }
            return false
        }

        fun executeBlock(stopAtBrace: Boolean): ExecResult {
            var last: Any? = null
            while (peek().type != TokenType.EOF) {
                tick()
                if (stopAtBrace && peek().type == TokenType.OP && peek().text == "}") {
                    pos++
                    return ExecResult(false, last)
                }
                if (matchOp(";")) continue
                val res = executeStatement()
                if (res.returned) return res
                last = res.value
            }
            return ExecResult(false, last)
        }

        private fun skipBlockOrStatement() {
            if (matchOp("{")) {
                var depth = 1
                while (depth > 0 && peek().type != TokenType.EOF) {
                    val t = next()
                    if (t.type == TokenType.OP && t.text == "{") depth++
                    if (t.type == TokenType.OP && t.text == "}") depth--
                }
            } else {
                while (peek().type != TokenType.EOF && !(peek().type == TokenType.OP && peek().text == ";")) {
                    next()
                }
                matchOp(";")
            }
        }

        private fun executeStatement(): ExecResult {
            tick()
            if (matchOp("{")) return executeBlock(stopAtBrace = true)

            if (matchIdent("return")) {
                if (peek().type == TokenType.OP && (peek().text == ";" || peek().text == "}")) {
                    matchOp(";")
                    return ExecResult(true, null)
                }
                val v = parseTernary()
                matchOp(";")
                return ExecResult(true, v)
            }

            if (matchIdent("let") || matchIdent("const") || matchIdent("var")) {
                val name = next().text
                val value = if (matchOp("=")) parseTernary() else null
                env[name] = value
                matchOp(";")
                return ExecResult(false, value)
            }

            if (matchIdent("if")) {
                if (!matchOp("(")) throw IllegalArgumentException("Expected '(' after if.")
                val cond = isTruthy(parseTernary())
                if (!matchOp(")")) throw IllegalArgumentException("Expected ')' after condition.")
                var result = ExecResult(false, null)
                if (cond) {
                    result = if (matchOp("{")) executeBlock(true) else executeStatement()
                    if (result.returned) return result
                    if (matchIdent("else")) skipBlockOrStatement()
                } else {
                    skipBlockOrStatement()
                    if (matchIdent("else")) {
                        result = if (matchOp("{")) executeBlock(true) else executeStatement()
                        if (result.returned) return result
                    }
                }
                return result
            }

            // Assignment check: ident = expr
            if (peek().type == TokenType.IDENT && tokens.getOrNull(pos + 1)?.let { it.type == TokenType.OP && it.text == "=" } == true) {
                val name = next().text
                next() // '='
                val value = parseTernary()
                env[name] = value
                matchOp(";")
                return ExecResult(false, value)
            }

            val v = parseTernary()
            matchOp(";")
            return ExecResult(false, v)
        }

        private fun parseTernary(): Any? {
            val cond = parseOr()
            if (matchOp("?")) {
                val whenTrue = parseTernary()
                if (!matchOp(":")) throw IllegalArgumentException("Expected ':' in ternary expression.")
                val whenFalse = parseTernary()
                return if (isTruthy(cond)) whenTrue else whenFalse
            }
            return cond
        }

        private fun parseOr(): Any? {
            var left = parseAnd()
            while (matchOp("||")) {
                val right = parseAnd()
                left = if (isTruthy(left)) left else right
            }
            return left
        }

        private fun parseAnd(): Any? {
            var left = parseEquality()
            while (matchOp("&&")) {
                val right = parseEquality()
                left = if (isTruthy(left)) right else left
            }
            return left
        }

        private fun parseEquality(): Any? {
            var left = parseCompare()
            while (true) {
                left = when {
                    matchOp("===") || matchOp("==") -> valuesEqual(left, parseCompare())
                    matchOp("!==") || matchOp("!=") -> !valuesEqual(left, parseCompare())
                    else -> return left
                }
            }
        }

        private fun parseCompare(): Any? {
            var left = parseAdd()
            while (true) {
                left = when {
                    matchOp("<=") -> toNum(left) <= toNum(parseAdd())
                    matchOp(">=") -> toNum(left) >= toNum(parseAdd())
                    matchOp("<") -> toNum(left) < toNum(parseAdd())
                    matchOp(">") -> toNum(left) > toNum(parseAdd())
                    else -> return left
                }
            }
        }

        private fun parseAdd(): Any? {
            var left = parseMul()
            while (true) {
                left = when {
                    matchOp("+") -> {
                        val right = parseMul()
                        if (left is String || right is String) {
                            "${stringify(left)}${stringify(right)}"
                        } else {
                            toNum(left) + toNum(right)
                        }
                    }
                    matchOp("-") -> toNum(left) - toNum(parseMul())
                    else -> return left
                }
            }
        }

        private fun parseMul(): Any? {
            var left = parseUnary()
            while (true) {
                left = when {
                    matchOp("*") -> toNum(left) * toNum(parseUnary())
                    matchOp("/") -> {
                        val d = toNum(parseUnary())
                        if (d == 0.0) throw ArithmeticException("Division by zero.")
                        toNum(left) / d
                    }
                    matchOp("%") -> toNum(left) % toNum(parseUnary())
                    else -> return left
                }
            }
        }

        private fun parseUnary(): Any? = when {
            matchOp("!") -> !isTruthy(parseUnary())
            matchOp("-") -> -toNum(parseUnary())
            matchOp("+") -> toNum(parseUnary())
            else -> parsePostfix()
        }

        private fun parsePostfix(): Any? {
            var value = parsePrimary()
            while (true) {
                if (matchOp(".")) {
                    val member = next().text
                    if (matchOp("(")) {
                        val args = parseArgs()
                        value = callMethod(value, member, args)
                    } else {
                        value = getProperty(value, member)
                    }
                } else if (matchOp("[")) {
                    val key = parseTernary()
                    if (!matchOp("]")) throw IllegalArgumentException("Expected ']'.")
                    value = when (value) {
                        is Map<*, *> -> value[stringify(key)]
                        is List<*> -> value.getOrNull(toNum(key).toInt())
                        is String -> value.getOrNull(toNum(key).toInt())?.toString()
                        else -> null
                    }
                } else {
                    break
                }
            }
            return value
        }

        private fun parseArgs(): List<Any?> {
            val args = mutableListOf<Any?>()
            if (!matchOp(")")) {
                do {
                    args.add(parseTernary())
                } while (matchOp(","))
                if (!matchOp(")")) throw IllegalArgumentException("Expected ')'.")
            }
            return args
        }

        private fun parsePrimary(): Any? {
            tick()
            val tok = peek()
            return when {
                tok.type == TokenType.NUMBER -> {
                    next(); tok.text.toDouble()
                }
                tok.type == TokenType.STRING -> {
                    next(); tok.text
                }
                tok.type == TokenType.TEMPLATE -> {
                    next(); interpolateTemplate(tok.text)
                }
                matchOp("(") -> {
                    val inner = parseTernary()
                    if (!matchOp(")")) throw IllegalArgumentException("Expected ')'.")
                    inner
                }
                tok.type == TokenType.IDENT -> {
                    next()
                    when (tok.text) {
                        "true" -> true
                        "false" -> false
                        "null", "undefined" -> null
                        "Math" -> MathNamespace
                        "Number" -> if (matchOp("(")) toNum(parseArgs().firstOrNull()) else null
                        "String" -> if (matchOp("(")) stringify(parseArgs().firstOrNull()) else null
                        "Boolean" -> if (matchOp("(")) isTruthy(parseArgs().firstOrNull()) else null
                        "parseFloat" -> if (matchOp("(")) toNum(parseArgs().firstOrNull()) else null
                        "parseInt" -> if (matchOp("(")) toNum(parseArgs().firstOrNull()).toInt().toDouble() else null
                        else -> env[tok.text]
                    }
                }
                else -> throw IllegalArgumentException("Unexpected token '${tok.text}'.")
            }
        }

        private fun interpolateTemplate(raw: String): String {
            return Regex("""\$\{([^}]+)\}""").replace(raw) { match ->
                val exprCode = match.groupValues[1]
                val sub = Interpreter(tokenize(exprCode), env)
                stringify(sub.parseTernary())
            }
        }

        private fun getProperty(target: Any?, prop: String): Any? = when {
            target === MathNamespace -> when (prop) {
                "PI" -> Math.PI
                "E" -> Math.E
                else -> null
            }
            target is Map<*, *> -> target[prop]
            target is String && prop == "length" -> target.length.toDouble()
            target is List<*> && prop == "length" -> target.size.toDouble()
            else -> null
        }

        private fun callMethod(target: Any?, method: String, args: List<Any?>): Any? = when {
            target === MathNamespace -> when (method) {
                "round" -> round(toNum(args.firstOrNull()))
                "floor" -> floor(toNum(args.firstOrNull()))
                "ceil" -> ceil(toNum(args.firstOrNull()))
                "abs" -> abs(toNum(args.firstOrNull()))
                "sqrt" -> sqrt(toNum(args.firstOrNull()))
                "pow" -> toNum(args.getOrNull(0)).pow(toNum(args.getOrNull(1)))
                "min" -> args.minOfOrNull { toNum(it) } ?: 0.0
                "max" -> args.maxOfOrNull { toNum(it) } ?: 0.0
                "sin" -> sin(toNum(args.firstOrNull()))
                "cos" -> cos(toNum(args.firstOrNull()))
                "tan" -> tan(toNum(args.firstOrNull()))
                "log" -> ln(toNum(args.firstOrNull()))
                "log10" -> log10(toNum(args.firstOrNull()))
                "random" -> Random.nextDouble()
                else -> throw IllegalArgumentException("Unsupported Math.$method")
            }
            target is Double -> when (method) {
                "toFixed" -> {
                    val digits = toNum(args.firstOrNull()).toInt().coerceIn(0, 10)
                    String.format(java.util.Locale.US, "%.${digits}f", target)
                }
                "toString" -> stringify(target)
                else -> throw IllegalArgumentException("Unsupported number method '$method'")
            }
            target is String -> when (method) {
                "toUpperCase" -> target.uppercase()
                "toLowerCase" -> target.lowercase()
                "trim" -> target.trim()
                "includes" -> target.contains(stringify(args.firstOrNull()))
                "startsWith" -> target.startsWith(stringify(args.firstOrNull()))
                "endsWith" -> target.endsWith(stringify(args.firstOrNull()))
                "replace" -> target.replace(stringify(args.getOrNull(0)), stringify(args.getOrNull(1)))
                "split" -> target.split(stringify(args.firstOrNull()))
                else -> throw IllegalArgumentException("Unsupported string method '$method'")
            }
            target is List<*> -> when (method) {
                "join" -> target.joinToString(stringify(args.firstOrNull() ?: ",")) { stringify(it) }
                "includes" -> target.any { valuesEqual(it, args.firstOrNull()) }
                else -> throw IllegalArgumentException("Unsupported list method '$method'")
            }
            else -> throw IllegalArgumentException("Cannot call '$method' on $target")
        }

        private fun isTruthy(v: Any?): Boolean = when (v) {
            null -> false
            is Boolean -> v
            is Double -> v != 0.0 && !v.isNaN()
            is String -> v.isNotEmpty()
            else -> true
        }

        private fun toNum(v: Any?): Double = when (v) {
            is Double -> v
            is Number -> v.toDouble()
            is Boolean -> if (v) 1.0 else 0.0
            is String -> v.trim().toDoubleOrNull() ?: 0.0
            else -> 0.0
        }

        private fun stringify(v: Any?): String = when (v) {
            null -> ""
            is Double -> if (abs(v - round(v)) < 1e-10 && abs(v) < 1e15) round(v).toLong().toString() else v.toString()
            else -> v.toString()
        }

        private fun valuesEqual(a: Any?, b: Any?): Boolean = when {
            a == null && b == null -> true
            a is Double && b is Double -> abs(a - b) < 1e-9
            else -> stringify(a) == stringify(b)
        }
    }

    private object MathNamespace
}
