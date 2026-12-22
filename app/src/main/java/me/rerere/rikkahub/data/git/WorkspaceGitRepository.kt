package me.rerere.rikkahub.data.git

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rerere.rikkahub.data.db.entity.WorkspaceEntity
import me.rerere.rikkahub.data.datastore.SettingsStore
import me.rerere.rikkahub.data.github.GitHubAccountManager
import me.rerere.rikkahub.data.github.GitHubRepository
import me.rerere.rikkahub.data.repository.WorkspaceRepository
import me.rerere.workspace.WorkspaceShellStatus
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File

/** Connects the pure JGit engine to app workspaces and the current GitHub account. */
class WorkspaceGitRepository(
    private val workspaceRepository: WorkspaceRepository,
    private val accountManager: GitHubAccountManager,
    private val settingsStore: SettingsStore,
    private val git: JGitService = JGitService(),
) {
    suspend fun isRepository(workspaceId: String): Boolean = withContext(Dispatchers.IO) {
        git.isRepository(directory(workspaceId))
    }

    suspend fun remoteUrl(workspaceId: String): String? = withContext(Dispatchers.IO) {
        git.remoteUrl(directory(workspaceId))
    }

    suspend fun configuredIdentity(workspaceId: String): GitCommitIdentity? =
        withContext(Dispatchers.IO) {
            git.configuredIdentity(directory(workspaceId))
        }

    suspend fun configureIdentity(workspaceId: String, identity: GitCommitIdentity) =
        withContext(Dispatchers.IO) {
            git.configureIdentity(directory(workspaceId), identity)
        }

    /** Local repository config wins, then the rootfs global config, then GitHub metadata. */
    suspend fun detectIdentity(workspaceId: String): GitCommitIdentity = withContext(Dispatchers.IO) {
        val local = git.configuredIdentity(directory(workspaceId))
        val global = globalGitIdentity(workspaceId)
        val account = accountManager.currentAccount()
        GitCommitIdentity(
            name = local?.name
                ?: global?.name?.takeIf { it.isNotBlank() }
                ?: account.committerName,
            email = local?.email
                ?: global?.email?.takeIf { it.isNotBlank() }
                ?: account.committerEmail,
        )
    }

    suspend fun gitVersion(workspaceId: String): String? {
        val workspace = workspaceRepository.getById(workspaceId) ?: error("Workspace not found")
        if (workspace.shellStatus != WorkspaceShellStatus.READY.name) return null
        val result = workspaceRepository.executeCommand(
            id = workspaceId,
            command = "if command -v git >/dev/null 2>&1; then git --version; fi",
        )
        return result.stdout.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.startsWith("git version") }
    }

    /** Install only git inside the sandbox; no host Android packages are changed. */
    suspend fun ensureGitInstalled(workspaceId: String): String {
        val workspace = workspaceRepository.getById(workspaceId) ?: error("Workspace not found")
        require(workspace.capabilities().rootfs) { "Agent Git setup requires a local rootfs workspace" }
        require(workspace.shellStatus == WorkspaceShellStatus.READY.name) {
            "Install the workspace Rootfs before installing Git"
        }
        gitVersion(workspaceId)?.let { return it }
        val result = workspaceRepository.executeCommand(
            id = workspaceId,
            command = """
                set -e
                if command -v apt-get >/dev/null 2>&1; then
                  export DEBIAN_FRONTEND=noninteractive
                  apt-get update
                  apt-get install -y --no-install-recommends git ca-certificates
                elif command -v apk >/dev/null 2>&1; then
                  apk add --no-cache git ca-certificates
                else
                  printf '%s\n' 'No supported package manager found. Install git manually with apt-get or apk.' >&2
                  exit 1
                fi
                git --version
            """.trimIndent(),
            timeoutMillis = GIT_INSTALL_TIMEOUT_MS,
        )
        check(!result.timedOut) { "Git installation timed out. Check the network and try again." }
        check(result.exitCode == 0) {
            val details = result.stderr.ifBlank { result.stdout }.trim().takeLast(MAX_ERROR_OUTPUT)
            "Could not install Git${details.takeIf { it.isNotEmpty() }?.let { ": $it" }.orEmpty()}"
        }
        return gitVersion(workspaceId) ?: "Git installed"
    }

    private suspend fun globalGitIdentity(workspaceId: String): GitCommitIdentity? {
        val workspace = workspaceRepository.getById(workspaceId) ?: return null
        if (workspace.shellStatus != WorkspaceShellStatus.READY.name) return null
        val result = workspaceRepository.executeCommand(
            id = workspaceId,
            command = """
                if ! command -v git >/dev/null 2>&1; then exit 0; fi
                printf 'name='
                git config --global --get user.name 2>/dev/null || printf '\n'
                printf 'email='
                git config --global --get user.email 2>/dev/null || printf '\n'
            """.trimIndent(),
        )
        if (result.exitCode != 0) return null
        val values = result.stdout.lineSequence()
            .filter { it.startsWith("name=") || it.startsWith("email=") }
            .associate { line -> line.substringBefore('=') to line.substringAfter('=').trim() }
        val name = values["name"].orEmpty()
        val email = values["email"].orEmpty()
        return if (name.isNotEmpty() || email.isNotEmpty()) GitCommitIdentity(name, email) else null
    }

    suspend fun status(workspaceId: String): WorkspaceGitStatus = withContext(Dispatchers.IO) {
        git.status(directory(workspaceId))
    }

    suspend fun diff(workspaceId: String): WorkspaceGitDiff = withContext(Dispatchers.IO) {
        git.diff(directory(workspaceId))
    }

    suspend fun init(workspaceId: String, initialBranch: String = "main"): GitInitResult =
        withContext(Dispatchers.IO) {
            git.init(directory(workspaceId), initialBranch)
        }

    suspend fun stage(workspaceId: String, paths: List<String>) = withContext(Dispatchers.IO) {
        git.stage(directory(workspaceId), paths)
    }

    suspend fun unstage(workspaceId: String, paths: List<String>) = withContext(Dispatchers.IO) {
        git.unstage(directory(workspaceId), paths)
    }

    suspend fun listBranches(workspaceId: String): List<GitBranch> = withContext(Dispatchers.IO) {
        git.listBranches(directory(workspaceId))
    }

    suspend fun createBranch(
        workspaceId: String,
        name: String,
        checkout: Boolean = false,
    ): GitBranch = withContext(Dispatchers.IO) {
        git.createBranch(directory(workspaceId), name, checkout)
    }

    suspend fun switchBranch(workspaceId: String, name: String) = withContext(Dispatchers.IO) {
        git.switchBranch(directory(workspaceId), name)
    }

    suspend fun renameBranch(workspaceId: String, oldName: String, newName: String) =
        withContext(Dispatchers.IO) {
            git.renameBranch(directory(workspaceId), oldName, newName)
        }

    suspend fun deleteBranch(workspaceId: String, name: String, force: Boolean = false) =
        withContext(Dispatchers.IO) {
            git.deleteBranch(directory(workspaceId), name, force)
        }

    suspend fun merge(
        workspaceId: String,
        branchName: String,
        identity: GitCommitIdentity,
    ): GitMergeResult = withContext(Dispatchers.IO) {
        git.merge(directory(workspaceId), branchName, identity)
    }

    suspend fun log(workspaceId: String, maxCount: Int = 20): List<GitLogEntry> =
        withContext(Dispatchers.IO) {
            git.log(directory(workspaceId), maxCount)
        }

    suspend fun listTags(workspaceId: String): List<GitTag> = withContext(Dispatchers.IO) {
        git.listTags(directory(workspaceId))
    }

    suspend fun createTag(workspaceId: String, name: String, message: String? = null) =
        withContext(Dispatchers.IO) {
            git.createTag(directory(workspaceId), name, message)
        }

    suspend fun deleteTag(workspaceId: String, name: String) = withContext(Dispatchers.IO) {
        git.deleteTag(directory(workspaceId), name)
    }

    suspend fun listRemotes(workspaceId: String): List<GitRemote> = withContext(Dispatchers.IO) {
        git.listRemotes(directory(workspaceId))
    }

    suspend fun addRemote(workspaceId: String, name: String, url: String) =
        withContext(Dispatchers.IO) {
            git.addRemote(directory(workspaceId), name, url)
        }

    suspend fun removeRemote(workspaceId: String, name: String) = withContext(Dispatchers.IO) {
        git.removeRemote(directory(workspaceId), name)
    }

    suspend fun fetch(workspaceId: String): GitOperationResult = withContext(Dispatchers.IO) {
        val directory = directory(workspaceId)
        git.fetch(directory, credentialsProvider(git.remoteUrl(directory)))
    }

    suspend fun conflicts(workspaceId: String): List<GitConflict> = withContext(Dispatchers.IO) {
        git.conflicts(directory(workspaceId))
    }

    suspend fun markResolved(workspaceId: String, path: String) = withContext(Dispatchers.IO) {
        git.markResolved(directory(workspaceId), path)
    }

    suspend fun readGitignore(workspaceId: String): String = withContext(Dispatchers.IO) {
        git.readGitignore(directory(workspaceId))
    }

    suspend fun writeGitignore(workspaceId: String, content: String) = withContext(Dispatchers.IO) {
        git.writeGitignore(directory(workspaceId), content)
    }

    suspend fun cloneRepository(repository: GitHubRepository): WorkspaceEntity {
        require(repository.cloneUrl.startsWith(GITHUB_HTTPS_PREFIX)) {
            "Only github.com HTTPS repositories can be cloned"
        }
        val workspace = workspaceRepository.create(repository.name)
        try {
            withContext(Dispatchers.IO) {
                git.cloneRepository(
                    directory = workspaceRepository.localFilesDirectory(workspace.id),
                    cloneUrl = repository.cloneUrl,
                    credentials = credentialsProvider(repository.cloneUrl),
                )
            }
            return workspace
        } catch (error: Throwable) {
            // A failed clone must not leave a workspace that looks like a usable project.
            runCatching { workspaceRepository.delete(workspace.id) }
            throw error
        }
    }

    suspend fun commitAll(
        workspaceId: String,
        message: String,
        identity: GitCommitIdentity,
    ): String = withContext(Dispatchers.IO) {
        git.commitAll(directory(workspaceId), message, identity)
    }

    suspend fun pull(workspaceId: String): GitOperationResult = withContext(Dispatchers.IO) {
        val directory = directory(workspaceId)
        git.pull(directory, credentialsProvider(git.remoteUrl(directory)))
    }

    suspend fun push(workspaceId: String, force: Boolean = false): GitOperationResult = withContext(Dispatchers.IO) {
        val directory = directory(workspaceId)
        git.push(directory, credentialsProvider(git.remoteUrl(directory)), force)
    }

    suspend fun restore(workspaceId: String, paths: List<String>): GitOperationResult =
        withContext(Dispatchers.IO) {
            git.restore(directory(workspaceId), paths)
            GitOperationResult(
                message = if (paths.isEmpty()) {
                    "Discarded all working tree changes"
                } else {
                    "Discarded changes in ${paths.joinToString(", ")}"
                },
            )
        }

    private suspend fun directory(workspaceId: String): File =
        workspaceRepository.localFilesDirectory(workspaceId)

    private suspend fun credentialsProvider(remoteUrl: String?): CredentialsProvider? {
        // Only HTTPS remotes carry credentials; SSH remotes authenticate with their own key.
        if (remoteUrl == null || !remoteUrl.startsWith("https://")) return null
        val host = remoteUrl.substringAfter("https://").substringBefore('/')
            .substringAfterLast('@').substringBefore(':').lowercase()
        if (host.isBlank()) return null
        val provider = GitProvider.fromRemoteUrl(remoteUrl)
        if (provider == GitProvider.GITHUB) {
            return accountManager.accessToken()?.let { token ->
                UsernamePasswordCredentialsProvider(provider.tokenUsername, token)
            }
        }
        // Never forward the GitHub token to another host; other providers use their own stored token.
        val token = settingsStore.awaitLoaded().gitProviderTokens[host]?.takeIf { it.isNotBlank() }
            ?: return null
        return UsernamePasswordCredentialsProvider(provider.tokenUsername, token)
    }

    private companion object {
        const val GIT_INSTALL_TIMEOUT_MS = 10 * 60 * 1_000L
        const val MAX_ERROR_OUTPUT = 4_000
        const val GITHUB_HTTPS_PREFIX = "https://github.com/"
    }
}
