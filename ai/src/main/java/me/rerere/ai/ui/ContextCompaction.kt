package me.rerere.ai.ui

/**
 * Trims large tool outputs from older messages so long agent runs stay inside the model context.
 *
 * The most recent [keepRecentToolOutputs] tool results are left untouched; older ones are replaced
 * with a truncated single-text output plus a marker telling the model it can re-run the tool.
 */
fun List<UIMessage>.compactToolOutputs(
    maxToolOutputChars: Int = 4000,
    keepRecentToolOutputs: Int = 3,
): List<UIMessage> {
    if (maxToolOutputChars <= 0) return this
    var remaining = keepRecentToolOutputs
    val compacted = asReversed().map { message ->
        var changed = false
        val parts = message.parts.map { part ->
            if (part !is UIMessagePart.Tool || part.output.isEmpty()) {
                part
            } else if (remaining > 0) {
                remaining--
                part
            } else {
                val output = compactToolOutput(part.output, maxToolOutputChars)
                if (output === part.output) {
                    part
                } else {
                    changed = true
                    part.copy(output = output)
                }
            }
        }
        if (changed) message.copy(parts = parts) else message
    }.asReversed()
    return compacted
}

private fun compactToolOutput(
    output: List<UIMessagePart>,
    maxChars: Int,
): List<UIMessagePart> {
    val text = output.filterIsInstance<UIMessagePart.Text>().joinToString("\n") { it.text }
    if (text.length <= maxChars) return output
    val head = text.take(maxChars)
    val omitted = text.length - maxChars
    return listOf(
        UIMessagePart.Text("$head\n… [${omitted} chars omitted; re-run the tool if you need the full output]")
    )
}
