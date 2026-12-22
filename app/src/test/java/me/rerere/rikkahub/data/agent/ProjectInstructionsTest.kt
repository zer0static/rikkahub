package me.rerere.rikkahub.data.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProjectInstructionsTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun loadsAgentsAndClaudeInstructions() {
        val dir = temporaryFolder.newFolder()
        File(dir, "AGENTS.md").writeText("Use tabs")
        File(dir, "CLAUDE.md").writeText("Run tests")
        val text = ProjectInstructions.readFrom(dir)
        assertTrue(text.contains("## AGENTS.md"))
        assertTrue(text.contains("Use tabs"))
        assertTrue(text.contains("## CLAUDE.md"))
        assertTrue(text.contains("Run tests"))
    }

    @Test
    fun returnsEmptyWhenMissing() {
        val dir = temporaryFolder.newFolder()
        assertEquals("", ProjectInstructions.readFrom(dir))
    }

    @Test
    fun truncatesLongInstructions() {
        val dir = temporaryFolder.newFolder()
        File(dir, "AGENTS.md").writeText("a".repeat(20_000))
        val text = ProjectInstructions.readFrom(dir)
        assertTrue(text.length <= 16_100)
        assertTrue(text.endsWith("...(truncated)"))
    }
}
