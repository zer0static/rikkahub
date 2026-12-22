package me.rerere.rikkahub.data.git

enum class GitChangeKind {
    ADDED,
    MODIFIED,
    DELETED,
    RENAMED,
    CONFLICTED,
    UNTRACKED,
}

data class GitFileChange(
    val path: String,
    val kind: GitChangeKind,
    val staged: Boolean,
)

data class WorkspaceGitStatus(
    val branch: String,
    val ahead: Int,
    val behind: Int,
    val changes: List<GitFileChange>,
) {
    val isClean: Boolean
        get() = changes.isEmpty()
}

data class WorkspaceGitDiff(
    val staged: String,
    val unstaged: String,
) {
    val isEmpty: Boolean
        get() = staged.isBlank() && unstaged.isBlank()
}

data class GitCommitIdentity(
    val name: String,
    val email: String,
)

data class GitOperationResult(
    val message: String,
)

data class GitBranch(
    val name: String,
    val isCurrent: Boolean,
    val commitId: String? = null,
)

data class GitLogEntry(
    val commitId: String,
    val shortId: String,
    val message: String,
    val authorName: String,
    val authorEmail: String,
    val authoredAt: Long,
    val parentIds: List<String> = emptyList(),
)

data class GitTag(
    val name: String,
    val commitId: String? = null,
)

data class GitRemote(
    val name: String,
    val url: String,
)

data class GitMergeResult(
    val message: String,
    val conflicted: Boolean,
    val conflicts: List<String> = emptyList(),
)

data class GitConflict(
    val path: String,
    /** The file content including conflict markers, when the file is textual. */
    val content: String? = null,
)

data class GitInitResult(
    val branch: String,
)
