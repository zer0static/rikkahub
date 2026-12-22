package me.rerere.rikkahub.data.agent

/**
 * How much freedom the agent gets inside a workspace.
 *
 * - [READ_ONLY]: only inspection tools are exposed; nothing can be modified and nothing needs approval.
 * - [SAFE]: every tool is exposed and mutating tools follow the per-tool approval settings.
 * - [FULL_AUTO]: every tool is exposed and runs without asking for approval.
 */
enum class AgentPermissionProfile {
    READ_ONLY,
    SAFE,
    FULL_AUTO;

    fun allowsTool(toolName: String): Boolean = when (this) {
        READ_ONLY -> toolName in READ_ONLY_TOOLS
        SAFE, FULL_AUTO -> true
    }

    fun requiresApproval(toolName: String, defaultApproval: Boolean): Boolean = when (this) {
        READ_ONLY -> false
        SAFE -> defaultApproval
        FULL_AUTO -> false
    }

    companion object {
        val READ_ONLY_TOOLS: Set<String> = setOf(
            "workspace_read_file",
            "workspace_search_files",
            "git_status",
            "git_diff",
            "git_log",
            "git_branch_list",
            "git_remote_list",
            "git_tag_list",
            "todo_read",
            "todo_write",
            "task",
        )

        fun fromName(value: String?): AgentPermissionProfile =
            entries.firstOrNull { it.name == value } ?: SAFE
    }
}
