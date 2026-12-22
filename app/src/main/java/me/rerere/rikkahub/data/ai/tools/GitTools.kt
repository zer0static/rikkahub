package me.rerere.rikkahub.data.ai.tools

import kotlinx.serialization.json.JsonObject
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
import me.rerere.rikkahub.data.agent.AgentPermissionProfile
import me.rerere.rikkahub.data.git.GitCommitIdentity
import me.rerere.rikkahub.data.git.WorkspaceGitRepository

/**
 * Approval defaults for the agent Git tools. Read-only and reversible local operations run
 * without prompting; externally visible operations (push) require explicit user approval.
 */
val GitToolDefaultApprovals: Map<String, Boolean> = mapOf(
    "git_status" to false,
    "git_diff" to false,
    "git_log" to false,
    "git_branches" to false,
    "git_stage" to false,
    "git_unstage" to false,
    "git_commit" to false,
    "git_branch_create" to false,
    "git_branch_switch" to false,
    "git_merge" to false,
    "git_conflicts" to false,
    "git_remote_list" to false,
    "git_push" to true,
    "git_pull" to true,
    "git_fetch" to true,
    "git_branch_delete" to false,
    "git_branch_rename" to false,
    "git_tag_list" to false,
    "git_tag_create" to false,
    "git_tag_delete" to false,
    "git_remote_add" to false,
    "git_restore" to true,
)

suspend fun createGitTools(
    workspaceId: String,
    workspaceGitRepository: WorkspaceGitRepository,
    resolveIdentity: suspend () -> GitCommitIdentity,
    approvalOverrides: Map<String, Boolean> = emptyMap(),
    permissionProfile: AgentPermissionProfile = AgentPermissionProfile.SAFE,
): List<Tool> {
    if (workspaceId.isBlank()) return emptyList()
    if (!workspaceGitRepository.isRepository(workspaceId)) return emptyList()

    fun needsApproval(name: String): Boolean =
        resolveWorkspaceToolApproval(name, approvalOverrides, permissionProfile)

    return buildList {
        add(gitStatusTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitDiffTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitLogTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitBranchesTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitStageTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitUnstageTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitCommitTool(workspaceId, workspaceGitRepository, resolveIdentity, ::needsApproval))
        add(gitBranchCreateTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitBranchSwitchTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitMergeTool(workspaceId, workspaceGitRepository, resolveIdentity, ::needsApproval))
        add(gitConflictsTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitRemoteListTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitPushTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitPullTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitFetchTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitBranchDeleteTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitBranchRenameTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitTagListTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitTagCreateTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitTagDeleteTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitRemoteAddTool(workspaceId, workspaceGitRepository, ::needsApproval))
        add(gitRestoreTool(workspaceId, workspaceGitRepository, ::needsApproval))
    }
}

private fun gitStatusTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_status",
    description = "Show the current Git branch, ahead/behind counts and changed files of the workspace repository.",
    parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
    needsApproval = { needsApproval("git_status") },
    execute = {
        val status = repository.status(workspaceId)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("branch", status.branch)
                    put("ahead", status.ahead)
                    put("behind", status.behind)
                    put("clean", status.isClean)
                    put("changes", buildJsonArray {
                        status.changes.forEach { change ->
                            add(buildJsonObject {
                                put("path", change.path)
                                put("kind", change.kind.name)
                                put("staged", change.staged)
                            })
                        }
                    })
                }.toString()
            )
        )
    },
)

private fun gitDiffTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_diff",
    description = "Show staged and unstaged unified diffs of the workspace repository.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("scope", buildJsonObject {
                    put("type", "string")
                    put("description", "Which diff to return: staged, unstaged or both. Defaults to both.")
                })
            }
        )
    },
    needsApproval = { needsApproval("git_diff") },
    execute = {
        val scope = it.jsonObject.string("scope")?.trim()?.lowercase() ?: "both"
        val diff = repository.diff(workspaceId)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    if (scope == "staged" || scope == "both") put("staged", diff.staged)
                    if (scope == "unstaged" || scope == "both") put("unstaged", diff.unstaged)
                }.toString()
            )
        )
    },
)

private fun gitLogTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_log",
    description = "Read recent commits of the workspace repository.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("max_count", buildJsonObject {
                    put("type", "integer")
                    put("description", "Maximum number of commits to return. Defaults to 20, max 100.")
                })
            }
        )
    },
    needsApproval = { needsApproval("git_log") },
    execute = {
        val maxCount = it.jsonObject.string("max_count")?.toIntOrNull() ?: 20
        val entries = repository.log(workspaceId, maxCount)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("commits", buildJsonArray {
                        entries.forEach { entry ->
                            add(buildJsonObject {
                                put("commitId", entry.commitId)
                                put("shortId", entry.shortId)
                                put("message", entry.message)
                                put("authorName", entry.authorName)
                                put("authorEmail", entry.authorEmail)
                                put("authoredAt", entry.authoredAt)
                            })
                        }
                    })
                }.toString()
            )
        )
    },
)

private fun gitBranchesTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_branches",
    description = "List branches of the workspace repository and show which one is checked out.",
    parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
    needsApproval = { needsApproval("git_branches") },
    execute = {
        val branches = repository.listBranches(workspaceId)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("branches", buildJsonArray {
                        branches.forEach { branch ->
                            add(buildJsonObject {
                                put("name", branch.name)
                                put("current", branch.isCurrent)
                                branch.commitId?.let { put("commitId", it) }
                            })
                        }
                    })
                }.toString()
            )
        )
    },
)

private fun gitStageTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_stage",
    description = "Stage one or more changed files in the workspace repository.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("paths", buildJsonObject {
                    put("type", "array")
                    put("description", "Repository-relative file paths to stage.")
                    put("items", buildJsonObject { put("type", "string") })
                })
            },
            required = listOf("paths"),
        )
    },
    needsApproval = { needsApproval("git_stage") },
    execute = {
        val paths = it.jsonObject.requireStringArray("paths")
        repository.stage(workspaceId, paths)
        listOf(UIMessagePart.Text(buildJsonObject { put("staged", paths.size) }.toString()))
    },
)

private fun gitUnstageTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_unstage",
    description = "Unstage one or more files in the workspace repository without touching the working tree.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("paths", buildJsonObject {
                    put("type", "array")
                    put("description", "Repository-relative file paths to unstage.")
                    put("items", buildJsonObject { put("type", "string") })
                })
            },
            required = listOf("paths"),
        )
    },
    needsApproval = { needsApproval("git_unstage") },
    execute = {
        val paths = it.jsonObject.requireStringArray("paths")
        repository.unstage(workspaceId, paths)
        listOf(UIMessagePart.Text(buildJsonObject { put("unstaged", paths.size) }.toString()))
    },
)

private fun gitCommitTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    resolveIdentity: suspend () -> GitCommitIdentity,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_commit",
    description = "Commit all current changes in the workspace repository with the given message.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("message", buildJsonObject {
                    put("type", "string")
                    put("description", "Commit message describing the change.")
                })
            },
            required = listOf("message"),
        )
    },
    needsApproval = { needsApproval("git_commit") },
    execute = {
        val message = it.jsonObject.string("message") ?: error("message is required")
        val identity = resolveIdentity()
        val commitId = repository.commitAll(workspaceId, message, identity)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("commitId", commitId)
                    put("message", message.trim())
                }.toString()
            )
        )
    },
)

private fun gitBranchCreateTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_branch_create",
    description = "Create a new branch in the workspace repository, optionally checking it out.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "New branch name.")
                })
                put("checkout", buildJsonObject {
                    put("type", "boolean")
                    put("description", "Check out the new branch after creating it. Defaults to false.")
                })
            },
            required = listOf("name"),
        )
    },
    needsApproval = { needsApproval("git_branch_create") },
    execute = {
        val params = it.jsonObject
        val name = params.string("name") ?: error("name is required")
        val checkout = params.string("checkout")?.toBooleanStrictOrNull() ?: false
        val branch = repository.createBranch(workspaceId, name, checkout)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("name", branch.name)
                    put("current", branch.isCurrent)
                }.toString()
            )
        )
    },
)

private fun gitBranchSwitchTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_branch_switch",
    description = "Check out an existing branch in the workspace repository.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Branch name to check out.")
                })
            },
            required = listOf("name"),
        )
    },
    needsApproval = { needsApproval("git_branch_switch") },
    execute = {
        val name = it.jsonObject.string("name") ?: error("name is required")
        repository.switchBranch(workspaceId, name)
        listOf(UIMessagePart.Text(buildJsonObject { put("branch", name.trim()) }.toString()))
    },
)

private fun gitMergeTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    resolveIdentity: suspend () -> GitCommitIdentity,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_merge",
    description = "Merge another branch into the current branch of the workspace repository.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("branch", buildJsonObject {
                    put("type", "string")
                    put("description", "Branch name to merge into the current branch.")
                })
            },
            required = listOf("branch"),
        )
    },
    needsApproval = { needsApproval("git_merge") },
    execute = {
        val branch = it.jsonObject.string("branch") ?: error("branch is required")
        val result = repository.merge(workspaceId, branch, resolveIdentity())
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("message", result.message)
                    put("conflicted", result.conflicted)
                    put("conflicts", buildJsonArray {
                        result.conflicts.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
                    })
                }.toString()
            )
        )
    },
)

private fun gitConflictsTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_conflicts",
    description = "List files with merge conflicts and return their contents including conflict markers.",
    parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
    needsApproval = { needsApproval("git_conflicts") },
    execute = {
        val conflicts = repository.conflicts(workspaceId)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("conflicts", buildJsonArray {
                        conflicts.forEach { conflict ->
                            add(buildJsonObject {
                                put("path", conflict.path)
                                conflict.content?.let { put("content", it) }
                            })
                        }
                    })
                }.toString()
            )
        )
    },
)

private fun gitRemoteListTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_remote_list",
    description = "List configured remotes of the workspace repository.",
    parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
    needsApproval = { needsApproval("git_remote_list") },
    execute = {
        val remotes = repository.listRemotes(workspaceId)
        listOf(
            UIMessagePart.Text(
                buildJsonObject {
                    put("remotes", buildJsonArray {
                        remotes.forEach { remote ->
                            add(buildJsonObject {
                                put("name", remote.name)
                                put("url", remote.url)
                            })
                        }
                    })
                }.toString()
            )
        )
    },
)

private fun gitPushTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_push",
    description = "Push the current branch to origin. Set force=true to overwrite remote history (use with care). " +
        "This is externally visible and requires user approval.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("force", buildJsonObject {
                    put("type", "boolean")
                    put("description", "Force push, overwriting remote history")
                })
            }
        )
    },
    needsApproval = { needsApproval("git_push") },
    execute = {
        val params = it.jsonObject
        val force = params["force"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
        val result = repository.push(workspaceId, force)
        listOf(UIMessagePart.Text(buildJsonObject { put("message", result.message) }.toString()))
    },
)

private fun gitPullTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_pull",
    description = "Pull the latest commits from origin into the current branch.",
    parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
    needsApproval = { needsApproval("git_pull") },
    execute = {
        val result = repository.pull(workspaceId)
        listOf(UIMessagePart.Text(buildJsonObject { put("message", result.message) }.toString()))
    },
)

private fun gitFetchTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_fetch",
    description = "Fetch remote refs from origin without merging them.",
    parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
    needsApproval = { needsApproval("git_fetch") },
    execute = {
        val result = repository.fetch(workspaceId)
        listOf(UIMessagePart.Text(buildJsonObject { put("message", result.message) }.toString()))
    },
)

private fun gitBranchDeleteTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_branch_delete",
    description = "Delete a local branch. Set force=true to delete an unmerged branch.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Branch name to delete")
                })
                put("force", buildJsonObject {
                    put("type", "boolean")
                    put("description", "Force delete an unmerged branch")
                })
            },
            required = listOf("name"),
        )
    },
    needsApproval = { needsApproval("git_branch_delete") },
    execute = {
        val params = it.jsonObject
        val name = params.requireString("name")
        val force = params["force"]?.jsonPrimitive?.contentOrNull?.toBooleanStrictOrNull() ?: false
        repository.deleteBranch(workspaceId, name, force)
        listOf(UIMessagePart.Text(buildJsonObject { put("message", "Deleted branch $name") }.toString()))
    },
)

private fun gitBranchRenameTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_branch_rename",
    description = "Rename a local branch.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("oldName", buildJsonObject {
                    put("type", "string")
                    put("description", "Current branch name")
                })
                put("newName", buildJsonObject {
                    put("type", "string")
                    put("description", "New branch name")
                })
            },
            required = listOf("oldName", "newName"),
        )
    },
    needsApproval = { needsApproval("git_branch_rename") },
    execute = {
        val params = it.jsonObject
        val oldName = params.requireString("oldName")
        val newName = params.requireString("newName")
        repository.renameBranch(workspaceId, oldName, newName)
        listOf(
            UIMessagePart.Text(
                buildJsonObject { put("message", "Renamed branch $oldName to $newName") }.toString()
            )
        )
    },
)

private fun gitTagListTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_tag_list",
    description = "List tags in the repository.",
    parameters = { InputSchema.Obj(properties = buildJsonObject { }) },
    needsApproval = { needsApproval("git_tag_list") },
    execute = {
        val tags = repository.listTags(workspaceId)
        listOf(
            UIMessagePart.Text(
                buildJsonArray {
                    tags.forEach { tag ->
                        add(buildJsonObject {
                            put("name", tag.name)
                            tag.commitId?.takeIf(String::isNotBlank)?.let { put("commitId", it) }
                        })
                    }
                }.toString()
            )
        )
    },
)

private fun gitTagCreateTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_tag_create",
    description = "Create a tag at the current HEAD. Provide a message for an annotated tag.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Tag name")
                })
                put("message", buildJsonObject {
                    put("type", "string")
                    put("description", "Optional annotated tag message")
                })
            },
            required = listOf("name"),
        )
    },
    needsApproval = { needsApproval("git_tag_create") },
    execute = {
        val params = it.jsonObject
        val name = params.requireString("name")
        val message = params.string("message")
        repository.createTag(workspaceId, name, message)
        listOf(UIMessagePart.Text(buildJsonObject { put("message", "Created tag $name") }.toString()))
    },
)

private fun gitTagDeleteTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_tag_delete",
    description = "Delete a tag.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Tag name to delete")
                })
            },
            required = listOf("name"),
        )
    },
    needsApproval = { needsApproval("git_tag_delete") },
    execute = {
        val name = it.jsonObject.requireString("name")
        repository.deleteTag(workspaceId, name)
        listOf(UIMessagePart.Text(buildJsonObject { put("message", "Deleted tag $name") }.toString()))
    },
)

private fun gitRemoteAddTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_remote_add",
    description = "Add a remote to the repository.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("name", buildJsonObject {
                    put("type", "string")
                    put("description", "Remote name, e.g. origin")
                })
                put("url", buildJsonObject {
                    put("type", "string")
                    put("description", "Remote URL")
                })
            },
            required = listOf("name", "url"),
        )
    },
    needsApproval = { needsApproval("git_remote_add") },
    execute = {
        val params = it.jsonObject
        val name = params.requireString("name")
        val url = params.requireString("url")
        repository.addRemote(workspaceId, name, url)
        listOf(UIMessagePart.Text(buildJsonObject { put("message", "Added remote $name") }.toString()))
    },
)

private fun gitRestoreTool(
    workspaceId: String,
    repository: WorkspaceGitRepository,
    needsApproval: (String) -> Boolean,
) = Tool(
    name = "git_restore",
    description = "Discard working-tree changes. Pass paths to restore specific files, or omit paths to " +
        "discard all changes. This is destructive and requires user approval.",
    parameters = {
        InputSchema.Obj(
            properties = buildJsonObject {
                put("paths", buildJsonObject {
                    put("type", "array")
                    put("description", "Optional file paths to restore")
                    put("items", buildJsonObject { put("type", "string") })
                })
            }
        )
    },
    needsApproval = { needsApproval("git_restore") },
    execute = {
        val paths = it.jsonObject["paths"]?.jsonArray?.mapNotNull { part ->
            part.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
        }.orEmpty()
        val result = repository.restore(workspaceId, paths)
        listOf(UIMessagePart.Text(buildJsonObject { put("message", result.message) }.toString()))
    },
)

private fun JsonObject.requireString(name: String): String =
    string(name)?.takeIf(String::isNotBlank) ?: error("$name is required")

private fun JsonObject.string(name: String): String? =
    this[name]?.jsonPrimitive?.contentOrNull

private fun JsonObject.requireStringArray(name: String): List<String> {
    val array = this[name]?.jsonArray ?: error("$name is required")
    val values = array.mapNotNull { it.jsonPrimitive.contentOrNull?.trim()?.takeIf(String::isNotEmpty) }
    require(values.isNotEmpty()) { "$name must contain at least one path" }
    return values
}
