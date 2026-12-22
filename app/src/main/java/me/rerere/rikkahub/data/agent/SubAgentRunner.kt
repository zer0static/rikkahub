package me.rerere.rikkahub.data.agent

import me.rerere.ai.agent.AgentEvent
import me.rerere.ai.agent.AgentHooks
import me.rerere.ai.agent.AgentRequest
import me.rerere.ai.agent.StepRequest
import me.rerere.ai.agent.runAgent
import me.rerere.ai.core.Tool
import me.rerere.ai.provider.Model
import me.rerere.ai.provider.Provider
import me.rerere.ai.provider.ProviderSetting
import me.rerere.ai.provider.TextGenerationParams
import me.rerere.ai.ui.UIMessage
import me.rerere.ai.ui.UIMessagePart

/**
 * Runs a nested agent with its own message history and returns its final text.
 *
 * The sub-agent shares the parent's provider and model but gets a fresh conversation, a focused
 * system prompt and a restricted tool set, so it can explore and report back without polluting the
 * parent's context.
 */
class SubAgentRunner(
    private val provider: Provider<ProviderSetting>,
    private val providerSetting: ProviderSetting,
    private val model: Model,
    private val maxSteps: Int = 24,
) {
    suspend fun run(
        prompt: String,
        systemPrompt: String,
        tools: List<Tool>,
        onEvent: (AgentEvent) -> Unit = {},
    ): String {
        val request = AgentRequest(
            provider = provider,
            providerSetting = providerSetting,
            messages = listOf(UIMessage.user(prompt)),
            tools = tools,
            stream = true,
            maxSteps = maxSteps,
        )
        val hooks = object : AgentHooks {
            override suspend fun prepareStep(messages: List<UIMessage>): StepRequest {
                val system = UIMessage.system(systemPrompt).copy(isSynthetic = true)
                return StepRequest(
                    messages = listOf(system) + messages,
                    params = TextGenerationParams(model = model, tools = tools),
                )
            }

            override suspend fun shouldPause(message: UIMessage): Boolean = false
        }
        var finalMessage: UIMessage? = null
        runAgent(request, hooks).collect { event ->
            onEvent(event)
            if (event is AgentEvent.Finished) {
                finalMessage = event.message
            }
        }
        val message = finalMessage
        val text = message?.parts
            ?.filterIsInstance<UIMessagePart.Text>()
            ?.joinToString("\n") { it.text }
            ?.trim()
            .orEmpty()
        return text.ifBlank { "(sub-agent produced no text output)" }
    }
}
