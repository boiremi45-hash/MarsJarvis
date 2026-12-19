package com.example

import com.example.ai.AiManager
import com.example.ai.AiResponseCache
import com.example.ai.AiResponseCacheHelper
import com.example.ai.ConversationMemoryHelper
import com.example.ai.ConversationMemorySnapshot
import com.example.ai.DuplicateCommandGuard
import com.example.ai.ExplainModeHelper
import com.example.ai.RememberedEntityType
import com.example.ai.StreamSpeechBuffer
import com.example.ai.UniversalCommandPlanner
import com.example.ai.UniversalPlanStep
import com.example.ai.UniversalVerb
import com.example.ai.VideoCommandLearner
import com.example.data.model.AutoChatAppScope
import com.example.data.model.JarvisSettings
import com.example.data.model.JarvisMemoryData
import com.example.data.model.LearnedActionStep
import com.example.data.model.LearnedCommandSkill
import com.example.data.model.TaskPriority
import com.example.data.repository.AiProviderPreference
import com.example.data.repository.ApiKeyRepository
import com.example.data.repository.FloatingOrbBackground
import com.example.data.repository.OrbBorderColorOption
import com.example.data.repository.OrbSizePreset
import com.example.data.repository.OrbVisualConfig
import com.example.system.ActiveNotificationInfo
import com.example.system.AutoChatAppReplyTier
import com.example.system.AutoChatCommand
import com.example.system.AutoChatParser
import com.example.system.AutoChatPolicy
import com.example.system.AutoChatUiState
import com.example.system.NotificationMessageParser
import com.example.system.TaskCheckpointHelper
import com.example.ui.components.ParticleFaceView
import com.example.voice.AppSection
import com.example.voice.JarvisCommandProcessor
import com.example.voice.PhoneDialHelper
import com.example.voice.TtsCleaner
import com.example.voice.TtsVoiceOption
import com.example.voice.TtsVoiceSelector
import com.example.voice.VoiceTurnGateHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JarvisCommandProcessorTest {

    @Test
    fun `voice command add note creates note and confirms`() {
        val initial = JarvisMemoryData()
        val result = JarvisCommandProcessor.processCommand(
            rawCommand = "tony add note blockchain idea",
            currentMemory = initial,
            requireWakeWord = true
        )
        assertEquals(1, result.updatedMemory.notes.size)
        assertEquals("blockchain idea", result.updatedMemory.notes.first().content)
        assertEquals("I have saved your note: blockchain idea.", result.spokenResponse)
        assertEquals(AppSection.MEMORY, result.navigateTo)
    }

    @Test
    fun `voice command add task parses priority`() {
        val initial = JarvisMemoryData()
        val result = JarvisCommandProcessor.processCommand(
            rawCommand = "tony add task calibrate solar array with high priority",
            currentMemory = initial,
            requireWakeWord = true
        )
        assertEquals(1, result.updatedMemory.tasks.size)
        assertEquals("calibrate solar array", result.updatedMemory.tasks.first().title)
        assertEquals(TaskPriority.HIGH, result.updatedMemory.tasks.first().priority)
        assertTrue(result.spokenResponse.contains("high priority"))
    }

    @Test
    fun `fast path flashlight command resolves to device action`() {
        val result = JarvisCommandProcessor.processCommand(
            rawCommand = "turn on flashlight",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("DEVICE_FLASHLIGHT", result.intentName)
        assertNotNull(result.deviceAction)
        assertEquals("on", result.deviceAction?.arg2)
    }

    @Test
    fun `fast path notification and accessibility commands resolve locally`() {
        val notif = JarvisCommandProcessor.processCommand(
            rawCommand = "read notifications",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("DEVICE_NOTIFICATIONS", notif.intentName)
        assertEquals("NOTIFICATION_ACTION", notif.deviceAction?.type)

        val screen = JarvisCommandProcessor.processCommand(
            rawCommand = "read screen",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("DEVICE_ACCESSIBILITY", screen.intentName)
        assertEquals("ACCESSIBILITY_ACTION", screen.deviceAction?.type)
    }

    @Test
    fun `open ended natural language command routes to AI planner`() {
        val result = JarvisCommandProcessor.processCommand(
            rawCommand = "set a 5 minute timer and open spotify",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("NEEDS_AI_PLANNING", result.intentName)
    }

    @Test
    fun `multi step commands with commas or then bypass fast paths`() {
        val tiktokChain = JarvisCommandProcessor.processCommand(
            rawCommand = "open tiktok, go to profile, scroll, like first video, go home, lock phone",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("NEEDS_AI_PLANNING", tiktokChain.intentName)

        val thenChain = JarvisCommandProcessor.processCommand(
            rawCommand = "turn on flashlight then open camera",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("NEEDS_AI_PLANNING", thenChain.intentName)
    }

    @Test
    fun `universal planner enforces strict 4-action danger gate only`() {
        assertTrue(UniversalVerb.POST in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertTrue(UniversalVerb.DELETE in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertTrue(UniversalVerb.PAY in UniversalCommandPlanner.DANGEROUS_VERBS)

        // 1-on-1 SEND and FOLLOW are NOT blocked by default anymore
        assertFalse(UniversalVerb.SEND in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.FOLLOW in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.OPEN in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.SCROLL_DOWN in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.LIKE in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.PLAY in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.HOME in UniversalCommandPlanner.DANGEROUS_VERBS)

        val normalSend = UniversalPlanStep(
            stepNumber = 1,
            verb = UniversalVerb.SEND,
            target = "John",
            value = "hello",
            description = "Send hello to John"
        )
        assertFalse(AiManager.isStrictlyDangerousAction(normalSend))

        val groupSend = UniversalPlanStep(
            stepNumber = 1,
            verb = UniversalVerb.SEND,
            target = "Family group chat",
            value = "hello everyone",
            description = "Send message to group chat"
        )
        assertTrue(AiManager.isStrictlyDangerousAction(groupSend))

        val wipeData = UniversalPlanStep(
            stepNumber = 1,
            verb = UniversalVerb.OPEN,
            target = "Settings",
            value = "",
            description = "Perform factory reset and wipe data"
        )
        assertTrue(AiManager.isStrictlyDangerousAction(wipeData))

        val defaultSettings = JarvisMemoryData().settings
        assertEquals("tony", defaultSettings.wakeWord)
        assertEquals("Tony", defaultSettings.operatorName)
        assertTrue(defaultSettings.continuousListening)
        assertTrue(defaultSettings.autoConfirmSafeActions)
        assertTrue(defaultSettings.ownerMode)
        assertTrue(defaultSettings.floatingOrbEnabled)
        assertFalse(defaultSettings.hasPromptedOverlayPermission)
        assertTrue(defaultSettings.autoMessageAlert)
        assertFalse(defaultSettings.autoStorageScan)
    }

    @Test
    fun `voice yes no confirmation parser handles affirmative negative skip and unknown`() {
        assertEquals(
            com.example.voice.VoiceConfirmationDecision.YES,
            JarvisCommandProcessor.parseVoiceConfirmationDecision("Yes")
        )
        assertEquals(
            com.example.voice.VoiceConfirmationDecision.YES,
            JarvisCommandProcessor.parseVoiceConfirmationDecision("Tony yeah do it")
        )
        assertEquals(
            com.example.voice.VoiceConfirmationDecision.YES,
            JarvisCommandProcessor.parseVoiceConfirmationDecision("confirm")
        )
        assertEquals(
            com.example.voice.VoiceConfirmationDecision.NO,
            JarvisCommandProcessor.parseVoiceConfirmationDecision("No")
        )
        assertEquals(
            com.example.voice.VoiceConfirmationDecision.NO,
            JarvisCommandProcessor.parseVoiceConfirmationDecision("Cancel")
        )
        assertEquals(
            com.example.voice.VoiceConfirmationDecision.NO,
            JarvisCommandProcessor.parseVoiceConfirmationDecision("Don't do it")
        )
        assertEquals(
            com.example.voice.VoiceConfirmationDecision.SKIP,
            JarvisCommandProcessor.parseVoiceConfirmationDecision("skip it")
        )
        assertEquals(
            com.example.voice.VoiceConfirmationDecision.UNKNOWN,
            JarvisCommandProcessor.parseVoiceConfirmationDecision("what time is it")
        )
    }

    @Test
    fun `smart feature voice fast paths resolve cleanly`() {
        val cannotFind = JarvisCommandProcessor.processCommand(
            rawCommand = "I cannot find it",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("SCAN_SCREEN_SUGGESTIONS", cannotFind.intentName)

        val storage = JarvisCommandProcessor.processCommand(
            rawCommand = "scan phone storage",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("SCAN_STORAGE", storage.intentName)

        val share = JarvisCommandProcessor.processCommand(
            rawCommand = "share screen",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("START_SCREEN_SHARE", share.intentName)

        val stopShare = JarvisCommandProcessor.processCommand(
            rawCommand = "stop sharing",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("STOP_SCREEN_SHARE", stopShare.intentName)
    }

    @Test
    fun `api key repository and openrouter free model rules are enforced`() {
        assertEquals(
            "user_gemini_api_key",
            ApiKeyRepository.KEY_USER_GEMINI_API_KEY.name
        )
        assertEquals(
            "user_openrouter_api_key",
            ApiKeyRepository.KEY_USER_OPENROUTER_API_KEY.name
        )
        assertEquals(
            "preferred_ai_provider",
            ApiKeyRepository.KEY_PREFERRED_AI_PROVIDER.name
        )
        assertEquals(
            "openrouter_model",
            ApiKeyRepository.KEY_OPENROUTER_MODEL.name
        )
        assertEquals(AiProviderPreference.AUTO, AiProviderPreference.fromStored(null))
        assertEquals(AiProviderPreference.OPENROUTER, AiProviderPreference.fromStored("OPENROUTER"))

        // Never allow llama-3.1-8b-instruct:free, always default to openrouter/free or :free models
        assertEquals("openrouter/free", ApiKeyRepository.DEFAULT_OPENROUTER_MODEL)
        assertEquals(
            "openrouter/free",
            ApiKeyRepository.sanitizeFreeOpenRouterModel("meta-llama/llama-3.1-8b-instruct:free")
        )
        assertEquals(
            "google/gemma-4-31b-it:free",
            ApiKeyRepository.sanitizeFreeOpenRouterModel("google/gemma-4-31b-it:free")
        )
        assertEquals(
            "openrouter/free",
            ApiKeyRepository.sanitizeFreeOpenRouterModel("")
        )

        assertNotNull(BuildConfig.GEMINI_API_KEY)
        assertEquals(
            null,
            ApiKeyRepository.normalizeBuiltInKey("GEMINI_API_KEY_DEFAULT_VALUE")
        )
        assertEquals(
            "AIzaTestKey123",
            ApiKeyRepository.normalizeBuiltInKey("  AIzaTestKey123  ")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            "${com.example.ai.GEMINI_BASE_URL}/${com.example.ai.PRIMARY_REST_MODEL}:generateContent"
        )
    }

    @Test
    fun `phone dial helper normalizes spoken star hash codes and ordinals`() {
        assertEquals("*123#", PhoneDialHelper.normalizeDialTarget("star 1 2 3 hash"))
        assertEquals("*312*1#", PhoneDialHelper.normalizeDialTarget("star 312 star 1 pound"))
        assertEquals("*556#", PhoneDialHelper.normalizeDialTarget("*556 hashtag"))
        assertEquals("08012345678", PhoneDialHelper.normalizeDialTarget("080-1234-5678"))
        assertTrue(PhoneDialHelper.isDialableNumberOrCode("*123#"))
        assertTrue(PhoneDialHelper.isDialableNumberOrCode("+2348012345678"))
        assertFalse(PhoneDialHelper.isDialableNumberOrCode("John"))

        assertEquals(1, PhoneDialHelper.parseOrdinalPosition("first video"))
        assertEquals(2, PhoneDialHelper.parseOrdinalPosition("play the second video"))
        assertEquals(3, PhoneDialHelper.parseOrdinalPosition("3rd result"))
        assertNull(PhoneDialHelper.parseOrdinalPosition("Davido"))
    }

    @Test
    fun `call and star dial commands route locally unless targeting messaging apps or multi step`() {
        val callContact = JarvisCommandProcessor.processCommand(
            rawCommand = "call John",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("DEVICE_CALL_OR_DIAL", callContact.intentName)
        assertEquals("CALL_OR_DIAL", callContact.deviceAction?.type)
        assertEquals("John", callContact.deviceAction?.arg1)

        val dialUssd = JarvisCommandProcessor.processCommand(
            rawCommand = "dial star 556 hash",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("DEVICE_CALL_OR_DIAL", dialUssd.intentName)
        assertEquals("star 556 hash", dialUssd.deviceAction?.arg1)

        val whatsappCall = JarvisCommandProcessor.processCommand(
            rawCommand = "call John on WhatsApp",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("NEEDS_AI_PLANNING", whatsappCall.intentName)

        val youtubeMultiStep = JarvisCommandProcessor.processCommand(
            rawCommand = "open YouTube, search for Davido then play the second video",
            currentMemory = JarvisMemoryData(),
            requireWakeWord = false
        )
        assertEquals("NEEDS_AI_PLANNING", youtubeMultiStep.intentName)
    }

    @Test
    fun `stop conversation phrases exit follow-up mode without blocking real commands`() {
        assertTrue(JarvisCommandProcessor.isStopConversationPhrase("Alright"))
        assertTrue(JarvisCommandProcessor.isStopConversationPhrase("all right thank you"))
        assertTrue(JarvisCommandProcessor.isStopConversationPhrase("Tony stop listening", "tony"))
        assertTrue(JarvisCommandProcessor.isStopConversationPhrase("that's all"))
        assertTrue(JarvisCommandProcessor.isStopConversationPhrase("Goodbye"))

        assertFalse(JarvisCommandProcessor.isStopConversationPhrase("alright open YouTube"))
        assertFalse(JarvisCommandProcessor.isStopConversationPhrase("subscribe for mobile data"))
    }

    @Test
    fun `learned skill matching and video skill JSON parser work cleanly`() {
        val rawAiJson = """
            ```json
            {
              "summary": "Dials *312# and buys the 1GB daily plan.",
              "steps": [
                {"stepNumber": 1, "verb": "CALL", "target": "*312#", "value": "", "description": "Dial *312# USSD menu"},
                {"stepNumber": 2, "verb": "TYPE", "target": "input", "value": "1", "description": "Enter 1 for Data Plans"},
                {"stepNumber": 3, "verb": "TAP", "target": "Send", "value": "", "description": "Tap Send"}
              ]
            }
            ```
        """.trimIndent()
        val (summary, steps) = VideoCommandLearner.parseLearnedSkillJson(
            rawText = rawAiJson,
            fallbackTrigger = "subscribe for mobile data"
        )
        assertEquals("Dials *312# and buys the 1GB daily plan.", summary)
        assertEquals(3, steps.size)
        assertEquals("CALL", steps[0].verb)
        assertEquals("*312#", steps[0].target)

        val skills = listOf(
            LearnedCommandSkill(
                triggerCommand = "subscribe for mobile data",
                summary = summary,
                steps = steps
            ),
            LearnedCommandSkill(
                triggerCommand = "pay electricity bill",
                summary = "Pays utility bill",
                steps = listOf(LearnedActionStep(1, "OPEN", "Bank App", "", "Open Bank App"))
            )
        )

        val exact = JarvisCommandProcessor.findMatchingLearnedSkill("subscribe for mobile data", skills)
        assertNotNull(exact)
        assertEquals("subscribe for mobile data", exact?.triggerCommand)

        val prefixed = JarvisCommandProcessor.findMatchingLearnedSkill("please run subscribe for mobile data", skills)
        assertNotNull(prefixed)
        assertEquals("subscribe for mobile data", prefixed?.triggerCommand)

        val unmatched = JarvisCommandProcessor.findMatchingLearnedSkill("what is the weather today", skills)
        assertNull(unmatched)
    }

    @Test
    fun `orb visual config respects border off, defaults, and clamped ranges`() {
        val defaultCfg = OrbVisualConfig()
        assertEquals(200, defaultCfg.orbSizeDp)
        assertTrue(defaultCfg.showBorder)
        assertTrue(defaultCfg.hasVisibleBorder)
        assertEquals(FloatingOrbBackground.TRANSPARENT, defaultCfg.floatingBackground)

        val borderOff = defaultCfg.copy(showBorder = false)
        assertFalse(borderOff.hasVisibleBorder)

        val borderNone = defaultCfg.copy(showBorder = true, borderColor = OrbBorderColorOption.NONE)
        assertFalse(borderNone.hasVisibleBorder)

        val clamped = OrbVisualConfig(orbSizeDp = 999, borderThicknessDp = 25f).sanitized()
        assertEquals(OrbVisualConfig.MAX_ORB_SIZE_DP, clamped.orbSizeDp)
        assertEquals(OrbVisualConfig.MAX_BORDER_THICKNESS_DP, clamped.borderThicknessDp, 0.01f)
        assertEquals(80, OrbSizePreset.SMALL.dp)
        assertEquals(140, OrbSizePreset.MEDIUM.dp)
        assertEquals(200, OrbSizePreset.LARGE.dp)
        assertEquals(260, OrbSizePreset.EXTRA_LARGE.dp)
    }

    @Test
    fun `conversation memory persists turns, caps history, and resolves pronouns like ok play it`() {
        var snapshot = ConversationMemorySnapshot()
        snapshot = ConversationMemoryHelper.appendTurn(
            snapshot = snapshot,
            userText = "Has Davido released any new song?",
            assistantText = "Yes, Davido recently released the song \"With You\" featuring Omah Lay."
        )
        assertEquals(1, snapshot.turns.size)
        assertTrue(snapshot.entities.any { it.type == RememberedEntityType.SONG && it.label.contains("With You") })

        val resolvedPlay = ConversationMemoryHelper.resolveEntityReference("Ok play it", snapshot)
        assertNotNull(resolvedPlay.directYouTubePlayQuery)
        assertTrue(resolvedPlay.directYouTubePlayQuery!!.contains("With You"))
        assertTrue(resolvedPlay.resolvedPrompt.contains("Open YouTube"))

        val roundTrip = ConversationMemoryHelper.deserialize(ConversationMemoryHelper.serialize(snapshot))
        assertEquals(snapshot.turns.size, roundTrip.turns.size)
        assertEquals(snapshot.primaryEntityLabel, roundTrip.primaryEntityLabel)

        var bigSnapshot = ConversationMemorySnapshot()
        for (i in 1..35) {
            bigSnapshot = ConversationMemoryHelper.appendTurn(
                bigSnapshot,
                userText = "Question number $i about Topic$i",
                assistantText = "Answer $i about Topic$i"
            )
        }
        assertEquals(ConversationMemoryHelper.MAX_TURNS, bigSnapshot.turns.size)
        assertTrue(bigSnapshot.entities.size <= ConversationMemoryHelper.MAX_ENTITIES)
        val (turnsBlock, _) = ConversationMemoryHelper.formatContextForAi(bigSnapshot)
        assertTrue(turnsBlock.contains("Question number 35"))
        assertFalse(turnsBlock.contains("Question number 5\n"))

        assertTrue(ConversationMemoryHelper.isForgetEverythingCommand("Mars forget everything"))
        assertTrue(ConversationMemoryHelper.isForgetEverythingCommand("forget everything"))
        assertFalse(ConversationMemoryHelper.isForgetEverythingCommand("play that song"))
    }

    @Test
    fun `auto chat parser handles start, live injection, stop, and chrome filtering`() {
        assertEquals(
            AutoChatCommand.StartCurrentScreen,
            AutoChatParser.parseCommand("Mars, chat this person for me")
        )
        assertEquals(
            AutoChatCommand.StartNamedContact("John", "WhatsApp"),
            AutoChatParser.parseCommand("Mars, chat John on WhatsApp")
        )
        assertEquals(
            AutoChatCommand.InjectMessage("I dey come"),
            AutoChatParser.parseCommand("Mars, tell am say I dey come", isAutoChatCurrentlyActive = true)
        )
        assertEquals(
            AutoChatCommand.Stop,
            AutoChatParser.parseCommand("Mars stop", isAutoChatCurrentlyActive = true)
        )

        val parsed = AutoChatParser.parseAnalysisJson(
            """
            ```json
            {"contactName":"Tunde","language":"Pidgin","tone":"Casual","styleSummary":"Uses Pidgin slang","reply":"No wahala bro, I dey come!"}
            ```
            """.trimIndent()
        )
        assertNotNull(parsed)
        assertEquals("Pidgin", parsed?.language)
        assertEquals("No wahala bro, I dey come!", parsed?.reply)

        val filtered = AutoChatParser.filterConversationLines(
            rawLines = listOf("Type a message", "10:42 AM", "How far bro?", "I dey come"),
            lastSentReplies = setOf("I dey come")
        )
        assertEquals(listOf("How far bro?"), filtered)
    }

    @Test
    fun `wake word detection supports mars, hey mars, tony, and custom wake word`() {
        assertTrue(JarvisCommandProcessor.containsAnyWakeTrigger("Mars what time is it", "tony"))
        assertTrue(JarvisCommandProcessor.containsAnyWakeTrigger("Hey Mars open YouTube", "tony"))
        assertTrue(JarvisCommandProcessor.containsAnyWakeTrigger("tony open camera", "tony"))
        assertEquals("what time is it", JarvisCommandProcessor.stripAnyWakeTrigger("Mars, what time is it", "tony"))
        assertEquals("open YouTube", JarvisCommandProcessor.stripAnyWakeTrigger("Hey Mars open YouTube", "tony"))
    }

    @Test
    fun `tts cleaner strips emojis, urls, markdown, and special symbols without dropping words`() {
        val raw = """
            ## Hello Tony! 😊🚀
            I don't think it's hard — e.g. **plants** make food... check [this guide](https://example.com/bio) or www.demo.org!
            Use water/sunlight: step 1; step 2 *important* #science @mars `val x = 1`
            ```kotlin
            println("hidden")
            ```
            Symbols: _ | \ < > [ ] { } ~ ^ = + "quoted"
        """.trimIndent()

        val cleaned = TtsCleaner.cleanForSpeech(raw)
        assertFalse(TtsCleaner.containsForbiddenSpeechSymbol(cleaned))
        assertTrue(cleaned.contains("dont"))
        assertTrue(cleaned.contains("its"))
        assertTrue(cleaned.contains("for example"))
        assertTrue(cleaned.contains("pause"))
        assertTrue(cleaned.contains("water or sunlight"))
        assertTrue(cleaned.contains("this guide"))
        assertFalse(cleaned.contains("https://"))
        assertFalse(cleaned.contains("www.demo.org"))
        assertFalse(cleaned.contains("println"))
        assertFalse(cleaned.contains("😊"))
        assertFalse(cleaned.contains("🚀"))
    }

    @Test
    fun `tts cleaner splits long explanation into continuous bounded chunks`() {
        val longText = TtsCleaner.cleanForSpeech(
            "Photosynthesis is the biological process plants use to turn sunlight into chemical energy. " +
                "First, chlorophyll inside leaf chloroplasts absorbs red and blue light from the sun. " +
                "Next, roots pull water up through the xylem while tiny stomata take in carbon dioxide from the air. " +
                "Inside the thylakoid membranes, light energy splits water molecules and releases oxygen gas. " +
                "That energy also creates ATP and NADPH carrier molecules that power the next stage. " +
                "Then, during the Calvin cycle in the stroma, those carriers assemble carbon dioxide into glucose sugar. " +
                "Plants use that glucose for growth, repair, and energy storage as starch or cellulose. " +
                "Without photosynthesis, Earth would not have breathable oxygen or the base of most food webs."
        )

        val chunks = TtsCleaner.splitIntoSpeechChunks(longText, maxChunkChars = 260, maxSentencesPerChunk = 3)
        assertTrue("Expected multiple chunks for long answer, got ${chunks.size}", chunks.size >= 3)
        assertTrue(chunks.all { it.isNotBlank() && it.length <= 260 })
        val rejoined = chunks.joinToString(" ")
        assertEquals(longText, rejoined)
    }

    @Test
    fun `tts voice selector prefers high quality en-NG and en-US voices and separates mars and luna`() {
        val voices = listOf(
            TtsVoiceOption("en-gb-x-gba-local", "UK Female", "en-GB", isHighQuality = false, requiresNetwork = false, qualityScore = 300),
            TtsVoiceOption("en-ng-x-tfn-local", "Nigeria Female", "en-NG", isHighQuality = true, requiresNetwork = false, qualityScore = 400),
            TtsVoiceOption("en-ng-x-tfb-local", "Nigeria Male", "en-NG", isHighQuality = true, requiresNetwork = false, qualityScore = 400),
            TtsVoiceOption("en-us-x-tpd-network", "US Male HD", "en-US", isHighQuality = true, requiresNetwork = true, qualityScore = 500)
        )

        val (mars, luna) = TtsVoiceSelector.pickDistinctVoiceNames(voices)
        assertNotNull(mars)
        assertNotNull(luna)
        assertNotEquals(mars, luna)
        assertEquals("en-ng-x-tfb-local", mars)
        assertEquals("en-ng-x-tfn-local", luna)

        val twoGeneric = listOf(
            TtsVoiceOption("en-us-a", "Voice A", "en-US", true, false, 400),
            TtsVoiceOption("en-us-b", "Voice B", "en-US", true, false, 400)
        )
        val (m2, l2) = TtsVoiceSelector.pickDistinctVoiceNames(twoGeneric)
        assertNotEquals(m2, l2)

        val offlineOnly = TtsVoiceSelector.pickDistinctVoiceNames(
            options = listOf(
                TtsVoiceOption("en-us-x-tpd-network", "US Net", "en-US", true, true, 500),
                TtsVoiceOption("en-us-x-iol-local", "US Local", "en-US", true, false, 400)
            ),
            preferredMars = "en-us-x-tpd-network",
            offlineOnly = true
        )
        assertEquals("en-us-x-iol-local", offlineOnly.first)
    }

    @Test
    fun `task checkpoint helper advances silently without restarting from step zero`() {
        val cp = TaskCheckpointHelper.advanceCheckpoint(
            planId = "plan-1",
            rawCommand = "Open TikTok, go to profile, check followers",
            completedStepIndex = 0,
            totalSteps = 3,
            targetAppName = "TikTok",
            nowMs = 12345L
        )
        assertEquals(0, cp.lastCompletedStepIndex)
        assertEquals(1, cp.nextStepIndex)
        assertEquals(1, TaskCheckpointHelper.resumeIndexFor(cp))

        val restored = TaskCheckpointHelper.deserialize(TaskCheckpointHelper.serialize(cp))
        assertEquals(cp, restored)

        val cp2 = TaskCheckpointHelper.advanceCheckpoint(
            planId = "plan-1",
            rawCommand = "Open TikTok, go to profile, check followers",
            completedStepIndex = 1,
            totalSteps = 3,
            targetAppName = "TikTok"
        )
        assertEquals(2, TaskCheckpointHelper.resumeIndexFor(cp2))
        assertTrue(TaskCheckpointHelper.shouldSpeakCalmWaitingMessage(false))
        assertFalse(TaskCheckpointHelper.shouldSpeakCalmWaitingMessage(true))
        assertEquals(
            "TikTok is still loading, I will wait a moment and try again.",
            TaskCheckpointHelper.calmWaitingMessage("TikTok")
        )
    }

    @Test
    fun `ai response cache hits exact and similar questions within 1 hour, expires after 1 hour, and bypasses live or screen queries`() {
        val cache = AiResponseCache(ttlMs = AiResponseCacheHelper.DEFAULT_TTL_MS, maxEntries = 10)
        val t0 = 1_000_000L
        cache.put(
            rawPrompt = "Mars, can you explain how photosynthesis works in green plants?",
            answer = "Photosynthesis converts sunlight, water, and carbon dioxide into glucose and oxygen.",
            providerUsed = "Using Gemini",
            nowMs = t0
        )

        val exact = cache.get("how photosynthesis works in green plants", nowMs = t0 + 60_000L)
        assertNotNull(exact)
        assertTrue(exact!!.answer.contains("sunlight"))

        val similar = cache.get("please tell me how photosynthesis works in green plants!", nowMs = t0 + 1_800_000L)
        assertNotNull(similar)

        val expired = cache.get("how photosynthesis works in green plants", nowMs = t0 + 3_600_001L)
        assertNull(expired)

        assertTrue(AiResponseCacheHelper.shouldBypassCache("What time is it right now?"))
        assertTrue(AiResponseCacheHelper.shouldBypassCache("What is on my screen?", isScreenQuestion = true))
        assertTrue(AiResponseCacheHelper.shouldBypassCache("Tell me more about it", hasPronounReference = true))
        assertTrue(AiResponseCacheHelper.shouldBypassCache("Open TikTok"))
        assertFalse(AiResponseCacheHelper.shouldBypassCache("What is photosynthesis?"))
    }

    @Test
    fun `stream speech buffer emits plain text early and holds json action plans quietly`() {
        val plain = StreamSpeechBuffer()
        val first = plain.append("Photosynthesis is the process plants use, ")
        assertEquals(StreamSpeechBuffer.Mode.PLAIN_STREAM, plain.mode)
        assertTrue("Expected early first-clause emission for fast TTS, got $first", first.isNotEmpty())
        val mid = plain.append("turning sunlight into chemical energy. ")
        assertTrue(mid.isNotEmpty())
        val tail = plain.append("It also releases oxygen.") + plain.flushRemaining()
        assertTrue(tail.joinToString(" ").contains("oxygen"))

        val jsonBuf = StreamSpeechBuffer()
        assertTrue(jsonBuf.append("  {\"spokenReply\":\"Opening TikTok.\",").isEmpty())
        assertEquals(StreamSpeechBuffer.Mode.JSON_HOLD, jsonBuf.mode)
        assertTrue(jsonBuf.append("\"actions\":[{\"verb\":\"OPEN\",\"target\":\"TikTok\"}]}").isEmpty())
        assertTrue(jsonBuf.flushRemaining().isEmpty())

        val fencedBuf = StreamSpeechBuffer()
        assertTrue(fencedBuf.append("```json\n{\"spokenReply\":\"Done.\"}\n```").isEmpty())
        assertEquals(StreamSpeechBuffer.Mode.JSON_HOLD, fencedBuf.mode)
    }

    @Test
    fun `conversation memory uses 30 turns with no 30 second expiry`() {
        assertEquals(30, ConversationMemoryHelper.MAX_TURNS)
        assertEquals(30, ConversationMemoryHelper.AI_CONTEXT_TURNS)

        var snap = ConversationMemorySnapshot()
        val veryOldBase = 10_000L
        for (i in 1..30) {
            snap = ConversationMemoryHelper.appendTurn(
                snapshot = snap,
                userText = "Turn $i question",
                assistantText = "Turn $i reply",
                timestamp = veryOldBase + i * 1_000L
            )
        }
        assertEquals(30, snap.turns.size)
        val (formatted, _) = ConversationMemoryHelper.formatContextForAi(snap)
        assertTrue(formatted.contains("Turn 1 question"))
        assertTrue(formatted.contains("Turn 30 question"))
    }

    @Test
    fun `explain mode helper matches only search-and-explain or explain-this and lock screen gate uses system unlock wording`() {
        val req1 = ExplainModeHelper.parseExplainRequest("Search for photosynthesis and explain it")
        assertNotNull(req1)
        assertEquals("photosynthesis", req1!!.searchQuery)
        assertFalse(req1.explainCurrentScreen)

        val req2 = ExplainModeHelper.parseExplainRequest("explain this")
        assertNotNull(req2)
        assertNull(req2!!.searchQuery)
        assertTrue(req2.explainCurrentScreen)

        assertNull(ExplainModeHelper.parseExplainRequest("What is photosynthesis?"))
        assertNull(ExplainModeHelper.parseExplainRequest("Explain photosynthesis"))
        assertNull(ExplainModeHelper.parseExplainRequest("Search for Davido"))
        assertNull(ExplainModeHelper.parseExplainRequest("Open TikTok and go to my profile"))

        assertFalse(ExplainModeHelper.planRequiresUnlock(emptyList()))
        assertFalse(
            ExplainModeHelper.planRequiresUnlock(
                listOf(UniversalPlanStep(stepNumber = 1, verb = UniversalVerb.TURN_ON, target = "flashlight", description = "Turn on flashlight"))
            )
        )
        assertFalse(
            ExplainModeHelper.planRequiresUnlock(
                listOf(UniversalPlanStep(stepNumber = 1, verb = UniversalVerb.INCREASE, target = "volume", description = "Increase volume"))
            )
        )
        assertTrue(
            ExplainModeHelper.planRequiresUnlock(
                listOf(UniversalPlanStep(stepNumber = 1, verb = UniversalVerb.OPEN, target = "TikTok", description = "Open TikTok"))
            )
        )
        assertTrue(
            ExplainModeHelper.planRequiresUnlock(
                listOf(UniversalPlanStep(stepNumber = 1, verb = UniversalVerb.TAP, target = "profile", description = "Tap profile"))
            )
        )

        assertEquals(
            "This needs your phone unlocked first. Please use your fingerprint to unlock.",
            ExplainModeHelper.unlockPromptMessage(hasBiometric = true)
        )
        assertEquals(
            "This needs your phone unlocked first. Please enter your PIN or pattern.",
            ExplainModeHelper.unlockPromptMessage(hasBiometric = false)
        )

        // Default ON settings for lock screen orb and visual guide
        assertTrue(OrbVisualConfig().showOrbOnLockScreen)
        val defaultSettings = JarvisSettings()
        assertTrue(defaultSettings.showMousePointer)
        assertTrue(defaultSettings.showExplainHighlight)
        assertTrue(defaultSettings.explainAutoScroll)
    }

    @Test
    fun `particle orb is strictly capped at 80 particles and 0_5s cache guard and context classifier work`() {
        assertEquals(80, ParticleFaceView.MAX_PARTICLES)
        val total = ParticleFaceView.EYE_PARTICLE_COUNT * 2 +
            ParticleFaceView.MOUTH_PARTICLE_COUNT +
            ParticleFaceView.HALO_PARTICLE_COUNT
        assertEquals(80, total)
        assertTrue(total <= ParticleFaceView.MAX_PARTICLES)

        assertEquals(500L, AiResponseCacheHelper.CACHE_LOOKUP_TIMEOUT_MS)
        assertEquals(500L, AiResponseCacheHelper.DUPLICATE_COMMAND_WINDOW_MS)

        val guard = DuplicateCommandGuard(windowMs = 500L)
        assertFalse(guard.shouldSuppress("What is gravity?", nowMs = 1_000L))
        assertTrue(guard.shouldSuppress("what is gravity", nowMs = 1_250L))
        assertTrue(guard.shouldSuppress("Mars, what is gravity!", nowMs = 1_499L))
        assertFalse(guard.shouldSuppress("What is gravity?", nowMs = 1_500L))
        assertFalse(guard.shouldSuppress("What is photosynthesis?", nowMs = 1_600L))

        // Pure knowledge questions bypass heavy device/app/contact IPC
        assertFalse(AiResponseCacheHelper.needsDeviceActionContext("What is the capital of France?"))
        assertFalse(AiResponseCacheHelper.needsDeviceActionContext("Explain photosynthesis simply"))
        // Device actions, pronouns, and USSD codes still gather context
        assertTrue(AiResponseCacheHelper.needsDeviceActionContext("Open YouTube and search for Davido"))
        assertTrue(AiResponseCacheHelper.needsDeviceActionContext("Call Mom"))
        assertTrue(AiResponseCacheHelper.needsDeviceActionContext("Dial *312#"))
        assertTrue(AiResponseCacheHelper.needsDeviceActionContext("What is on my screen?"))
        assertTrue(AiResponseCacheHelper.needsDeviceActionContext("Play it"))

        // Short first sentence streams immediately for low-latency TTS
        val shortBuf = StreamSpeechBuffer()
        val emitted = shortBuf.append("Sure! ")
        assertEquals(listOf("Sure!"), emitted)
        val nextEmitted = shortBuf.append("Paris is the capital of France. ")
        assertEquals(listOf("Paris is the capital of France."), nextEmitted)
    }

    @Test
    fun `voice turn gate enforces 1_5s silence, rms guard, hold to talk, segment merge, wait pause, and mars hide`() {
        assertEquals(1_500L, VoiceTurnGateHelper.SILENCE_COMMIT_DELAY_MS)
        assertEquals(12_000L, VoiceTurnGateHelper.PAUSE_EXTEND_LISTEN_MS)

        val t0 = 10_000L
        // Too early (< 1.5s silence)
        assertFalse(
            VoiceTurnGateHelper.shouldCommitSpeechTurn(
                accumulatedText = "Open YouTube",
                lastSpeechActivityMs = t0,
                nowMs = t0 + 1_499L,
                currentNormalizedRms = 0.05f,
                isHoldToTalkHeld = false
            )
        )
        // Exact 1.5s silence with quiet mic -> commit
        assertTrue(
            VoiceTurnGateHelper.shouldCommitSpeechTurn(
                accumulatedText = "Open YouTube",
                lastSpeechActivityMs = t0,
                nowMs = t0 + 1_500L,
                currentNormalizedRms = 0.10f,
                isHoldToTalkHeld = false
            )
        )
        // User voice still active (RMS >= threshold) -> NEVER commit
        assertFalse(
            VoiceTurnGateHelper.shouldCommitSpeechTurn(
                accumulatedText = "Open YouTube",
                lastSpeechActivityMs = t0,
                nowMs = t0 + 2_500L,
                currentNormalizedRms = VoiceTurnGateHelper.VOICE_ACTIVE_RMS_THRESHOLD,
                isHoldToTalkHeld = false
            )
        )
        // Hold-to-talk button still pressed -> NEVER commit
        assertFalse(
            VoiceTurnGateHelper.shouldCommitSpeechTurn(
                accumulatedText = "Open YouTube",
                lastSpeechActivityMs = t0,
                nowMs = t0 + 5_000L,
                currentNormalizedRms = 0f,
                isHoldToTalkHeld = true
            )
        )
        // Blank text -> NEVER commit
        assertFalse(
            VoiceTurnGateHelper.shouldCommitSpeechTurn(
                accumulatedText = "   ",
                lastSpeechActivityMs = t0,
                nowMs = t0 + 5_000L,
                currentNormalizedRms = 0f,
                isHoldToTalkHeld = false
            )
        )

        // Segment merging across recognizer restarts avoids duplication
        assertEquals(
            "Open YouTube search for Davido",
            VoiceTurnGateHelper.mergeSpeechSegments("Open YouTube", "search for Davido")
        )
        assertEquals(
            "Open YouTube and search for Davido",
            VoiceTurnGateHelper.mergeSpeechSegments("Open YouTube and", "and search for Davido")
        )
        assertEquals(
            "Open YouTube",
            VoiceTurnGateHelper.mergeSpeechSegments("Open YouTube", "open youtube")
        )
        assertEquals(
            "Open YouTube search for Davido",
            VoiceTurnGateHelper.mergeSpeechSegments("Open YouTube", "Open YouTube search for Davido")
        )

        // Pause / "Wait" / "Hold on" phrases
        assertTrue(VoiceTurnGateHelper.isPauseHoldOnPhrase("Wait"))
        assertTrue(VoiceTurnGateHelper.isPauseHoldOnPhrase("Hold on"))
        assertTrue(VoiceTurnGateHelper.isPauseHoldOnPhrase("Mars, hold on a second!"))
        assertTrue(VoiceTurnGateHelper.isPauseHoldOnPhrase("Hey Mars wait"))
        assertFalse(VoiceTurnGateHelper.isPauseHoldOnPhrase("What is the weight of the earth?"))
        assertFalse(VoiceTurnGateHelper.isPauseHoldOnPhrase("Wait for YouTube to load and tap first video"))

        // Hide / Show orb phrases (including "Mars hide" after wake-trigger stripping)
        assertTrue(JarvisCommandProcessor.isHideOrbPhrase("Hide Orb", "tony"))
        assertTrue(JarvisCommandProcessor.isHideOrbPhrase("Mars hide", "tony"))
        assertTrue(JarvisCommandProcessor.isHideOrbPhrase("Hey Mars, hide!", "tony"))
        assertTrue(JarvisCommandProcessor.isHideOrbPhrase("mars hide orb", "tony"))
        assertTrue(JarvisCommandProcessor.isHideOrbPhrase("turn off floating orb", "tony"))
        assertFalse(JarvisCommandProcessor.isHideOrbPhrase("hide", "tony"))
        assertFalse(JarvisCommandProcessor.isHideOrbPhrase("how to hide files on android", "tony"))
        assertTrue(JarvisCommandProcessor.isShowOrbPhrase("Show orb", "tony"))
        assertTrue(JarvisCommandProcessor.isShowOrbPhrase("Mars show orb", "tony"))
    }

    @Test
    fun notificationMessageParser_extractsGroupsSelfRepliesAndSkipsNoise() {
        val waGroup = NotificationMessageParser.parse(
            rawTitle = "Editors hub (3 messages): Paul",
            rawText = "You can't understand",
            appLabel = "WhatsApp",
            postTime = 1000L
        )
        assertTrue(waGroup.isGroupConversation)
        assertEquals("Editors hub", waGroup.conversationTitle)
        assertEquals("Paul", waGroup.senderName)
        assertEquals("You can't understand", waGroup.text)
        assertFalse(waGroup.isFromSelf)
        assertFalse(waGroup.isSystemNoise)

        val tgGroup = NotificationMessageParser.parse(
            rawTitle = "Paul (Editors hub)",
            rawText = "Hey team",
            appLabel = "Telegram"
        )
        assertTrue(tgGroup.isGroupConversation)
        assertEquals("Editors hub", tgGroup.conversationTitle)
        assertEquals("Paul", tgGroup.senderName)

        // 1-on-1 message containing a colon must NOT be misparsed as "Sender: body"
        val oneOnOneColon = NotificationMessageParser.parse(
            rawTitle = "Paul",
            rawText = "Note: call me later",
            appLabel = "WhatsApp"
        )
        assertFalse(oneOnOneColon.isGroupConversation)
        assertEquals("Paul", oneOnOneColon.senderName)
        assertEquals("Note: call me later", oneOnOneColon.text)

        val igDm = NotificationMessageParser.parse(
            rawTitle = "Instagram",
            rawText = "Ada: are you free?",
            appLabel = "Instagram"
        )
        assertEquals("Ada", igDm.senderName)
        assertEquals("are you free?", igDm.text)

        val selfMsg = NotificationMessageParser.parse(
            rawTitle = "Paul",
            rawText = "You: on my way",
            selfDisplayName = "Tony",
            appLabel = "WhatsApp"
        )
        assertTrue(selfMsg.isFromSelf)

        val replyToSelf = NotificationMessageParser.parse(
            rawTitle = "Editors hub: Paul",
            rawText = "Sure thing",
            rawSubText = "Paul replied to your message",
            appLabel = "WhatsApp"
        )
        assertTrue(replyToSelf.isReplyToSelf)

        assertTrue(NotificationMessageParser.parse("WhatsApp", "Checking for new messages").isSystemNoise)
        assertTrue(NotificationMessageParser.parse("WhatsApp", "2 new messages").isSystemNoise)
        assertTrue(NotificationMessageParser.parse("WhatsApp", "3 messages from 2 chats").isSystemNoise)
    }

    @Test
    fun autoChatPolicy_enforcesScopesSecurityGroupRulesDedupAndFormatting() {
        // App scopes
        assertTrue(AutoChatPolicy.matchesScope("com.whatsapp", AutoChatAppScope.WHATSAPP))
        assertTrue(AutoChatPolicy.matchesScope("com.whatsapp.w4b", AutoChatAppScope.WHATSAPP))
        assertFalse(AutoChatPolicy.matchesScope("org.telegram.messenger", AutoChatAppScope.WHATSAPP))
        assertTrue(AutoChatPolicy.matchesScope("org.telegram.messenger", AutoChatAppScope.TELEGRAM))
        assertTrue(AutoChatPolicy.matchesScope("com.instagram.android", AutoChatAppScope.INSTAGRAM))
        assertTrue(AutoChatPolicy.matchesScope("com.zhiliaoapp.musically", AutoChatAppScope.ALL_APPS))
        assertFalse(AutoChatPolicy.matchesScope("", AutoChatAppScope.ALL_APPS))

        // App tiers & banking/secure blocklist
        assertEquals(AutoChatAppReplyTier.FULL_AUTO_REPLY, AutoChatPolicy.classifyApp("com.whatsapp"))
        assertEquals(AutoChatAppReplyTier.FULL_AUTO_REPLY, AutoChatPolicy.classifyApp("com.whatsapp.w4b"))
        assertEquals(AutoChatAppReplyTier.FULL_AUTO_REPLY, AutoChatPolicy.classifyApp("org.telegram.messenger"))
        assertEquals(AutoChatAppReplyTier.FULL_AUTO_REPLY, AutoChatPolicy.classifyApp("com.google.android.apps.messaging"))
        assertEquals(AutoChatAppReplyTier.TRY_SOCIAL_REPLY, AutoChatPolicy.classifyApp("com.instagram.android"))
        assertEquals(AutoChatAppReplyTier.TRY_SOCIAL_REPLY, AutoChatPolicy.classifyApp("com.zhiliaoapp.musically"))
        assertEquals(AutoChatAppReplyTier.READ_ONLY_OTHER, AutoChatPolicy.classifyApp("com.google.android.gm"))
        assertEquals(AutoChatAppReplyTier.BLOCKED_SECURE, AutoChatPolicy.classifyApp("com.opay.wallet"))
        assertEquals(AutoChatAppReplyTier.BLOCKED_SECURE, AutoChatPolicy.classifyApp("com.kudabank.app"))
        assertEquals(AutoChatAppReplyTier.BLOCKED_SECURE, AutoChatPolicy.classifyApp("com.paypal.android.p2pmobile"))
        assertEquals(AutoChatAppReplyTier.BLOCKED_SECURE, AutoChatPolicy.classifyApp("com.google.android.apps.authenticator2"))
        assertEquals(AutoChatAppReplyTier.BLOCKED_SECURE, AutoChatPolicy.classifyApp("com.teamapt.moniepoint"))

        // Sensitive OTP / bank alert guard
        assertTrue(AutoChatPolicy.isSensitiveOtpOrBankAlert("Your verification code is 482910"))
        assertTrue(AutoChatPolicy.isSensitiveOtpOrBankAlert("Debit alert: N5,000. Avail bal: N20,000"))
        assertFalse(AutoChatPolicy.isSensitiveOtpOrBankAlert("See you at 5pm"))

        // Group vs 1-on-1 rule
        assertTrue(
            AutoChatPolicy.shouldReplyToGroupMessage(
                isGroupConversation = false,
                replyToAllInGroup = false,
                messageText = "Hey there",
                isReplyToSelf = false,
                operatorName = "Tony"
            )
        )
        assertFalse(
            AutoChatPolicy.shouldReplyToGroupMessage(
                isGroupConversation = true,
                replyToAllInGroup = false,
                messageText = "Anyone free later?",
                isReplyToSelf = false,
                operatorName = "Tony"
            )
        )
        assertFalse(
            AutoChatPolicy.shouldReplyToGroupMessage(
                isGroupConversation = true,
                replyToAllInGroup = false,
                messageText = "Antonio is coming",
                isReplyToSelf = false,
                operatorName = "Tony"
            )
        )
        assertTrue(
            AutoChatPolicy.shouldReplyToGroupMessage(
                isGroupConversation = true,
                replyToAllInGroup = false,
                messageText = "Hey @Tony check this",
                isReplyToSelf = false,
                operatorName = "Tony"
            )
        )
        assertTrue(
            AutoChatPolicy.shouldReplyToGroupMessage(
                isGroupConversation = true,
                replyToAllInGroup = false,
                messageText = "Can tony send the file?",
                isReplyToSelf = false,
                operatorName = "Tony"
            )
        )
        assertTrue(
            AutoChatPolicy.shouldReplyToGroupMessage(
                isGroupConversation = true,
                replyToAllInGroup = false,
                messageText = "Okay cool",
                isReplyToSelf = true,
                operatorName = "Tony"
            )
        )
        assertTrue(
            AutoChatPolicy.shouldReplyToGroupMessage(
                isGroupConversation = true,
                replyToAllInGroup = true,
                messageText = "Random group message",
                isReplyToSelf = false,
                operatorName = "Tony"
            )
        )

        // Max 2 sentences with decimal preservation & wrapper stripping
        assertEquals(
            "Send 2.5 units. Thanks!",
            AutoChatPolicy.enforceMaxTwoSentences("Reply: \"Send **2.5** units. Thanks! Extra sentence here.\"")
        )

        // Dedup message ID uses stable messageTimestamp over volatile postTime
        val msgA = ActiveNotificationInfo(
            key = "0|com.whatsapp|1|null|100",
            appPackage = "com.whatsapp",
            appLabel = "WhatsApp",
            title = "Paul",
            text = "Hello",
            postTime = 1_000L,
            senderName = "Paul",
            messageTimestamp = 5_000L
        )
        val msgAReposted = msgA.copy(postTime = 9_999L)
        val msgB = msgA.copy(messageTimestamp = 6_000L)
        assertEquals(AutoChatPolicy.buildMessageId(msgA), AutoChatPolicy.buildMessageId(msgAReposted))
        assertNotEquals(AutoChatPolicy.buildMessageId(msgA), AutoChatPolicy.buildMessageId(msgB))

        // Debug log format
        assertEquals(
            "[13:52:01] Saw message from Paul: 'You can't understand' -> Generated reply -> Sent: Yes",
            AutoChatPolicy.formatDebugEntry(
                timeLabel = "13:52:01",
                sender = "Paul",
                messagePreview = "You can't understand",
                detail = "Generated reply -> Sent: Yes"
            )
        )
    }

    @Test
    fun autoChatParserAndUiState_parseNewCommandsAndBuildBannerText() {
        assertEquals(AutoChatCommand.SetReplyToAllInGroup(true), AutoChatParser.parseCommand("Reply to all in this group"))
        assertEquals(AutoChatCommand.SetReplyToAllInGroup(false), AutoChatParser.parseCommand("Reply only to mentions"))
        assertEquals(AutoChatCommand.StartCurrentScreen, AutoChatParser.parseCommand("Chat this group for me"))
        assertEquals(AutoChatCommand.StartAppScope(null), AutoChatParser.parseCommand("Start auto chat"))
        assertEquals(AutoChatCommand.StartAppScope(AutoChatAppScope.WHATSAPP), AutoChatParser.parseCommand("Chat for me in WhatsApp"))
        assertEquals(AutoChatCommand.StartAppScope(AutoChatAppScope.TELEGRAM), AutoChatParser.parseCommand("Chat for me in Telegram"))
        assertEquals(AutoChatCommand.StartAppScope(AutoChatAppScope.INSTAGRAM), AutoChatParser.parseCommand("Chat for me in Instagram"))
        assertEquals(AutoChatCommand.StartAppScope(AutoChatAppScope.ALL_APPS), AutoChatParser.parseCommand("Chat for me in All Apps"))

        val activeGroup = AutoChatUiState(
            isActive = true,
            contactName = "Editors hub",
            appLabel = "WhatsApp",
            messagesSent = 1,
            isGroupChat = true,
            replyToAllInGroup = false
        )
        assertEquals("Chatting Editors hub on WhatsApp - 1 sent", activeGroup.bannerHeadline)
        assertEquals("Waiting for mention in group...", activeGroup.bannerSubtitle)

        val waitingScope = AutoChatUiState(
            isActive = true,
            appScope = AutoChatAppScope.TELEGRAM,
            messagesSent = 0
        )
        assertEquals("Waiting for messages in Telegram - 0 sent", waitingScope.bannerHeadline)
    }

    @Test
    fun screenCommandHelper_parsesCloseNowAndCurrentScreenActions() {
        // Close now / force stop
        assertTrue(com.example.voice.ScreenCommandHelper.isCloseNowCommand("Close now"))
        assertTrue(com.example.voice.ScreenCommandHelper.isCloseNowCommand("Mars, close now!"))
        assertTrue(com.example.voice.ScreenCommandHelper.isCloseNowCommand("Hey Mars force stop now"))
        assertTrue(com.example.voice.ScreenCommandHelper.isCloseNowCommand("Close yourself now"))
        assertFalse(com.example.voice.ScreenCommandHelper.isCloseNowCommand("Close YouTube"))
        assertFalse(com.example.voice.ScreenCommandHelper.isCloseNowCommand("Close the ad on the current screen"))

        // "[Action] on the current screen" / "on the screen"
        val adReq = com.example.voice.ScreenCommandHelper.extractScreenAction("Cancel the ad on the current screen")
        assertNotNull(adReq)
        assertEquals(com.example.voice.ScreenActionVerb.DISMISS_AD, adReq!!.verb)

        val playReq = com.example.voice.ScreenCommandHelper.extractScreenAction("Tap play on the screen")
        assertNotNull(playReq)
        assertEquals(com.example.voice.ScreenActionVerb.PLAY, playReq!!.verb)

        val scrollReq = com.example.voice.ScreenCommandHelper.extractScreenAction("Scroll down on the current screen")
        assertNotNull(scrollReq)
        assertEquals(com.example.voice.ScreenActionVerb.SCROLL_DOWN, scrollReq!!.verb)

        val backReq = com.example.voice.ScreenCommandHelper.extractScreenAction("Go back on the screen")
        assertNotNull(backReq)
        assertEquals(com.example.voice.ScreenActionVerb.BACK, backReq!!.verb)

        val typeReq = com.example.voice.ScreenCommandHelper.extractScreenAction("Type hello world on the current screen")
        assertNotNull(typeReq)
        assertEquals(com.example.voice.ScreenActionVerb.TYPE, typeReq!!.verb)
        assertEquals("hello world", typeReq.typeValue)

        val genericReq = com.example.voice.ScreenCommandHelper.extractScreenAction("Press Continue on the current screen")
        assertNotNull(genericReq)
        assertEquals(com.example.voice.ScreenActionVerb.TAP, genericReq!!.verb)
        assertEquals("Continue", genericReq.targetText)

        // Explain mode must NOT be hijacked
        assertNull(com.example.voice.ScreenCommandHelper.extractScreenAction("Explain what is on the screen"))

        // Silent screen node matching
        val nodes = listOf(
            com.example.voice.SilentScreenNode(
                label = "Sponsored Offer - Download Now to save 50 percent on your order today",
                text = "Sponsored Offer - Download Now to save 50 percent on your order today",
                centerX = 540,
                centerY = 900,
                isClickable = true
            ),
            com.example.voice.SilentScreenNode(
                label = "Skip Ad",
                text = "Skip Ad",
                resourceId = "skip_ad_button",
                centerX = 960,
                centerY = 180,
                isClickable = true
            ),
            com.example.voice.SilentScreenNode(
                label = "Continue",
                text = "Continue",
                centerX = 540,
                centerY = 1600,
                isClickable = true
            )
        )
        assertEquals(1, com.example.voice.ScreenCommandHelper.findBestMatchingNodeIndex(adReq, nodes))
        assertEquals(2, com.example.voice.ScreenCommandHelper.findBestMatchingNodeIndex(genericReq, nodes))
    }

    @Test
    fun uiRebuildVerifierAndParser_validateAccessKeyAndClampStyleTokens() {
        assertTrue(com.example.ui.theme.UiRebuildKeyVerifier.verify("V-TYPEMARSREBUILDv8"))
        assertTrue(com.example.ui.theme.UiRebuildKeyVerifier.verify("  V-TYPEMARSREBUILDv8  "))
        assertFalse(com.example.ui.theme.UiRebuildKeyVerifier.verify("wrong-key"))
        assertFalse(com.example.ui.theme.UiRebuildKeyVerifier.verify(""))
        assertFalse(com.example.ui.theme.UiRebuildKeyVerifier.verify("v-typemarsrebuildv8"))

        val parsed = com.example.ui.theme.UiRebuildParser.parseStyleJson(
            rawText = """
                ```json
                {
                  "styleName": "Sapphire Glass",
                  "description": "Cool sapphire frosted cards with bright mint accents.",
                  "primaryHex": "38bdf8",
                  "onPrimaryHex": "#082F49",
                  "secondaryHex": "#0EA5E9",
                  "accentHex": "#34D399",
                  "backgroundHex": "not-a-color",
                  "cardSurfaceHex": "#0F172A",
                  "textPrimaryHex": "#F8FAFC",
                  "cornerRadiusDp": 99,
                  "borderWidthDp": 5.0,
                  "cardAlpha": 0.2,
                  "fontStyle": "clean"
                }
                ```
            """.trimIndent(),
            fallbackPrompt = "Sapphire glass"
        )
        assertTrue(parsed.isCustomActive)
        assertEquals("Sapphire Glass", parsed.styleName)
        assertEquals("#38BDF8", parsed.primaryHex)
        assertEquals("#070B14", parsed.backgroundHex) // invalid hex safely falls back
        assertEquals(30, parsed.cornerRadiusDp) // clamped to 4..30
        assertEquals(2.5f, parsed.borderWidthDp) // clamped to 0.5..2.5
        assertEquals(0.65f, parsed.cardAlpha) // clamped to 0.65..0.98
        assertEquals("clean", parsed.fontStyle)
    }

    @Test
    fun appStyleReferenceDetector_andFullBlueprintParser_workForAnyAppStyle() {
        assertEquals("ChatGPT", com.example.ai.AppStyleReferenceFetcher.detectAppStyleQuery("build like ChatGPT style"))
        assertEquals("TikTok", com.example.ai.AppStyleReferenceFetcher.detectAppStyleQuery("TikTok style"))
        assertEquals("Whatsapp", com.example.ai.AppStyleReferenceFetcher.detectAppStyleQuery("Whatsapp style"))
        assertEquals("Gemini", com.example.ai.AppStyleReferenceFetcher.detectAppStyleQuery("Gemini"))
        assertEquals("Spotify", com.example.ai.AppStyleReferenceFetcher.detectAppStyleQuery("make it look like Spotify"))
        assertEquals("Discord", com.example.ai.AppStyleReferenceFetcher.detectAppStyleQuery("clone Discord UI"))
        assertNull(com.example.ai.AppStyleReferenceFetcher.detectAppStyleQuery("dark blue minimal glass"))

        val blueprint = com.example.ui.theme.UiRebuildParser.parseStyleJson(
            rawText = """
                {
                  "styleName": "ChatGPT Dark",
                  "description": "Minimal dark chat starter layout with floating pill composer.",
                  "primaryHex": "#FFFFFF",
                  "onPrimaryHex": "#000000",
                  "backgroundHex": "#212121",
                  "cardSurfaceHex": "#2F2F2F",
                  "backgroundPattern": "solid",
                  "cardStyle": "filled_flat",
                  "showCardBorder": false,
                  "sharpCorners": false,
                  "fontStyle": "clean",
                  "topBar": {
                    "style": "minimal_centered_pill",
                    "title": "Mars 4o",
                    "showMenuButton": true,
                    "showSettingsButton": true
                  },
                  "bottomNav": {
                    "style": "flat_minimal_bar",
                    "showCenterActionButton": false,
                    "tabLabels": ["Home", "Chats", "Tasks", "You"]
                  },
                  "hero": {
                    "style": "chat_starter_screen",
                    "showOrb": false,
                    "greetingTitle": "What can I help with?",
                    "greetingAlign": "center",
                    "sampleBubbles": [
                      {"role": "assistant", "text": "Ready to assist.", "timestamp": "09:41"}
                    ]
                  },
                  "composer": {
                    "style": "chatgpt_floating_bar",
                    "position": "bottom_pinned",
                    "placeholder": "Ask anything",
                    "showLeadingPlus": true,
                    "showWaveformIcon": true,
                    "cornerRadiusDp": 28
                  },
                  "blocks": [
                    {"type": "hero", "layout": "centered_stack"},
                    {
                      "type": "prompt_suggestions",
                      "layout": "grid_2x2",
                      "title": "Try asking",
                      "items": [
                        {"title": "Scan storage", "subtitle": "Free space", "iconName": "storage", "actionCommand": "SCAN_STORAGE"},
                        {"title": "Open lens", "subtitle": "See screen", "iconName": "lens", "actionCommand": "NEURAL_LENS"}
                      ]
                    }
                  ]
                }
            """.trimIndent(),
            fallbackPrompt = "ChatGPT style",
            sourceMode = "web_search_scan",
            referenceNote = "Scanned 2 online ChatGPT UI screenshots"
        )

        assertEquals("minimal_centered_pill", blueprint.topBar.style)
        assertEquals("Mars 4o", blueprint.topBar.title)
        assertEquals("flat_minimal_bar", blueprint.bottomNav.style)
        assertFalse(blueprint.bottomNav.showCenterActionButton)
        assertEquals("Chats", blueprint.bottomNav.tabLabels[1])
        assertEquals("chat_starter_screen", blueprint.hero.style)
        assertFalse(blueprint.hero.showOrb)
        assertEquals("What can I help with?", blueprint.hero.greetingTitle)
        assertEquals(1, blueprint.hero.sampleBubbles.size)
        assertEquals("chatgpt_floating_bar", blueprint.composer.style)
        assertEquals("bottom_pinned", blueprint.composer.position)
        assertTrue(blueprint.composer.showLeadingPlus)
        assertTrue(blueprint.composer.showWaveformIcon)
        assertEquals(2, blueprint.blocks.size)
        assertEquals("grid_2x2", blueprint.blocks[1].layout)
        assertEquals(2, blueprint.blocks[1].items.size)
        assertEquals("web_search_scan", blueprint.sourceMode)
        assertFalse(blueprint.showCardBorder)
    }
}
