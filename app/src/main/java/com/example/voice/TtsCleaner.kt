package com.example.voice

/**
 * Cleans assistant text strictly for Text-To-Speech output so symbols, markdown,
 * URLs, emojis, and punctuation tokens are never spoken aloud, while keeping
 * original rich text intact for chat/UI display.
 */
object TtsCleaner {

    private val fencedCodeBlockRegex = Regex("```[\\s\\S]*?```")
    private val inlineCodeRegex = Regex("`([^`]+)`")
    private val markdownLinkRegex = Regex("\\[([^\\]]+)]\\(([^)]+)\\)")
    private val urlRegex = Regex("https?://\\S+|www\\.\\S+", RegexOption.IGNORE_CASE)
    private val markdownHeadingRegex = Regex("(?m)^\\s{0,6}#{1,6}\\s*")
    private val markdownBlockquoteRegex = Regex("(?m)^\\s*>+\\s*")
    private val markdownBulletRegex = Regex("(?m)^\\s*[-*•+]\\s+")
    private val markdownEmphasisRegex = Regex("(\\*\\*|__|~~|\\*|_)")
    private val ellipsisRegex = Regex("\\.{3,}|…")
    private val contractionApostropheRegex = Regex("([\\p{L}\\p{N}])['’]([\\p{L}])")
    private val egRegex = Regex("\\be\\.\\s*g\\.?(?=\\s|$|,|:)", RegexOption.IGNORE_CASE)
    private val ieRegex = Regex("\\bi\\.\\s*e\\.?(?=\\s|$|,|:)", RegexOption.IGNORE_CASE)
    private val etcRegex = Regex("\\betc\\.(?=\\s|$|,)", RegexOption.IGNORE_CASE)
    private val dashSeparatorRegex = Regex("\\s*[-–—]+\\s*")
    private val slashRegex = Regex("\\s*/\\s*")
    private val forbiddenSymbolsRegex = Regex("[\"'‘’“”`:;*_#@|\\\\/<>\\[\\]{}~^=+•▪◦►▸◆◇★☆✓✔✕✖✗✘→←↑↓]")
    private val repeatedPunctuationRegex = Regex("([.!?])\\1+")
    private val repeatedCommaRegex = Regex(",\\s*,+")
    private val spaceBeforePunctuationRegex = Regex("\\s+([,.!?])")
    private val multiWhitespaceRegex = Regex("\\s+")
    private val sentenceSplitRegex = Regex("(?<=[.!?])\\s+")

    /**
     * Strips markdown, URLs, emojis, and forbidden symbols and replaces common
     * abbreviations/contractions for natural spoken Android TTS playback.
     */
    fun cleanForSpeech(raw: String): String {
        if (raw.isBlank()) return ""

        var text = raw
            .replace("\r\n", "\n")
            .replace('\r', '\n')

        // Remove code blocks, URLs, and unwrap markdown links before symbol stripping.
        text = fencedCodeBlockRegex.replace(text, " ")
        text = markdownLinkRegex.replace(text) { it.groupValues[1] }
        text = urlRegex.replace(text, " ")
        text = inlineCodeRegex.replace(text) { it.groupValues[1] }

        // Strip markdown structural prefixes and emphasis markers.
        text = markdownHeadingRegex.replace(text, "")
        text = markdownBlockquoteRegex.replace(text, "")
        text = markdownBulletRegex.replace(text, "")
        text = markdownEmphasisRegex.replace(text, " ")

        // Strip emojis, pictographs, variation selectors, and zero-width joiners.
        text = stripEmojis(text)

        // Normalize quotes/contractions so TTS never speaks "apostrophe" or "quote".
        text = text
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('“', '"')
            .replace('”', '"')
        text = contractionApostropheRegex.replace(text) {
            it.groupValues[1] + it.groupValues[2]
        }

        // Expand common abbreviations and ellipses before removing punctuation.
        text = egRegex.replace(text, "for example")
        text = ieRegex.replace(text, "that is")
        text = etcRegex.replace(text, "and so on")
        text = ellipsisRegex.replace(text, " pause ")
        text = text.replace("&", " and ")
        text = slashRegex.replace(text, " or ")
        text = dashSeparatorRegex.replace(text, " ")

        // Replace colons, semicolons, newlines, and remaining forbidden symbols.
        text = text
            .replace(':', ' ')
            .replace(';', ' ')
            .replace('\n', ' ')
        text = forbiddenSymbolsRegex.replace(text, " ")

        // Clean up duplicate punctuation and whitespace while keeping . , ? ! for pacing.
        text = repeatedPunctuationRegex.replace(text, "$1")
        text = repeatedCommaRegex.replace(text, ",")
        text = spaceBeforePunctuationRegex.replace(text, "$1")
        text = multiWhitespaceRegex.replace(text, " ").trim()

        // Strip stray leading punctuation that has no preceding speech.
        text = text.trimStart(',', ' ')
        return text
    }

    /**
     * Splits cleaned speech into continuous sentence chunks (well below Android's
     * 4000-character TTS limit) so long explanations play seamlessly with QUEUE_ADD.
     */
    fun splitIntoSpeechChunks(
        cleanedText: String,
        maxChunkChars: Int = 360,
        maxSentencesPerChunk: Int = 3
    ): List<String> {
        val normalized = multiWhitespaceRegex.replace(cleanedText, " ").trim()
        if (normalized.isEmpty()) return emptyList()

        val limit = maxChunkChars.coerceAtLeast(80)
        val sentenceCap = maxSentencesPerChunk.coerceAtLeast(1)
        val sentences = sentenceSplitRegex.split(normalized)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val chunks = mutableListOf<String>()
        val current = StringBuilder()
        var currentSentenceCount = 0

        fun flushCurrent() {
            val built = current.toString().trim()
            if (built.isNotEmpty()) {
                chunks.add(built)
            }
            current.setLength(0)
            currentSentenceCount = 0
        }

        for (sentence in sentences) {
            if (sentence.length > limit) {
                flushCurrent()
                chunks.addAll(splitOversizedSentence(sentence, limit))
                continue
            }

            val separatorLen = if (current.isEmpty()) 0 else 1
            val exceedsChars = current.length + separatorLen + sentence.length > limit
            val exceedsSentences = currentSentenceCount >= sentenceCap
            if (current.isNotEmpty() && (exceedsChars || exceedsSentences)) {
                flushCurrent()
            }

            if (current.isNotEmpty()) current.append(' ')
            current.append(sentence)
            currentSentenceCount++
        }

        flushCurrent()
        return chunks
    }

    /**
     * Returns true if any forbidden symbol remains in a cleaned TTS string.
     */
    fun containsForbiddenSpeechSymbol(cleaned: String): Boolean {
        return forbiddenSymbolsRegex.containsMatchIn(cleaned)
    }

    private fun splitOversizedSentence(sentence: String, limit: Int): List<String> {
        val result = mutableListOf<String>()
        val clauses = sentence.split(Regex("(?<=,)\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        val buffer = StringBuilder()
        fun flush() {
            val text = buffer.toString().trim()
            if (text.isNotEmpty()) result.add(text)
            buffer.setLength(0)
        }

        for (clause in clauses) {
            if (clause.length > limit) {
                flush()
                val words = clause.split(' ').filter { it.isNotEmpty() }
                for (word in words) {
                    if (buffer.isNotEmpty() && buffer.length + 1 + word.length > limit) {
                        flush()
                    }
                    if (word.length > limit) {
                        var start = 0
                        while (start < word.length) {
                            val end = (start + limit).coerceAtMost(word.length)
                            result.add(word.substring(start, end))
                            start = end
                        }
                    } else {
                        if (buffer.isNotEmpty()) buffer.append(' ')
                        buffer.append(word)
                    }
                }
                flush()
            } else {
                if (buffer.isNotEmpty() && buffer.length + 1 + clause.length > limit) {
                    flush()
                }
                if (buffer.isNotEmpty()) buffer.append(' ')
                buffer.append(clause)
            }
        }
        flush()
        return result
    }

    private fun stripEmojis(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val cp = input.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (!isEmojiOrSymbolCodePoint(cp)) {
                out.appendCodePoint(cp)
            } else {
                out.append(' ')
            }
            i += charCount
        }
        return out.toString()
    }

    private fun isEmojiOrSymbolCodePoint(cp: Int): Boolean {
        return when {
            cp == 0x200D || cp == 0xFE0E || cp == 0xFE0F || cp == 0x20E3 -> true
            cp in 0x1F000..0x1FAFF -> true
            cp in 0x1FB00..0x1FBFF -> true
            cp in 0x2600..0x27BF -> true
            cp in 0x2300..0x23FF -> true
            cp in 0x2B00..0x2BFF -> true
            cp in 0xE0020..0xE007F -> true
            Character.getType(cp) == Character.OTHER_SYMBOL.toInt() -> true
            else -> false
        }
    }
}
