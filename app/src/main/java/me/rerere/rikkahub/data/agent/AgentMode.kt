package me.rerere.rikkahub.data.agent

import me.rerere.ai.core.Tool

/**
 * How the agent should treat a turn.
 *
 * [PLAN] lets the agent explore and reason but only exposes read-only tools, so it produces a plan
 * instead of changing the project. [BUILD] exposes the full tool set and executes the plan.
 */
enum class AgentMode {
    PLAN,
    BUILD;

    val prompt: String
        get() = when (this) {
            PLAN -> """
                You are in Plan mode. Investigate the project with read-only tools and produce a concrete,
                step-by-step plan for the user to review. Do not modify files, run mutating commands or
                push anything. When the plan is ready, present it clearly and stop.
            """.trimIndent()

            BUILD -> """
                You are in Build mode. Carry the task through to completion: inspect the project, make the
                changes, run commands to verify them and report the result. Keep going until the task is
                actually done and verified.
            """.trimIndent()
        }

    /**
     * Tools allowed in this mode. Plan mode keeps only tools that cannot change the workspace:
     * workspace read/search, git status/diff/log/branches/conflicts, conversation and skill lookups,
     * plus the agent's own planning tools.
     */
    fun filterTools(tools: List<Tool>): List<Tool> = when (this) {
        BUILD -> tools
        PLAN -> tools.filter { it.name in PLAN_MODE_TOOLS }
    }

    companion object {
        val PLAN_MODE_TOOLS: Set<String> = setOf(
            "workspace_read_file",
            "workspace_search_files",
            "git_status",
            "git_diff",
            "git_log",
            "git_branches",
            "git_conflicts",
            "git_remote_list",
            "todo_write",
            "todo_read",
            "task",
            "ask_user",
            "search_web",
            "search_web_fetch",
            "read_skill",
            "list_skills",
            "search_conversations",
            "read_conversation",
        )
    }
}
