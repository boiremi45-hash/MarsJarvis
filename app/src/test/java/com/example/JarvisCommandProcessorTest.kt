package com.example

import com.example.ai.AiManager
import com.example.ai.UniversalCommandPlanner
import com.example.ai.UniversalPlanStep
import com.example.ai.UniversalVerb
import com.example.data.model.JarvisMemoryData
import com.example.data.model.TaskPriority
import com.example.data.repository.AiProviderPreference
import com.example.data.repository.ApiKeyRepository
import com.example.voice.AppSection
import com.example.voice.JarvisCommandProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
}
