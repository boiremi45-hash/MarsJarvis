package com.example.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.conversationMemoryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "mars_jarvis_conversation_memory"
)

enum class RememberedEntityType {
    SONG,
    VIDEO,
    PERSON,
    APP,
    TOPIC
}

data class MemoryTurn(
    val userText: String,
    val assistantText: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class RememberedEntity(
    val type: RememberedEntityType,
    val label: String,
    val contextDetail: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class ConversationMemorySnapshot(
    val turns: List<MemoryTurn> = emptyList(),
    val entities: List<RememberedEntity> = emptyList()
) {
    val primaryEntityLabel: String?
        get() = entities.firstOrNull()?.label?.takeIf { it.isNotBlank() }
}

data class ResolvedMemoryQuery(
    val resolvedPrompt: String,
    val matchedEntity: RememberedEntity? = null,
    val directYouTubePlayQuery: String? = null
)

object ConversationMemoryHelper {

    const val MAX_TURNS = 30
    const val AI_CONTEXT_TURNS = 30
    const val MAX_ENTITIES = 10

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val snapshotAdapter = moshi.adapter(ConversationMemorySnapshot::class.java)

    fun serialize(snapshot: ConversationMemorySnapshot): String {
        return runCatching { snapshotAdapter.toJson(snapshot) }.getOrDefault("{}")
    }

    fun deserialize(raw: String?): ConversationMemorySnapshot {
        if (raw.isNullOrBlank()) return ConversationMemorySnapshot()
        return runCatching {
            snapshotAdapter.fromJson(raw) ?: ConversationMemorySnapshot()
        }.getOrDefault(ConversationMemorySnapshot())
    }

    fun appendTurn(
        snapshot: ConversationMemorySnapshot,
        userText: String,
        assistantText: String,
        timestamp: Long = System.currentTimeMillis()
    ): ConversationMemorySnapshot {
        val cleanUser = userText.trim()
        val cleanAssistant = assistantText.trim()
        if (cleanUser.isBlank() && cleanAssistant.isBlank()) return snapshot

        val newTurn = MemoryTurn(
            userText = cleanUser,
            assistantText = cleanAssistant,
            timestamp = timestamp
        )
        val updatedTurns = (snapshot.turns + newTurn).takeLast(MAX_TURNS)
        val extracted = extractEntitiesFromTurn(cleanUser, cleanAssistant, timestamp)
        val mergedEntities = mergeEntities(snapshot.entities, extracted)
        return ConversationMemorySnapshot(
            turns = updatedTurns,
            entities = mergedEntities
        )
    }

    fun mergeEntities(
        existing: List<RememberedEntity>,
        newlyExtracted: List<RememberedEntity>
    ): List<RememberedEntity> {
        if (newlyExtracted.isEmpty()) return existing.take(MAX_ENTITIES)
        val result = mutableListOf<RememberedEntity>()
        val seenKeys = mutableSetOf<String>()

        // Newest extracted entities move to the front
        for (entity in newlyExtracted) {
            val key = "${entity.type.name}:${entity.label.trim().lowercase()}"
            if (entity.label.isNotBlank() && seenKeys.add(key)) {
                result.add(entity)
            }
        }
        for (entity in existing) {
            val key = "${entity.type.name}:${entity.label.trim().lowercase()}"
            if (entity.label.isNotBlank() && seenKeys.add(key)) {
                result.add(entity)
            }
        }
        return result.take(MAX_ENTITIES)
    }

    fun extractEntitiesFromTurn(
        userText: String,
        assistantText: String,
        timestamp: Long = System.currentTimeMillis()
    ): List<RememberedEntity> {
        val out = mutableListOf<RememberedEntity>()
        val combinedLower = "$userText $assistantText".lowercase()
        val isMusicOrSong = combinedLower.contains("song") ||
            combinedLower.contains("track") ||
            combinedLower.contains("single") ||
            combinedLower.contains("album") ||
            combinedLower.contains("music") ||
            combinedLower.contains("released") ||
            combinedLower.contains("featuring") ||
            combinedLower.contains("ft.")
        val isVideo = combinedLower.contains("video") ||
            combinedLower.contains("youtube") ||
            combinedLower.contains("clip") ||
            combinedLower.contains("episode")

        // 1. Capture quoted song/video/topic titles cleanly (e.g., "With You", 'Kante')
        val quoteRegex = Regex("""["“'«]([^"”'»\n]{2,60})["”'»]""")
        val quotedMatches = quoteRegex.findAll(assistantText)
            .plus(quoteRegex.findAll(userText))
            .map { it.groupValues[1].trim() }
            .filter { candidate ->
                candidate.length in 2..60 &&
                    !candidate.equals("Done.", ignoreCase = true) &&
                    !candidate.equals("YES", ignoreCase = true) &&
                    !candidate.equals("NO", ignoreCase = true)
            }
            .distinct()
            .toList()

        // Try capturing artist mentioned in user prompt or response (e.g., "Has Davido released any song?")
        val artistHint = extractArtistName(userText).ifBlank { extractArtistName(assistantText) }

        if (isMusicOrSong) {
            val songTitle = quotedMatches.firstOrNull() ?: extractNamedSongPhrase(assistantText)
            if (!songTitle.isNullOrBlank()) {
                val fullSongLabel = if (artistHint.isNotBlank() &&
                    !songTitle.contains(artistHint, ignoreCase = true)
                ) {
                    "$artistHint - $songTitle"
                } else {
                    songTitle
                }
                out.add(
                    RememberedEntity(
                        type = RememberedEntityType.SONG,
                        label = fullSongLabel,
                        contextDetail = assistantText.take(120),
                        timestamp = timestamp
                    )
                )
            } else if (artistHint.isNotBlank()) {
                out.add(
                    RememberedEntity(
                        type = RememberedEntityType.SONG,
                        label = "$artistHint latest song",
                        contextDetail = assistantText.take(120),
                        timestamp = timestamp
                    )
                )
            }
        } else if (isVideo && quotedMatches.isNotEmpty()) {
            out.add(
                RememberedEntity(
                    type = RememberedEntityType.VIDEO,
                    label = quotedMatches.first(),
                    contextDetail = assistantText.take(120),
                    timestamp = timestamp
                )
            )
        }

        // 2. Capture person / contact references
        val personRegex = Regex(
            "(?i)\\b(?:call|text|message|chat(?:\\s+with)?|reply(?:\\s+to)?|email|tell)\\s+([A-Z][a-zA-Z]{1,24}(?:\\s+[A-Z][a-zA-Z]{1,24})?)\\b"
        )
        personRegex.find(userText)?.groupValues?.getOrNull(1)?.trim()?.let { person ->
            if (person.lowercase() !in setOf("am", "him", "her", "them", "this", "that", "it", "me", "mars", "jarvis")) {
                out.add(
                    RememberedEntity(
                        type = RememberedEntityType.PERSON,
                        label = person,
                        contextDetail = userText.take(80),
                        timestamp = timestamp
                    )
                )
            }
        }
        if (artistHint.isNotBlank() && out.none { it.type == RememberedEntityType.PERSON && it.label.equals(artistHint, true) }) {
            out.add(
                RememberedEntity(
                    type = RememberedEntityType.PERSON,
                    label = artistHint,
                    contextDetail = userText.take(80),
                    timestamp = timestamp
                )
            )
        }

        // 3. Capture app mentions
        val appRegex = Regex("(?i)\\b(?:open|launch|on|in)\\s+(YouTube|WhatsApp|Instagram|TikTok|Spotify|Telegram|Gmail|Chrome|Messages|Facebook|X|Twitter)\\b")
        appRegex.find(userText)?.groupValues?.getOrNull(1)?.trim()?.let { app ->
            out.add(
                RememberedEntity(
                    type = RememberedEntityType.APP,
                    label = app,
                    timestamp = timestamp
                )
            )
        }

        // 4. Fallback concise topic if nothing specific extracted from a real question
        if (out.isEmpty() && userText.length >= 6) {
            val cleanedTopic = userText
                .replace(Regex("(?i)^(what is|who is|tell me about|explain|how does|how to|has)\\s+"), "")
                .trim('?', '.', ' ', '!')
                .split(Regex("\\s+"))
                .take(5)
                .joinToString(" ")
            if (cleanedTopic.length >= 3) {
                out.add(
                    RememberedEntity(
                        type = RememberedEntityType.TOPIC,
                        label = cleanedTopic,
                        timestamp = timestamp
                    )
                )
            }
        }

        return out
    }

    private fun extractArtistName(text: String): String {
        val patterns = listOf(
            Regex("""\bhas\s+([A-Z][a-zA-Z0-9]{1,24}(?:\s+[A-Z][a-zA-Z0-9]{1,20})?)\s+(?:released|dropped|made|sung)""", RegexOption.IGNORE_CASE),
            Regex("""\b([A-Z][a-zA-Z0-9]{1,24}(?:\s+[A-Z][a-zA-Z0-9]{1,20})?)(?:'s)?\s+(?:new|latest|recent|hit)\s+(?:song|track|single|album|music)""", RegexOption.IGNORE_CASE),
            Regex("""\bsong\s+by\s+([A-Z][a-zA-Z0-9]{1,24}(?:\s+[A-Z][a-zA-Z0-9]{1,20})?)""", RegexOption.IGNORE_CASE)
        )
        for (regex in patterns) {
            val match = regex.find(text)?.groupValues?.getOrNull(1)?.trim()
            if (!match.isNullOrBlank() && match.lowercase() !in setOf("any", "new", "a", "the", "this", "that")) {
                return match
            }
        }
        return ""
    }

    private fun extractNamedSongPhrase(text: String): String? {
        val regex = Regex(
            """(?i)\b(?:song|track|single|title|called|named|titled)\s+(?:is\s+|called\s+)?([A-Z][a-zA-Z0-9'&-]+(?:\s+[A-Z0-9][a-zA-Z0-9'&-]+){0,4})"""
        )
        val match = regex.find(text)?.groupValues?.getOrNull(1)?.trim()
        return match?.takeIf { it.length in 2..48 }
    }

    /**
     * Resolves ambiguous pronouns/references ("play it", "play that song", "call am", "open it", etc.)
     * using remembered entities from recent conversation turns.
     */
    fun resolveEntityReference(
        rawInput: String,
        snapshot: ConversationMemorySnapshot
    ): ResolvedMemoryQuery {
        val trimmed = rawInput.trim()
        if (trimmed.isBlank() || snapshot.entities.isEmpty()) {
            return ResolvedMemoryQuery(resolvedPrompt = trimmed)
        }
        val lower = trimmed.lowercase()
            .replace(Regex("[^a-z0-9\\s']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val strippedOk = lower
            .removePrefix("ok ")
            .removePrefix("okay ")
            .removePrefix("alright ")
            .removePrefix("please ")
            .removePrefix("now ")
            .trim()

        val songOrVideoEntity = snapshot.entities.firstOrNull {
            it.type == RememberedEntityType.SONG || it.type == RememberedEntityType.VIDEO
        }
        val personEntity = snapshot.entities.firstOrNull { it.type == RememberedEntityType.PERSON }
        val appEntity = snapshot.entities.firstOrNull { it.type == RememberedEntityType.APP }
        val latestAny = snapshot.entities.firstOrNull()

        // 1. Media play / watch reference -> direct YouTube query
        val playPhrases = setOf(
            "play it", "play that", "play that song", "play the song", "play this song",
            "play that track", "play that video", "play the video", "play am",
            "watch it", "watch that", "watch that video", "listen to it", "listen to that",
            "play that music", "open that song", "play his new song", "play the new song",
            "play latest song", "play the latest song"
        )
        if (strippedOk in playPhrases ||
            Regex("^(play|watch|listen to)\\s+(it|that|am|that song|the song|that video|the video)$").matches(strippedOk)
        ) {
            val targetMedia = songOrVideoEntity ?: latestAny
            if (targetMedia != null) {
                val query = targetMedia.label
                return ResolvedMemoryQuery(
                    resolvedPrompt = "Open YouTube, search for $query then play the first video",
                    matchedEntity = targetMedia,
                    directYouTubePlayQuery = query
                )
            }
        }

        // 2. Call / message pronoun reference ("call am", "call him", "message her")
        if (Regex("^(call|dial|phone|ring)\\s+(him|her|am|them|that person)$").matches(strippedOk)) {
            if (personEntity != null) {
                return ResolvedMemoryQuery(
                    resolvedPrompt = "call ${personEntity.label}",
                    matchedEntity = personEntity
                )
            }
        }
        if (Regex("^(open)\\s+(it|am|that|that app)$").matches(strippedOk)) {
            val target = appEntity ?: latestAny
            if (target != null) {
                return ResolvedMemoryQuery(
                    resolvedPrompt = "open ${target.label}",
                    matchedEntity = target
                )
            }
        }

        // 3. Conversational pronoun follow-up ("tell me more about it", "how old is he", "send am...")
        val hasPronoun = Regex("\\b(it|that|this|him|her|his|hers|they|them|am)\\b").containsMatchIn(lower)
        if (hasPronoun && latestAny != null) {
            val hintTarget = when {
                Regex("\\b(him|her|his|hers)\\b").containsMatchIn(lower) && personEntity != null -> personEntity
                (lower.contains("song") || lower.contains("video") || lower.contains("play")) && songOrVideoEntity != null -> songOrVideoEntity
                else -> latestAny
            }
            return ResolvedMemoryQuery(
                resolvedPrompt = "$trimmed [Context reference: ${hintTarget.type.name} = ${hintTarget.label}]",
                matchedEntity = hintTarget
            )
        }

        return ResolvedMemoryQuery(resolvedPrompt = trimmed)
    }

    fun formatContextForAi(snapshot: ConversationMemorySnapshot): Pair<String, String> {
        val turnsBlock = if (snapshot.turns.isEmpty()) {
            "None"
        } else {
            snapshot.turns.takeLast(AI_CONTEXT_TURNS).joinToString("\n") { turn ->
                "User: ${turn.userText}\nMars: ${turn.assistantText}"
            }
        }
        val entitiesBlock = if (snapshot.entities.isEmpty()) {
            "None"
        } else {
            snapshot.entities.take(MAX_ENTITIES).joinToString("\n") { entity ->
                val detail = if (entity.contextDetail.isNotBlank()) " (${entity.contextDetail.take(80)})" else ""
                "- ${entity.type.name}: ${entity.label}$detail"
            }
        }
        return turnsBlock to entitiesBlock
    }

    fun isForgetEverythingCommand(rawInput: String, wakeWord: String = "tony"): Boolean {
        var clean = rawInput.trim().lowercase()
        clean = clean
            .replace(Regex("^(hey\\s+)?(mars|jarvis|${Regex.escape(wakeWord.lowercase())})[,:\\s]+"), "")
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return clean in setOf(
            "forget everything",
            "forget all",
            "clear memory",
            "clear conversation memory",
            "reset conversation memory",
            "forget what we talked about",
            "forget our conversation",
            "forget that"
        )
    }
}

class ConversationMemoryStore(private val context: Context) {

    private val dataStore = context.applicationContext.conversationMemoryDataStore
    private val keySnapshot = stringPreferencesKey("conversation_memory_json")

    val snapshotFlow: Flow<ConversationMemorySnapshot> = dataStore.data.map { prefs ->
        ConversationMemoryHelper.deserialize(prefs[keySnapshot])
    }

    suspend fun getSnapshot(): ConversationMemorySnapshot {
        val prefs = dataStore.data.first()
        return ConversationMemoryHelper.deserialize(prefs[keySnapshot])
    }

    suspend fun recordTurn(userText: String, assistantText: String): ConversationMemorySnapshot {
        var updated = ConversationMemorySnapshot()
        dataStore.edit { prefs ->
            val current = ConversationMemoryHelper.deserialize(prefs[keySnapshot])
            updated = ConversationMemoryHelper.appendTurn(current, userText, assistantText)
            prefs[keySnapshot] = ConversationMemoryHelper.serialize(updated)
        }
        return updated
    }

    suspend fun clearAll() {
        dataStore.edit { prefs ->
            prefs.remove(keySnapshot)
        }
    }
}
