package me.rerere.rikkahub.data.agent

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import me.rerere.ai.core.InputSchema
import me.rerere.ai.core.Tool
import me.rerere.ai.ui.UIMessagePart

/**
 * Agent-level tools shared by every session: the task list and sub-agent delegation.
 *
 * [runSubAgent] receives the prompt and the tools the sub-agent may use; it is supplied by the
 * caller so this file stays independent of the provider wiring.
 */
fun createAgentTools(
    sessionId: String,
    todoStore: TodoStore,
    runSubAgent: (suspend (prompt: String, tools: List<Tool>) -> String)? = null,
    subAgentTools: List<Tool> = emptyList(),
): List<Tool> = buildList {
    add(todoWriteTool(sessionId, todoStore))
    add(todoReadTool(sessionId, todoStore))
    if (runSubAgent != null) {
        add(taskTool(runSubAgent, subAgentTools))
    }
}

private fun todoWriteTool(sessionId: String, todoStore: TodoStore) = Tool(
    name = "todo_write",
    description = """
        Replace the task list for this session. Use it to plan multi-step work and keep progress
        visible: mark items in_progress when starting and completed when verified.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put(
                    "todos",
                    buildJsonObject {
                        put("type", "array")
                        put(
                            "items",
                            buildJsonObject {
                                put("type", "object")
                                put(
                                    "properties",
                                    buildJsonObject {
                                        put("content", buildJsonObject { put("type", "string") })
                                        put(
                                            "status",
                                            buildJsonObject {
                                                put("type", "string")
                                                put("enum", buildJsonArray {
                                                    TodoStatus.entries.forEach { add(JsonPrimitive(it.name.lowercase())) }
                                                })
                                            }
                                        )
                                    }
                                )
                                put("required", buildJsonArray {
                                    add(JsonPrimitive("content"))
                                    add(JsonPrimitive("status"))
                                })
                            }
                        )
                    }
                )
            },
            required = listOf("todos"),
        )
    },
    needsApproval = { false },
    execute = { input ->
        val items = input.jsonObject["todos"]?.jsonArray ?: error("todos is required")
        val todos = items.mapIndexed { index, element ->
            val obj = element.jsonObject
            val content = obj["content"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            require(content.isNotEmpty()) { "todo content is required" }
            val status = obj["status"]?.jsonPrimitive?.contentOrNull
                ?.uppercase()
                ?.let { runCatching { TodoStatus.valueOf(it) }.getOrNull() }
                ?: TodoStatus.PENDING
            AgentTodo(id = "todo_${index + 1}", content = content, status = status)
        }
        todoStore.replace(sessionId, todos)
        listOf(UIMessagePart.Text(renderTodos(todos)))
    },
)

private fun todoReadTool(sessionId: String, todoStore: TodoStore) = Tool(
    name = "todo_read",
    description = "Read the current task list for this session.",
    parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
    needsApproval = { false },
    execute = {
        val todos = todoStore.get(sessionId)
        listOf(UIMessagePart.Text(if (todos.isEmpty()) "No tasks." else renderTodos(todos)))
    },
)

private fun taskTool(
    runSubAgent: suspend (prompt: String, tools: List<Tool>) -> String,
    subAgentTools: List<Tool>,
) = Tool(
    name = "task",
    description = """
        Delegate one or more self-contained research or exploration tasks to sub-agents. Sub-agents run
        with read-only tools and return their findings as text. Pass several prompts in "tasks" to run
        them in parallel. Use it to keep large investigations out of the main context.
    """.trimIndent().replace("\n", " "),
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("prompt", buildJsonObject {
                    put("type", "string")
                    put("description", "A single task prompt.")
                })
                put("tasks", buildJsonObject {
                    put("type", "array")
                    put("description", "Multiple task prompts to run in parallel.")
                    put("items", buildJsonObject { put("type", "string") })
                })
            },
            required = emptyList(),
        )
    },
    needsApproval = { false },
    execute = { input ->
        val obj = input.jsonObject
        val prompts = buildList {
            obj["tasks"]?.jsonArray?.forEach { element ->
                element.jsonPrimitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            }
            obj["prompt"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
        }.distinct()
        require(prompts.isNotEmpty()) { "prompt or tasks is required" }
        if (prompts.size == 1) {
            listOf(UIMessagePart.Text(runSubAgent(prompts.single(), subAgentTools)))
        } else {
            val results = coroutineScope {
                prompts.map { prompt ->
                    async { prompt to runSubAgent(prompt, subAgentTools) }
                }.awaitAll()
            }
            val combined = results.joinToString("\n\n") { (prompt, result) ->
                "### Task: $prompt\n$result"
            }
            listOf(UIMessagePart.Text(combined))
        }
    },
)

private fun renderTodos(todos: List<AgentTodo>): String = buildString {
    todos.forEach { todo ->
        val marker = when (todo.status) {
            TodoStatus.PENDING -> "[ ]"
            TodoStatus.IN_PROGRESS -> "[~]"
            TodoStatus.COMPLETED -> "[x]"
            TodoStatus.CANCELLED -> "[-]"
        }
        appendLine("$marker ${todo.content}")
    }
}.trim()
