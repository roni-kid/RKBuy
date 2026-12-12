package com.rkbuy.flow

import android.content.Context
import java.math.BigDecimal

data class MenuStep(
    val match: String,
    val exclude: List<String> = emptyList(),
)

data class BundleOption(
    val match: String,
    val price: Double,
) {
    val priceDisplay: String
        get() = BigDecimal.valueOf(price).stripTrailingZeros().toPlainString()
}

data class AmountRange(
    val min: Double,
    val max: Double,
) {
    private val minDecimal: BigDecimal get() = BigDecimal.valueOf(min)
    private val maxDecimal: BigDecimal get() = BigDecimal.valueOf(max)

    val minDisplay: String get() = minDecimal.stripTrailingZeros().toPlainString()
    val maxDisplay: String get() = maxDecimal.stripTrailingZeros().toPlainString()

    /**
     * Validates a user-entered currency amount (digits with optional up to 2 decimal places)
     * against [min]..[max] inclusive. Returns the trimmed string if valid, or null otherwise.
     */
    fun validate(rawInput: String?): String? {
        val trimmed = rawInput?.trim().orEmpty()
        if (!AMOUNT_FORMAT_REGEX.matches(trimmed)) return null
        val value = trimmed.toBigDecimalOrNull() ?: return null
        if (value < minDecimal || value > maxDecimal) return null
        return trimmed
    }

    companion object {
        private val AMOUNT_FORMAT_REGEX = Regex("""^\d+(?:\.\d{1,2})?$""")
    }
}

data class PatternSet(
    val pin: List<String>,
    val success: List<String>,
    val failure: List<String>,
)

data class FlowDefinition(
    val id: String,
    val title: String,
    val dial: String,
    val steps: List<MenuStep>,
    val bundles: List<BundleOption> = emptyList(),
    val amountInput: AmountRange? = null,
    val include: List<String> = emptyList(),
    val exclude: List<String> = emptyList(),
    val payments: List<String>,
)

data class NetworkCatalog(
    val id: String,
    val flows: List<FlowDefinition>,
    val patterns: PatternSet,
    val paymentLabels: Map<String, String> = emptyMap(),
) {
    /** Generic display formatting from catalog key (no hardcoded carrier names). */
    val displayName: String
        get() = if (id.length <= 3) id.uppercase() else id.replaceFirstChar { it.uppercase() }
}

/**
 * Network-agnostic USSD flow catalog loaded from `assets/catalog.json` (Section 6 of the guide).
 *
 * Uses a self-contained RFC-8259 JSON parser so [parse] runs identically on Android and in pure
 * JVM JUnit tests without Android framework mocks.
 */
data class Catalog(
    val networks: Map<String, NetworkCatalog>,
) {
    val networkList: List<NetworkCatalog>
        get() = networks.values.toList()

    fun network(id: String): NetworkCatalog? = networks[id]

    /** Set of all USSD dial codes declared across every flow in the catalog. */
    val allowedDialCodes: Set<String> =
        networks.values.flatMap { net -> net.flows.map { it.dial } }.toSet()

    fun findFlow(networkId: String, flowId: String): Pair<NetworkCatalog, FlowDefinition>? {
        val net = networks[networkId] ?: return null
        val flow = net.flows.firstOrNull { it.id == flowId } ?: return null
        return net to flow
    }

    companion object {
        const val ASSET_FILE_NAME = "catalog.json"

        @Volatile
        private var cached: Catalog? = null

        fun loadFromAssets(context: Context, assetName: String = ASSET_FILE_NAME): Catalog {
            if (assetName == ASSET_FILE_NAME) {
                cached?.let { return it }
            }
            val json = context.applicationContext.assets.open(assetName)
                .bufferedReader(Charsets.UTF_8)
                .use { it.readText() }
            return parse(json).also {
                if (assetName == ASSET_FILE_NAME) {
                    cached = it
                }
            }
        }

        fun parse(json: String): Catalog {
            val root = SimpleJsonParser(json).parseRootObject()
            require(root.entries.isNotEmpty()) { "Catalog JSON must contain at least one network" }

            val networks = LinkedHashMap<String, NetworkCatalog>()
            for ((networkId, netVal) in root.entries) {
                val netObj = netVal.asObj("network '$networkId'")
                val flowsArr = netObj.requireArr("flows", "network '$networkId'")
                val flows = flowsArr.items.mapIndexed { idx, item ->
                    parseFlow(item.asObj("flow[$idx] of '$networkId'"), "$networkId.flows[$idx]")
                }
                val patternsObj = netObj.requireObj("patterns", "network '$networkId'")
                val patterns = PatternSet(
                    pin = patternsObj.requireStringList("pin", "$networkId.patterns"),
                    success = patternsObj.requireStringList("success", "$networkId.patterns"),
                    failure = patternsObj.requireStringList("failure", "$networkId.patterns"),
                )
                val paymentLabels = netObj.optStringMap("paymentLabels", "network '$networkId'")
                networks[networkId] = NetworkCatalog(
                    id = networkId,
                    flows = flows,
                    patterns = patterns,
                    paymentLabels = paymentLabels,
                )
            }
            return Catalog(networks = networks)
        }

        private fun parseFlow(obj: JVal.JObj, ctx: String): FlowDefinition {
            val id = obj.requireStr("id", ctx)
            val title = obj.requireStr("title", ctx)
            val dial = obj.requireStr("dial", ctx)
            require(dial.isNotBlank()) { "Blank dial code in $ctx" }

            val steps = obj.requireArr("steps", ctx).items.mapIndexed { idx, sVal ->
                val sObj = sVal.asObj("$ctx.steps[$idx]")
                MenuStep(
                    match = sObj.requireStr("match", "$ctx.steps[$idx]"),
                    exclude = sObj.optStringList("exclude", "$ctx.steps[$idx]"),
                )
            }

            val bundles = obj.optArr("bundles", ctx)?.items?.mapIndexed { idx, bVal ->
                val bObj = bVal.asObj("$ctx.bundles[$idx]")
                BundleOption(
                    match = bObj.requireStr("match", "$ctx.bundles[$idx]"),
                    price = bObj.requireDouble("price", "$ctx.bundles[$idx]"),
                )
            }.orEmpty()

            val amountInput = obj.optObj("amountInput", ctx)?.let { aObj ->
                val min = aObj.requireDouble("min", "$ctx.amountInput")
                val max = aObj.requireDouble("max", "$ctx.amountInput")
                require(min > 0.0 && max >= min) { "Invalid amountInput range [$min, $max] in $ctx" }
                AmountRange(min = min, max = max)
            }

            val include = obj.optStringList("include", ctx)
            val exclude = obj.optStringList("exclude", ctx)
            val payments = obj.requireStringList("payments", ctx)
            require(payments.isNotEmpty()) { "Flow '$id' in $ctx must declare at least one payment method" }

            return FlowDefinition(
                id = id,
                title = title,
                dial = dial,
                steps = steps,
                bundles = bundles,
                amountInput = amountInput,
                include = include,
                exclude = exclude,
                payments = payments,
            )
        }
    }
}

private sealed interface JVal {
    data class JObj(val entries: LinkedHashMap<String, JVal>) : JVal {
        fun requireStr(key: String, ctx: String): String =
            (entries[key] as? JStr)?.value
                ?: throw IllegalArgumentException("Expected string '$key' in $ctx")

        fun requireDouble(key: String, ctx: String): Double =
            (entries[key] as? JNum)?.value
                ?: throw IllegalArgumentException("Expected number '$key' in $ctx")

        fun requireObj(key: String, ctx: String): JObj =
            (entries[key] as? JObj)
                ?: throw IllegalArgumentException("Expected object '$key' in $ctx")

        fun optObj(key: String, ctx: String): JObj? {
            val v = entries[key] ?: return null
            return v as? JObj ?: throw IllegalArgumentException("Expected object '$key' in $ctx")
        }

        fun requireArr(key: String, ctx: String): JArr =
            (entries[key] as? JArr)
                ?: throw IllegalArgumentException("Expected array '$key' in $ctx")

        fun optArr(key: String, ctx: String): JArr? {
            val v = entries[key] ?: return null
            return v as? JArr ?: throw IllegalArgumentException("Expected array '$key' in $ctx")
        }

        fun requireStringList(key: String, ctx: String): List<String> =
            requireArr(key, ctx).toStringList("$ctx.$key")

        fun optStringList(key: String, ctx: String): List<String> =
            optArr(key, ctx)?.toStringList("$ctx.$key").orEmpty()

        fun optStringMap(key: String, ctx: String): Map<String, String> {
            val obj = optObj(key, ctx) ?: return emptyMap()
            val result = LinkedHashMap<String, String>()
            for ((k, v) in obj.entries) {
                val str = (v as? JStr)?.value
                    ?: throw IllegalArgumentException("Expected string value for '$k' in $ctx.$key")
                result[k] = str
            }
            return result
        }
    }

    data class JArr(val items: List<JVal>) : JVal {
        fun toStringList(ctx: String): List<String> = items.mapIndexed { idx, v ->
            (v as? JStr)?.value
                ?: throw IllegalArgumentException("Expected string at $ctx[$idx]")
        }
    }

    data class JStr(val value: String) : JVal
    data class JNum(val value: Double) : JVal
    data class JBool(val value: Boolean) : JVal
    data object JNull : JVal

    fun asObj(ctx: String): JObj =
        this as? JObj ?: throw IllegalArgumentException("Expected JSON object for $ctx")
}

private class SimpleJsonParser(private val src: String) {
    private var pos = 0

    fun parseRootObject(): JVal.JObj {
        skipWs()
        val obj = parseValue().asObj("root")
        skipWs()
        require(pos == src.length) { "Unexpected trailing characters at position $pos" }
        return obj
    }

    private fun parseValue(): JVal {
        skipWs()
        if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON at $pos")
        return when (src[pos]) {
            '{' -> parseObject()
            '[' -> parseArray()
            '"' -> JVal.JStr(parseString())
            't', 'f' -> parseBoolean()
            'n' -> parseNull()
            '-', in '0'..'9' -> parseNumber()
            else -> throw IllegalArgumentException("Unexpected character '${src[pos]}' at $pos")
        }
    }

    private fun parseObject(): JVal.JObj {
        expect('{')
        skipWs()
        val map = LinkedHashMap<String, JVal>()
        if (peek('}')) {
            pos++
            return JVal.JObj(map)
        }
        while (true) {
            skipWs()
            if (pos >= src.length || src[pos] != '"') {
                throw IllegalArgumentException("Expected string key at $pos")
            }
            val key = parseString()
            skipWs()
            expect(':')
            val value = parseValue()
            map[key] = value
            skipWs()
            when {
                peek(',') -> pos++
                peek('}') -> {
                    pos++
                    return JVal.JObj(map)
                }
                else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
            }
        }
    }

    private fun parseArray(): JVal.JArr {
        expect('[')
        skipWs()
        val list = mutableListOf<JVal>()
        if (peek(']')) {
            pos++
            return JVal.JArr(list)
        }
        while (true) {
            list.add(parseValue())
            skipWs()
            when {
                peek(',') -> pos++
                peek(']') -> {
                    pos++
                    return JVal.JArr(list)
                }
                else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
            }
        }
    }

    private fun parseString(): String {
        expect('"')
        val sb = StringBuilder()
        while (pos < src.length) {
            val c = src[pos++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    if (pos >= src.length) throw IllegalArgumentException("Unterminated escape at $pos")
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            require(pos + 4 <= src.length) { "Invalid unicode escape at $pos" }
                            val hex = src.substring(pos, pos + 4)
                            sb.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Invalid escape '\\$esc' at $pos")
                    }
                }
                else -> sb.append(c)
            }
        }
        throw IllegalArgumentException("Unterminated string literal")
    }

    private fun parseNumber(): JVal.JNum {
        val start = pos
        if (peek('-')) pos++
        while (pos < src.length && src[pos] in '0'..'9') pos++
        if (peek('.')) {
            pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
        }
        if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
            pos++
            if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
        }
        val token = src.substring(start, pos)
        val num = token.toDoubleOrNull()
            ?: throw IllegalArgumentException("Invalid number '$token' at $start")
        return JVal.JNum(num)
    }

    private fun parseBoolean(): JVal.JBool = when {
        src.startsWith("true", pos) -> {
            pos += 4
            JVal.JBool(true)
        }
        src.startsWith("false", pos) -> {
            pos += 5
            JVal.JBool(false)
        }
        else -> throw IllegalArgumentException("Invalid boolean literal at $pos")
    }

    private fun parseNull(): JVal.JNull {
        if (src.startsWith("null", pos)) {
            pos += 4
            return JVal.JNull
        }
        throw IllegalArgumentException("Invalid null literal at $pos")
    }

    private fun skipWs() {
        while (pos < src.length && src[pos].isWhitespace()) pos++
    }

    private fun peek(expected: Char): Boolean = pos < src.length && src[pos] == expected

    private fun expect(expected: Char) {
        if (pos >= src.length || src[pos] != expected) {
            throw IllegalArgumentException("Expected '$expected' at $pos")
        }
        pos++
    }
}
