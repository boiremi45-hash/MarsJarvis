package com.example

import com.example.ai.UniversalCommandPlanner
import com.example.ai.UniversalVerb
import com.example.data.model.JarvisMemoryData
import com.example.data.model.TaskPriority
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
            rawCommand = "jarvis add note blockchain idea",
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
            rawCommand = "jarvis add task calibrate solar array with high priority",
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
    fun `universal planner enforces safety gate on dangerous verbs`() {
        assertTrue(UniversalVerb.SEND in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertTrue(UniversalVerb.POST in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertTrue(UniversalVerb.DELETE in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertTrue(UniversalVerb.FOLLOW in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertTrue(UniversalVerb.PAY in UniversalCommandPlanner.DANGEROUS_VERBS)

        assertFalse(UniversalVerb.OPEN in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.SCROLL_DOWN in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.LIKE in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.PLAY in UniversalCommandPlanner.DANGEROUS_VERBS)
        assertFalse(UniversalVerb.HOME in UniversalCommandPlanner.DANGEROUS_VERBS)
        val defaultSettings = JarvisMemoryData().settings
        assertTrue(defaultSettings.autoConfirmSafeActions)
        assertTrue(defaultSettings.floatingOrbEnabled)
        assertFalse(defaultSettings.hasPromptedOverlayPermission)
        assertTrue(defaultSettings.autoMessageAlert)
        assertFalse(defaultSettings.autoStorageScan)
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
    fun `api key repository uses expected key name and fallback field`() {
        assertEquals(
            "user_gemini_api_key",
            com.example.data.repository.ApiKeyRepository.KEY_USER_GEMINI_API_KEY.name
        )
        assertNotNull(BuildConfig.GEMINI_API_KEY)
        assertEquals(
            null,
            com.example.data.repository.ApiKeyRepository.normalizeBuiltInKey("GEMINI_API_KEY_DEFAULT_VALUE")
        )
        assertEquals(
            "AIzaTestKey123",
            com.example.data.repository.ApiKeyRepository.normalizeBuiltInKey("  AIzaTestKey123  ")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            "${com.example.ai.GEMINI_BASE_URL}/${com.example.ai.PRIMARY_REST_MODEL}:generateContent"
        )
    }
}
