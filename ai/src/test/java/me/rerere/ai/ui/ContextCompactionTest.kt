package me.rerere.ai.ui

import me.rerere.ai.core.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextCompactionTest {
    private fun toolMessage(id: String, output: String) = UIMessage(
        role = MessageRole.ASSISTANT,
        parts = listOf(
            UIMessagePart.Tool(
                toolCallId = id,
                toolName = "workspace_read_file",
                input = "{}",
                output = listOf(UIMessagePart.Text(output)),
            )
        ),
    )

    @Test
    fun `keeps recent tool outputs intact and truncates older ones`() {
        val messages = listOf(
            toolMessage("old", "a".repeat(500)),
            toolMessage("recent", "b".repeat(500)),
        )
        val compacted = messages.compactToolOutputs(maxToolOutputChars = 100, keepRecentToolOutputs = 1)

        val oldOutput = (compacted[0].parts.single() as UIMessagePart.Tool).output.single() as UIMessagePart.Text
        assertTrue(oldOutput.text.length < 500)
        assertTrue(oldOutput.text.contains("omitted"))

        val recentOutput = (compacted[1].parts.single() as UIMessagePart.Tool).output.single() as UIMessagePart.Text
        assertEquals("b".repeat(500), recentOutput.text)
    }

    @Test
    fun `leaves small outputs untouched`() {
        val messages = listOf(toolMessage("a", "short"), toolMessage("b", "short"))
        val compacted = messages.compactToolOutputs(maxToolOutputChars = 100, keepRecentToolOutputs = 0)
        assertEquals(messages, compacted)
    }
}
