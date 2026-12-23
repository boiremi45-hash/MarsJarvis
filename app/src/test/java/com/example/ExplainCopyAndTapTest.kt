package com.example

import com.example.ai.ClipboardCommandHelper
import com.example.ai.CopyCommandKind
import com.example.ai.ExplainAndDoPlanner
import com.example.ai.ExplainControlCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExplainCopyAndTapTest {

    // --- ClipboardCommandHelper tests ---

    @Test
    fun parseCopyCommand_recognizesAllVariants() {
        assertEquals(CopyCommandKind.HIGHLIGHTED_OR_LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("Copy this")?.kind)
        assertEquals(CopyCommandKind.HIGHLIGHTED_OR_LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("Mars copy am")?.kind)
        assertEquals(CopyCommandKind.HIGHLIGHTED_OR_LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("copy to keyboard")?.kind)
        assertEquals(CopyCommandKind.HIGHLIGHTED_OR_LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("copy to clipboard")?.kind)
        assertEquals(CopyCommandKind.HIGHLIGHTED_OR_LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("copy this paragraph")?.kind)
        assertEquals(CopyCommandKind.HIGHLIGHTED_OR_LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("copy this message")?.kind)
        assertEquals(CopyCommandKind.LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("copy your last answer")?.kind)
        assertEquals(CopyCommandKind.LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("copy your last reply")?.kind)
        assertEquals(CopyCommandKind.LAST_REPLY, ClipboardCommandHelper.parseCopyCommand("copy what you just said")?.kind)
        assertEquals(CopyCommandKind.SCREEN_ALL_TEXT, ClipboardCommandHelper.parseCopyCommand("copy the text on screen")?.kind)
        assertEquals(CopyCommandKind.SCREEN_ALL_TEXT, ClipboardCommandHelper.parseCopyCommand("copy everything on screen")?.kind)
        assertEquals(CopyCommandKind.CODE, ClipboardCommandHelper.parseCopyCommand("copy the code")?.kind)
        assertEquals(CopyCommandKind.LINK, ClipboardCommandHelper.parseCopyCommand("copy the link")?.kind)
        assertEquals(CopyCommandKind.NUMBER, ClipboardCommandHelper.parseCopyCommand("copy the number")?.kind)
        assertEquals(CopyCommandKind.PASSWORD, ClipboardCommandHelper.parseCopyCommand("copy the password")?.kind)

        val specific = ClipboardCommandHelper.parseCopyCommand("Copy Hello World 123")
        assertNotNull(specific)
        assertEquals(CopyCommandKind.SPECIFIC_TEXT, specific?.kind)
        assertEquals("Hello World 123", specific?.specificText)

        assertNull(ClipboardCommandHelper.parseCopyCommand("hello how are you"))
    }

    @Test
    fun isPasteCommand_recognizesPasteVariants() {
        assertTrue(ClipboardCommandHelper.isPasteCommand("Paste it"))
        assertTrue(ClipboardCommandHelper.isPasteCommand("paste am here"))
        assertTrue(ClipboardCommandHelper.isPasteCommand("Mars please paste"))
        assertFalse(ClipboardCommandHelper.isPasteCommand("what is the weather"))
    }

    @Test
    fun extractors_extractCodeUrlPhoneAndPassword() {
        val sampleWithCode = "Here is the code:\n```kotlin\nval x = 42\nprintln(x)\n```\nHope it helps."
        assertTrue(ClipboardCommandHelper.hasCodeBlock(sampleWithCode))
        assertEquals("val x = 42\nprintln(x)", ClipboardCommandHelper.extractCodeBlock(sampleWithCode))

        assertEquals(
            "https://example.com/docs/mars",
            ClipboardCommandHelper.extractUrl("Visit https://example.com/docs/mars for more info.")
        )
        assertEquals(
            "+234 801 234 5678",
            ClipboardCommandHelper.extractPhoneOrNumber("Call me on +234 801 234 5678 tomorrow.")
        )
        assertEquals(
            "S3cur3!Pass",
            ClipboardCommandHelper.extractPassword("Your WiFi password is S3cur3!Pass")
        )
    }

    @Test
    fun formatCopiedConfirmation_truncatesOver60Chars() {
        val longText = "a".repeat(90)
        val formatted = ClipboardCommandHelper.formatCopiedConfirmation(longText)
        assertTrue(formatted.startsWith("Copied"))
        assertTrue(formatted.contains("..."))
        assertTrue(formatted.endsWith("Now paste anywhere."))
    }

    // --- ExplainAndDoPlanner tests ---

    @Test
    fun parseExplainAndDoRequest_parsesTaskAndApp() {
        val req = ExplainAndDoPlanner.parseExplainAndDoRequest("Show me how to block this person on WhatsApp")
        assertNotNull(req)
        assertEquals("block this person", req?.taskDescription)
        assertEquals("WhatsApp", req?.appHint)

        val req2 = ExplainAndDoPlanner.parseExplainAndDoRequest("Mars explain how to turn on 2FA")
        assertNotNull(req2)
        assertEquals("turn on 2FA", req2?.taskDescription)
    }

    @Test
    fun offlineTaskGuides_keepLastStepProtected() {
        val blockSteps = ExplainAndDoPlanner.buildOfflineTaskGuideSteps("block this person", "WhatsApp")
        assertNotNull(blockSteps)
        assertTrue(blockSteps!!.size >= 3)
        assertTrue(blockSteps.last().isLastStep)
        assertFalse(blockSteps.first().isLastStep)

        val muteSteps = ExplainAndDoPlanner.buildOfflineTaskGuideSteps("mute a group", "WhatsApp")
        assertNotNull(muteSteps)
        assertTrue(muteSteps!!.last().isLastStep)

        val wallpaperSteps = ExplainAndDoPlanner.buildOfflineTaskGuideSteps("change wallpaper", "WhatsApp")
        assertNotNull(wallpaperSteps)
        assertTrue(wallpaperSteps!!.last().isLastStep)

        val twoFaSteps = ExplainAndDoPlanner.buildOfflineTaskGuideSteps("turn on 2FA", "WhatsApp")
        assertNotNull(twoFaSteps)
        assertTrue(twoFaSteps!!.last().isLastStep)

        val storySteps = ExplainAndDoPlanner.buildOfflineTaskGuideSteps("post a story", "Instagram")
        assertNotNull(storySteps)
        assertTrue(storySteps!!.last().isLastStep)
    }

    @Test
    fun parseControlCommands_andStepLabels() {
        assertEquals(ExplainControlCommand.NEXT, ExplainAndDoPlanner.parseControlCommand("Next"))
        assertEquals(ExplainControlCommand.BACK, ExplainAndDoPlanner.parseControlCommand("go back"))
        assertEquals(ExplainControlCommand.STOP, ExplainAndDoPlanner.parseControlCommand("Exit Explain"))
        assertEquals(ExplainControlCommand.STOP, ExplainAndDoPlanner.parseControlCommand("Cancel"))
        assertEquals(ExplainControlCommand.TAP_IT_FOR_ME, ExplainAndDoPlanner.parseControlCommand("Tap it for me"))
        assertEquals(ExplainControlCommand.YES_THAT_ONE, ExplainAndDoPlanner.parseControlCommand("yes that one"))
        assertEquals(ExplainControlCommand.NO_NOT_THAT, ExplainAndDoPlanner.parseControlCommand("no"))

        assertEquals(
            "Step 2/5: Tap Chat Info",
            ExplainAndDoPlanner.formatStepLabel(2, 5, "Tap Chat Info", false)
        )
        assertEquals(
            "Last Step: Tap BLOCK here to block. I will NOT tap it for you.",
            ExplainAndDoPlanner.formatStepLabel(5, 5, "Tap BLOCK here to block", true)
        )
    }

    @Test
    fun isFinalConfirmOrDestructiveStep_flagsDangerousButtons() {
        assertTrue(ExplainAndDoPlanner.isFinalConfirmOrDestructiveStep("Block"))
        assertTrue(ExplainAndDoPlanner.isFinalConfirmOrDestructiveStep("Delete chat"))
        assertTrue(ExplainAndDoPlanner.isFinalConfirmOrDestructiveStep("Send money"))
        assertTrue(ExplainAndDoPlanner.isFinalConfirmOrDestructiveStep("Pay now"))
        assertTrue(ExplainAndDoPlanner.isFinalConfirmOrDestructiveStep("Post story"))
        assertFalse(ExplainAndDoPlanner.isFinalConfirmOrDestructiveStep("Open Settings"))
    }
}
