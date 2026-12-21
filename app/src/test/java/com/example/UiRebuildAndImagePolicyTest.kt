package com.example

import com.example.ai.AppStyleLibrary
import com.example.ai.MarsImageGenerator
import com.example.system.AutoChatPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiRebuildAndImagePolicyTest {

    @Test
    fun appStyleLibraryMatchesPopularAppsOffline() {
        val chatgpt = AppStyleLibrary.findTemplate("Copy ChatGPT")
        assertNotNull(chatgpt)
        assertEquals("chatgpt_light", chatgpt!!.key)
        assertFalse(chatgpt.style.hero.showOrb)
        assertFalse(chatgpt.style.bottomNav.showCenterActionButton)
        assertEquals("minimal_centered_pill", chatgpt.style.topBar.style)

        val chatgptDark = AppStyleLibrary.findTemplate("chatgpt dark")
        assertNotNull(chatgptDark)
        assertEquals("chatgpt_dark", chatgptDark!!.key)

        val gemini = AppStyleLibrary.findTemplate("Gemini")
        assertNotNull(gemini)
        assertEquals("gemini", gemini!!.key)
        assertEquals("mesh_aurora", gemini.style.backgroundPattern)

        val tiktok = AppStyleLibrary.findTemplate("TikTok style")
        assertNotNull(tiktok)
        assertEquals("tiktok", tiktok!!.key)
        assertTrue(tiktok.style.hero.showSideActionRail)
        assertEquals("tiktok_black_plus", tiktok.style.bottomNav.style)

        val waDark = AppStyleLibrary.findTemplate("WhatsApp dark")
        assertNotNull(waDark)
        assertEquals("whatsapp_dark", waDark!!.key)
        assertEquals("#0B141A", waDark.style.backgroundHex)
        assertEquals("whatsapp_chat_thread", waDark.style.hero.style)

        val spotify = AppStyleLibrary.findTemplate("Spotify")
        assertNotNull(spotify)
        assertEquals("#1DB954", spotify!!.style.primaryHex)

        val facebook = AppStyleLibrary.findTemplate("Facebook")
        assertNotNull(facebook)
        assertEquals("#1877F2", facebook!!.style.primaryHex)
        assertEquals("top_search", facebook.style.composer.position)

        assertNull(AppStyleLibrary.findTemplate("SomeUnknownRandomAppXYZ"))
    }

    @Test
    fun autoChatPolicyDetectsImagePromptsAndOwnerMode() {
        assertEquals(
            "a cat, cartoon",
            AutoChatPolicy.detectImageRequestPrompt("send me image of a cat, cartoon")
        )
        assertEquals(
            "a futuristic neon city at sunset",
            AutoChatPolicy.detectImageRequestPrompt("Generate an image of a futuristic neon city at sunset.")
        )
        assertNull(AutoChatPolicy.detectImageRequestPrompt("How are you doing today?"))

        assertTrue(AutoChatPolicy.isOwnerModeTrigger("It's me your owner, Tony", "Tony"))
        assertTrue(AutoChatPolicy.isOwnerModeTrigger("i am your owner", "Tony"))
        assertFalse(AutoChatPolicy.isOwnerModeTrigger("hey what's up", "Tony"))

        assertTrue(AutoChatPolicy.isOwnerImageTestRequest("Test if you can send images"))
        assertFalse(AutoChatPolicy.isOwnerImageTestRequest("Send me an image of a dog"))
    }

    @Test
    fun autoChatPolicyBlocksFalseImageSentClaims() {
        val lied1 = AutoChatPolicy.sanitizeReplyNoLyingAboutImages("Sounds good, I'll send it over soon!")
        assertTrue(lied1.contains("can't send images", ignoreCase = true))

        val lied2 = AutoChatPolicy.sanitizeReplyNoLyingAboutImages("Just sent it! Check it out.")
        assertTrue(lied2.contains("can't send images", ignoreCase = true))

        val truthful = AutoChatPolicy.sanitizeReplyNoLyingAboutImages("Sounds good, let's meet at 5pm.")
        assertEquals("Sounds good, let's meet at 5pm.", truthful)
    }

    @Test
    fun marsImageGeneratorBuildsFreeHttpAndCustomUrls() {
        assertEquals(
            "https://image.pollinations.ai/prompt/cartoon%20cat%20cute?width=1024&height=1024&nologo=true",
            MarsImageGenerator.buildPollinationsUrl("cartoon cat cute")
        )
        assertEquals(
            "https://picsum.photos/seed/cartoon%20cat%20cute/1024/1024",
            MarsImageGenerator.buildPicsumBackupUrl("cartoon cat cute")
        )
        assertEquals(
            "https://example.com/gen?prompt=red%20car&size=lg",
            MarsImageGenerator.buildCustomImageUrl("https://example.com/gen?prompt={prompt}&size=lg", "red car")
        )
        assertEquals(
            "https://example.com/api/image/red%20car",
            MarsImageGenerator.buildCustomImageUrl("https://example.com/api/image/", "red car")
        )
        assertEquals(
            "https://example.com/api?mode=fast&prompt=red%20car",
            MarsImageGenerator.buildCustomImageUrl("https://example.com/api?mode=fast", "red car")
        )
        assertNull(MarsImageGenerator.buildCustomImageUrl("", "red car"))
        assertNull(MarsImageGenerator.buildCustomImageUrl("not-a-url", "red car"))
    }
}
