package me.rerere.rikkahub.data.agent

import kotlinx.coroutines.runBlocking
import me.rerere.ai.core.Tool
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AgentModeTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private fun tool(name: String) = Tool(name = name, description = "", execute = { emptyList() })

    @Test
    fun planModeKeepsOnlyReadOnlyTools() {
        val tools = listOf(
            tool("workspace_read_file"),
            tool("workspace_write_file"),
            tool("workspace_shell"),
            tool("git_status"),
            tool("git_push"),
            tool("todo_write"),
        )
        val names = AgentMode.PLAN.filterTools(tools).map { it.name }
        assertEquals(listOf("workspace_read_file", "git_status", "todo_write"), names)
    }

    @Test
    fun buildModeKeepsAllTools() {
        val tools = listOf(tool("workspace_write_file"), tool("git_push"))
        assertEquals(tools, AgentMode.BUILD.filterTools(tools))
    }

    @Test
    fun todoStorePersistsAcrossInstances() = runBlocking {
        val directory = temporaryFolder.newFolder()
        val first = TodoStore(directory)
        val todos = listOf(
            AgentTodo("todo_1", "Read the project", TodoStatus.COMPLETED),
            AgentTodo("todo_2", "Implement the change", TodoStatus.IN_PROGRESS),
        )
        first.replace("session-1", todos)

        val second = TodoStore(directory)
        val restored = second.get("session-1")
        assertEquals(todos, restored)
        assertEquals(todos, second.flow("session-1").value)

        second.clear("session-1")
        assertTrue(second.get("session-1").isEmpty())
    }
}
