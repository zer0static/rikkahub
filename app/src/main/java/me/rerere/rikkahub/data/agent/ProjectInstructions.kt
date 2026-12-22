package me.rerere.rikkahub.data.agent

import me.rerere.rikkahub.data.repository.WorkspaceRepository
import java.io.File

/**
 * Loads project-level instructions (AGENTS.md / CLAUDE.md) from the assistant's workspace
 * so the agent follows project conventions without the user repeating them every chat.
 */
object ProjectInstructions {
    private val CANDIDATES = listOf("AGENTS.md", "CLAUDE.md")
    private const val MAX_CHARS = 16_000

    suspend fun load(workspaceRepository: WorkspaceRepository, workspaceId: String?): String {
        if (workspaceId.isNullOrBlank()) return ""
        val dir = runCatching { workspaceRepository.localFilesDirectory(workspaceId) }.getOrNull()
            ?: return ""
        return readFrom(dir)
    }

    fun readFrom(directory: File): String {
        val parts = CANDIDATES.mapNotNull { name ->
            val file = File(directory, name)
            if (!file.isFile) return@mapNotNull null
            val text = runCatching { file.readText() }.getOrNull()?.trim().orEmpty()
            if (text.isEmpty()) null else "## $name\n$text"
        }
        if (parts.isEmpty()) return ""
        val joined = parts.joinToString("\n\n")
        return if (joined.length <= MAX_CHARS) joined else joined.take(MAX_CHARS) + "\n...(truncated)"
    }
}
