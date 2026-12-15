package com.example.voice

/**
 * Pure Kotlin helpers for:
 * 1) Spoken dial & USSD code normalization ("star" -> "*", "hash"/"pound" -> "#", spoken digits -> 0..9)
 * 2) Ordinal positional parsing ("first video" -> 1, "second video" -> 2, "3rd result" -> 3)
 */
object PhoneDialHelper {

    private val spokenWordReplacements = listOf(
        Regex("\\b(asterisk|star)\\b", RegexOption.IGNORE_CASE) to "*",
        Regex("\\b(hashtag|hash|pound|number sign)\\b", RegexOption.IGNORE_CASE) to "#",
        Regex("\\bplus\\b", RegexOption.IGNORE_CASE) to "+",
        Regex("\\b(zero|oh)\\b", RegexOption.IGNORE_CASE) to "0",
        Regex("\\bone\\b", RegexOption.IGNORE_CASE) to "1",
        Regex("\\btwo\\b", RegexOption.IGNORE_CASE) to "2",
        Regex("\\bthree\\b", RegexOption.IGNORE_CASE) to "3",
        Regex("\\bfour\\b", RegexOption.IGNORE_CASE) to "4",
        Regex("\\bfive\\b", RegexOption.IGNORE_CASE) to "5",
        Regex("\\bsix\\b", RegexOption.IGNORE_CASE) to "6",
        Regex("\\bseven\\b", RegexOption.IGNORE_CASE) to "7",
        Regex("\\beight\\b", RegexOption.IGNORE_CASE) to "8",
        Regex("\\bnine\\b", RegexOption.IGNORE_CASE) to "9"
    )

    private val dialNoisePrefixRegex = Regex(
        "^(?:please\\s+)?(?:call|dial|phone|ring|ussd|code|number)\\s+",
        RegexOption.IGNORE_CASE
    )

    fun normalizeDialTarget(raw: String): String {
        var working = raw.trim()
        // Strip leading command words if passed raw
        repeat(2) {
            working = dialNoisePrefixRegex.replaceFirst(working, "").trim()
        }
        // Convert spoken symbols & numbers to characters
        for ((pattern, symbol) in spokenWordReplacements) {
            working = pattern.replace(working, symbol)
        }
        // Strip common formatting separators inside numbers/USSD codes
        val compact = working
            .replace(" ", "")
            .replace("-", "")
            .replace("(", "")
            .replace(")", "")
            .replace(".", "")
            .trim()
        return compact
    }

    /**
     * Returns true when [normalized] is strictly a phone number or USSD/MMI code
     * (e.g., *123#, *556#, *312*1#, +2348012345678, 08012345678, 911).
     */
    fun isDialableNumberOrCode(normalized: String): Boolean {
        if (normalized.length < 2) return false
        val hasDigit = normalized.any { it.isDigit() }
        if (!hasDigit) return false
        return normalized.all { it.isDigit() || it == '*' || it == '#' || it == '+' || it == ',' || it == ';' }
    }

    /**
     * Parses a 1-based ordinal position from targets such as:
     * "first video", "play the second video", "2nd video", "third result", "4th item".
     */
    fun parseOrdinalPosition(rawTarget: String): Int? {
        val lower = rawTarget.trim().lowercase()
        if (lower.isBlank()) return null

        val ordinalPairs = listOf(
            Regex("\\b(first|1st|top|number one)\\b") to 1,
            Regex("\\b(second|2nd|number two)\\b") to 2,
            Regex("\\b(third|3rd|number three)\\b") to 3,
            Regex("\\b(fourth|4th|number four)\\b") to 4,
            Regex("\\b(fifth|5th|number five)\\b") to 5,
            Regex("\\b(sixth|6th|number six)\\b") to 6,
            Regex("\\b(seventh|7th|number seven)\\b") to 7,
            Regex("\\b(eighth|8th|number eight)\\b") to 8,
            Regex("\\b(ninth|9th|number nine)\\b") to 9,
            Regex("\\b(tenth|10th|number ten)\\b") to 10
        )
        for ((regex, index) in ordinalPairs) {
            if (regex.containsMatchIn(lower)) {
                return index
            }
        }
        return null
    }
}
