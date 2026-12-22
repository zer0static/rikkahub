package me.rerere.rikkahub.data.git

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeResult
import org.eclipse.jgit.api.ResetCommand.ResetType
import org.eclipse.jgit.api.Status
import org.eclipse.jgit.dircache.DirCacheIterator
import org.eclipse.jgit.lib.BranchTrackingStatus
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Local repository operations backed by JGit. This class deliberately has no Android or workspace
 * dependencies, so repository behavior can be tested on the JVM.
 */
class JGitService {
    fun isRepository(directory: File): Boolean = File(directory, Constants.DOT_GIT).exists()

    fun init(directory: File, initialBranch: String = DEFAULT_BRANCH): GitInitResult {
        require(initialBranch.isNotBlank()) { "Branch name is required" }
        require(!isRepository(directory)) { "This workspace is already a Git repository" }
        directory.mkdirs()
        Git.init()
            .setDirectory(directory)
            .setInitialBranch(initialBranch.trim())
            .call()
            .close()
        return GitInitResult(branch = initialBranch.trim())
    }

    fun cloneRepository(
        directory: File,
        cloneUrl: String,
        credentials: CredentialsProvider?,
    ) {
        require(cloneUrl.startsWith("https://")) { "Only HTTPS clone URLs are supported" }
        require(!directory.exists() || directory.listFiles()?.isEmpty() == true) {
            "Clone destination must be an empty directory"
        }
        directory.mkdirs()
        Git.cloneRepository()
            .setURI(cloneUrl)
            .setDirectory(directory)
            .apply { credentials?.let(::setCredentialsProvider) }
            .call()
            .close()
    }

    fun remoteUrl(directory: File): String? = withGit(directory) { git ->
        git.repository.config.getString("remote", "origin", "url")
    }

    fun configuredIdentity(directory: File): GitCommitIdentity? = withGit(directory) { git ->
        val config = git.repository.config
        val name = config.getString("user", null, "name")?.trim().orEmpty()
        val email = config.getString("user", null, "email")?.trim().orEmpty()
        if (name.isNotEmpty() && email.isNotEmpty()) GitCommitIdentity(name, email) else null
    }

    fun configureIdentity(directory: File, identity: GitCommitIdentity) {
        require(identity.name.isNotBlank()) { "Author name is required" }
        require(identity.email.isNotBlank()) { "Author email is required" }
        withGit(directory) { git ->
            val config = git.repository.config
            config.setString("user", null, "name", identity.name.trim())
            config.setString("user", null, "email", identity.email.trim())
            config.save()
        }
    }

    fun status(directory: File): WorkspaceGitStatus = withGit(directory) { git ->
        val repository = git.repository
        val branch = repository.branch ?: Constants.HEAD
        val tracking = runCatching { BranchTrackingStatus.of(repository, branch) }.getOrNull()
        git.status().call().toWorkspaceStatus(
            branch = branch,
            ahead = tracking?.aheadCount ?: 0,
            behind = tracking?.behindCount ?: 0,
        )
    }

    fun diff(directory: File): WorkspaceGitDiff = withGit(directory) { git ->
        WorkspaceGitDiff(
            staged = stagedDiff(git),
            unstaged = ByteArrayOutputStream().use { output ->
                git.diff()
                    .setCached(false)
                    .setOutputStream(output)
                    .call()
                output.toString(Charsets.UTF_8.name())
            },
        )
    }

    /** Stages all additions, edits and deletions, then creates one non-empty commit. */
    fun commitAll(
        directory: File,
        message: String,
        identity: GitCommitIdentity,
    ): String {
        require(message.isNotBlank()) { "Commit message is required" }
        require(identity.name.isNotBlank()) { "Author name is required" }
        require(identity.email.isNotBlank()) { "Author email is required" }
        return withGit(directory) { git ->
            git.add().addFilepattern(".").call()
            git.add().addFilepattern(".").setUpdate(true).call()
            if (git.status().call().isClean) error("There are no changes to commit")
            git.commit()
                .setMessage(message.trim())
                .setAuthor(identity.name.trim(), identity.email.trim())
                .setCommitter(identity.name.trim(), identity.email.trim())
                .setAllowEmpty(false)
                .call()
                .abbreviate(SHORT_COMMIT_LENGTH)
                .name()
        }
    }

    /** Stages the given paths (additions, edits or deletions). */
    fun stage(directory: File, paths: List<String>) {
        require(paths.isNotEmpty()) { "At least one path is required" }
        withGit(directory) { git ->
            paths.forEach { path ->
                val normalized = normalizePath(path)
                git.add().addFilepattern(normalized).call()
                // setUpdate also records deletions of tracked files.
                git.add().addFilepattern(normalized).setUpdate(true).call()
            }
        }
    }

    /** Removes the given paths from the index without touching the working tree. */
    fun unstage(directory: File, paths: List<String>) {
        require(paths.isNotEmpty()) { "At least one path is required" }
        withGit(directory) { git ->
            val reset = git.reset()
            val hasHead = git.repository.resolve(Constants.HEAD) != null
            if (!hasHead) {
                // On an unborn branch there is no HEAD to reset to; remove the entries from the index only.
                val cache = git.repository.readDirCache()
                paths.forEach { path ->
                    val normalized = normalizePath(path)
                    if (cache.getEntry(normalized) != null) {
                        git.rm().setCached(true).addFilepattern(normalized).call()
                    }
                }
            } else {
                paths.forEach { reset.addPath(normalizePath(it)) }
                reset.call()
            }
        }
    }

    fun listBranches(directory: File): List<GitBranch> = withGit(directory) { git ->
        val current = git.repository.branch
        git.branchList().call().map { ref ->
            GitBranch(
                name = ref.name.removePrefix(Constants.R_HEADS),
                isCurrent = ref.name == Constants.R_HEADS + current,
                commitId = ref.objectId?.name,
            )
        }.sortedWith(compareBy({ !it.isCurrent }, GitBranch::name))
    }

    fun createBranch(directory: File, name: String, checkout: Boolean = false): GitBranch {
        require(name.isNotBlank()) { "Branch name is required" }
        val branchName = name.trim()
        return withGit(directory) { git ->
            git.branchCreate().setName(branchName).call()
            if (checkout) {
                git.checkout().setName(branchName).call()
            }
            GitBranch(name = branchName, isCurrent = checkout)
        }
    }

    fun switchBranch(directory: File, name: String) {
        require(name.isNotBlank()) { "Branch name is required" }
        withGit(directory) { git ->
            val target = name.trim()
            if (git.repository.branch == target) return@withGit
            git.checkout().setName(target).call()
        }
    }

    fun renameBranch(directory: File, oldName: String, newName: String) {
        require(oldName.isNotBlank() && newName.isNotBlank()) { "Branch names are required" }
        withGit(directory) { git ->
            git.branchRename().setOldName(oldName.trim()).setNewName(newName.trim()).call()
        }
    }

    fun deleteBranch(directory: File, name: String, force: Boolean = false) {
        require(name.isNotBlank()) { "Branch name is required" }
        withGit(directory) { git ->
            val branchName = name.trim()
            if (git.repository.branch == branchName) {
                error("Cannot delete the currently checked out branch")
            }
            val deleted = git.branchDelete().setBranchNames(branchName).setForce(force).call()
            check(deleted.isNotEmpty()) { "Branch not found: $branchName" }
        }
    }

    fun merge(directory: File, branchName: String, identity: GitCommitIdentity): GitMergeResult {
        require(branchName.isNotBlank()) { "Branch name is required" }
        return withGit(directory) { git ->
            val target = git.repository.resolve(branchName.trim())
                ?: error("Branch not found: $branchName")
            // MergeCommand creates the merge commit with the repository's configured identity.
            git.repository.config.apply {
                setString("user", null, "name", identity.name.trim())
                setString("user", null, "email", identity.email.trim())
                save()
            }
            val result = git.merge()
                .include(target)
                .setCommit(true)
                .call()
            val conflicts = git.status().call().conflicting.toList().sorted()
            val conflicted = conflicts.isNotEmpty() ||
                result.mergeStatus == MergeResult.MergeStatus.CONFLICTING
            GitMergeResult(
                message = when (result.mergeStatus) {
                    MergeResult.MergeStatus.ALREADY_UP_TO_DATE -> "Already up to date"
                    MergeResult.MergeStatus.FAST_FORWARD -> "Fast-forward merge"
                    MergeResult.MergeStatus.MERGED -> "Merged ${branchName.trim()}"
                    MergeResult.MergeStatus.CONFLICTING -> "Merge has conflicts"
                    else -> result.mergeStatus.name.replace('_', ' ')
                },
                conflicted = conflicted,
                conflicts = conflicts,
            )
        }
    }

    fun log(directory: File, maxCount: Int = DEFAULT_LOG_LIMIT): List<GitLogEntry> =
        withGit(directory) { git ->
            val limit = maxCount.coerceIn(1, MAX_LOG_LIMIT)
            if (git.repository.resolve(Constants.HEAD) == null) return@withGit emptyList()
            git.log().setMaxCount(limit).call().map { commit ->
                GitLogEntry(
                    commitId = commit.name,
                    shortId = commit.abbreviate(SHORT_COMMIT_LENGTH).name(),
                    message = commit.fullMessage.trim(),
                    authorName = commit.authorIdent.name,
                    authorEmail = commit.authorIdent.emailAddress,
                    authoredAt = commit.authorIdent.`when`.time,
                    parentIds = commit.parents.map { it.name },
                )
            }
        }

    fun listTags(directory: File): List<GitTag> = withGit(directory) { git ->
        git.tagList().call().map { ref ->
            GitTag(
                name = ref.name.removePrefix(Constants.R_TAGS),
                commitId = runCatching {
                    val peeled = git.repository.refDatabase.peel(ref)
                    (peeled.peeledObjectId ?: peeled.objectId)?.name
                }.getOrNull(),
            )
        }.sortedBy(GitTag::name)
    }

    fun createTag(directory: File, name: String, message: String? = null) {
        require(name.isNotBlank()) { "Tag name is required" }
        withGit(directory) { git ->
            val tag = git.tag().setName(name.trim())
            if (!message.isNullOrBlank()) {
                tag.setMessage(message.trim()).setAnnotated(true)
            }
            tag.call()
        }
    }

    fun deleteTag(directory: File, name: String) {
        require(name.isNotBlank()) { "Tag name is required" }
        withGit(directory) { git ->
            git.tagDelete().setTags(name.trim()).call()
        }
    }

    fun listRemotes(directory: File): List<GitRemote> = withGit(directory) { git ->
        git.remoteList().call().flatMap { remote ->
            remote.getURIs().map { uri -> GitRemote(name = remote.name, url = uri.toString()) }
        }.sortedBy(GitRemote::name)
    }

    fun addRemote(directory: File, name: String, url: String) {
        require(name.isNotBlank()) { "Remote name is required" }
        require(url.isNotBlank()) { "Remote URL is required" }
        withGit(directory) { git ->
            git.remoteAdd()
                .setName(name.trim())
                .setUri(URIish(url.trim()))
                .call()
        }
    }

    fun removeRemote(directory: File, name: String) {
        require(name.isNotBlank()) { "Remote name is required" }
        withGit(directory) { git ->
            git.remoteRemove().setRemoteName(name.trim()).call()
        }
    }

    fun fetch(directory: File, credentials: CredentialsProvider?): GitOperationResult =
        withGit(directory) { git ->
            git.fetch()
                .setRemote("origin")
                .apply { credentials?.let(::setCredentialsProvider) }
                .call()
            GitOperationResult(message = "Fetched from origin")
        }

    fun conflicts(directory: File): List<GitConflict> = withGit(directory) { git ->
        git.status().call().conflicting.sorted().map { path ->
            val file = File(git.repository.workTree, path)
            GitConflict(
                path = path,
                content = if (file.isFile) runCatching { file.readText() }.getOrNull() else null,
            )
        }
    }

    /** Marks a conflicted file as resolved by staging its current working-tree contents. */
    fun markResolved(directory: File, path: String) {
        require(path.isNotBlank()) { "Path is required" }
        withGit(directory) { git ->
            git.add().addFilepattern(normalizePath(path)).call()
        }
    }

    fun readGitignore(directory: File): String {
        val file = File(directory, GITIGNORE_FILE)
        return if (file.isFile) file.readText() else ""
    }

    fun writeGitignore(directory: File, content: String) {
        File(directory, GITIGNORE_FILE).writeText(content)
    }

    fun pull(directory: File, credentials: CredentialsProvider?) = withGit(directory) { git ->
        val result = git.pull()
            .setRemote("origin")
            .apply { credentials?.let(::setCredentialsProvider) }
            .call()
        check(result.isSuccessful) {
            val mergeStatus = result.mergeResult?.mergeStatus?.name?.replace('_', ' ')
            "Pull failed${mergeStatus?.let { ": $it" }.orEmpty()}. Resolve conflicts in the editor."
        }
        GitOperationResult(
            message = if (result.mergeResult == null) "Already up to date" else "Pulled latest changes",
        )
    }

    fun push(directory: File, credentials: CredentialsProvider?, force: Boolean = false) = withGit(directory) { git ->
        val results = git.push()
            .setRemote("origin")
            .setForce(force)
            .apply { credentials?.let(::setCredentialsProvider) }
            .call()
        val rejected = results.flatMap { result ->
            result.remoteUpdates.filterNot { update ->
                update.status == RemoteRefUpdate.Status.OK ||
                    update.status == RemoteRefUpdate.Status.UP_TO_DATE
            }
        }
        check(rejected.isEmpty()) {
            rejected.joinToString(prefix = "Push rejected: ", separator = "; ") { update ->
                listOfNotNull(
                    update.remoteName,
                    update.status.name.replace('_', ' '),
                    update.message,
                ).joinToString(": ")
            }
        }
        GitOperationResult(message = "Pushed commits to origin")
    }

    /** Discards working-tree changes for [paths], or the whole work tree when [paths] is empty. */
    fun restore(directory: File, paths: List<String>) {
        withGit(directory) { git ->
            if (paths.isEmpty()) {
                git.reset().setMode(ResetType.HARD).call()
            } else {
                val command = git.checkout()
                paths.forEach { command.addPath(normalizePath(it)) }
                command.call()
            }
        }
    }

    private fun stagedDiff(git: Git): String {
        val hasHead = git.repository.resolve(Constants.HEAD) != null
        if (hasHead) {
            return ByteArrayOutputStream().use { output ->
                git.diff().setCached(true).setOutputStream(output).call()
                output.toString(Charsets.UTF_8.name())
            }
        }

        // DiffCommand normally compares the index against HEAD. An unborn branch has no HEAD yet,
        // so compare against JGit's empty tree to make the first commit reviewable as well.
        return ByteArrayOutputStream().use { output ->
            git.repository.newObjectReader().use { reader ->
                val oldTree = CanonicalTreeParser().apply { reset(reader, Constants.EMPTY_TREE_ID) }
                val newTree = DirCacheIterator(git.repository.readDirCache())
                git.diff()
                    .setOldTree(oldTree)
                    .setNewTree(newTree)
                    .setOutputStream(output)
                    .call()
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    private fun Status.toWorkspaceStatus(
        branch: String,
        ahead: Int,
        behind: Int,
    ): WorkspaceGitStatus {
        val changes = buildList {
            added.forEach { add(GitFileChange(it, GitChangeKind.ADDED, staged = true)) }
            changed.forEach { add(GitFileChange(it, GitChangeKind.MODIFIED, staged = true)) }
            removed.forEach { add(GitFileChange(it, GitChangeKind.DELETED, staged = true)) }
            modified.forEach { add(GitFileChange(it, GitChangeKind.MODIFIED, staged = false)) }
            missing.forEach { add(GitFileChange(it, GitChangeKind.DELETED, staged = false)) }
            untracked.forEach { add(GitFileChange(it, GitChangeKind.UNTRACKED, staged = false)) }
            conflicting.forEach { add(GitFileChange(it, GitChangeKind.CONFLICTED, staged = false)) }
        }.sortedWith(compareBy(GitFileChange::path, GitFileChange::staged, GitFileChange::kind))
        return WorkspaceGitStatus(
            branch = branch,
            ahead = ahead,
            behind = behind,
            changes = changes,
        )
    }

    private fun normalizePath(path: String): String =
        path.trim().replace('\\', '/').removePrefix("./").trimStart('/')

    private fun <T> withGit(directory: File, action: (Git) -> T): T {
        require(isRepository(directory)) { "This workspace is not a Git repository" }
        return Git.open(directory).use(action)
    }

    private companion object {
        const val SHORT_COMMIT_LENGTH = 7
        const val DEFAULT_BRANCH = "main"
        const val DEFAULT_LOG_LIMIT = 20
        const val MAX_LOG_LIMIT = 100
        const val GITIGNORE_FILE = ".gitignore"
    }
}
