package me.rerere.rikkahub.data.git

import org.eclipse.jgit.api.Git
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JGitServiceTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val service = JGitService()
    private val identity = GitCommitIdentity("Test Author", "author@example.test")

    @Test
    fun firstCommitCanBeReviewedAndCommitted() {
        val directory = repository()
        File(directory, "README.md").writeText("# Project\n")

        assertEquals(
            listOf(GitChangeKind.UNTRACKED),
            service.status(directory).changes.map { it.kind },
        )

        Git.open(directory).use { git -> git.add().addFilepattern(".").call() }
        val stagedDiff = service.diff(directory).staged
        assertTrue(stagedDiff.contains("new file mode"))
        assertTrue(stagedDiff.contains("README.md"))
        assertTrue(stagedDiff.contains("# Project"))

        val commitId = service.commitAll(directory, "Initial commit", identity)

        assertEquals(7, commitId.length)
        assertTrue(service.status(directory).isClean)
        Git.open(directory).use { git ->
            val commit = git.log().call().single()
            assertEquals("Initial commit", commit.fullMessage)
            assertEquals("Test Author", commit.authorIdent.name)
            assertEquals("author@example.test", commit.authorIdent.emailAddress)
        }
    }

    @Test
    fun statusAndDiffSeparateStagedAndUnstagedChanges() {
        val directory = repository()
        File(directory, "app.txt").writeText("first\n")
        service.commitAll(directory, "Initial commit", identity)
        File(directory, "app.txt").writeText("second\n")
        File(directory, "new.txt").writeText("new\n")
        Git.open(directory).use { git -> git.add().addFilepattern("new.txt").call() }

        val status = service.status(directory)
        assertTrue(status.changes.any { it.path == "app.txt" && !it.staged })
        assertTrue(status.changes.any { it.path == "new.txt" && it.staged })
        val diff = service.diff(directory)
        assertTrue(diff.unstaged.contains("app.txt"))
        assertFalse(diff.unstaged.contains("new.txt"))
        assertTrue(diff.staged.contains("new.txt"))
    }

    @Test
    fun commitAllStagesEditsAndDeletions() {
        val directory = repository()
        File(directory, "keep.txt").writeText("old\n")
        File(directory, "delete.txt").writeText("delete\n")
        service.commitAll(directory, "Initial commit", identity)
        File(directory, "keep.txt").writeText("new\n")
        assertTrue(File(directory, "delete.txt").delete())

        service.commitAll(directory, "Update project", identity)

        assertTrue(service.status(directory).isClean)
        assertEquals(2, Git.open(directory).use { git -> git.log().call().count() })
    }

    @Test
    fun identityCanBeDetectedAndSavedLocally() {
        val directory = repository()
        assertNull(service.configuredIdentity(directory))

        val updated = GitCommitIdentity("Samaksh Kamboj", "samaksh@example.test")
        service.configureIdentity(directory, updated)

        assertEquals(updated, service.configuredIdentity(directory))
        Git.open(directory).use { git ->
            val config = git.repository.config
            assertEquals(updated.name, config.getString("user", null, "name"))
            assertEquals(updated.email, config.getString("user", null, "email"))
        }
    }

    @Test
    fun emptyCommitIsRejected() {
        val directory = repository()
        assertThrows(IllegalStateException::class.java) {
            service.commitAll(directory, "Nothing", identity)
        }
    }

    @Test
    fun cloneRejectsUnsafeUrlAndNonEmptyDestination() {
        val emptyDirectory = temporaryFolder.newFolder("empty")
        assertThrows(IllegalArgumentException::class.java) {
            service.cloneRepository(emptyDirectory, "file:///tmp/repository", null)
        }
        val nonEmptyDirectory = temporaryFolder.newFolder("non-empty")
        File(nonEmptyDirectory, "file").writeText("content")
        assertThrows(IllegalArgumentException::class.java) {
            service.cloneRepository(nonEmptyDirectory, "https://github.com/octocat/project.git", null)
        }
    }

    @Test
    fun initCreatesRepositoryWithRequestedBranch() {
        val directory = temporaryFolder.newFolder("init")
        val result = service.init(directory, "trunk")

        assertEquals("trunk", result.branch)
        assertTrue(service.isRepository(directory))
        assertEquals("trunk", service.status(directory).branch)
        assertThrows(IllegalArgumentException::class.java) {
            service.init(directory)
        }
    }

    @Test
    fun stageAndUnstageSelectedFiles() {
        val directory = repository()
        File(directory, "a.txt").writeText("a\n")
        File(directory, "b.txt").writeText("b\n")

        service.stage(directory, listOf("a.txt"))
        val staged = service.status(directory).changes.filter { it.staged }.map { it.path }
        assertEquals(listOf("a.txt"), staged)

        service.unstage(directory, listOf("a.txt"))
        assertTrue(service.status(directory).changes.none { it.staged })
        assertTrue(service.status(directory).changes.any { it.path == "a.txt" && !it.staged })
    }

    @Test
    fun branchesCanBeCreatedSwitchedRenamedAndDeleted() {
        val directory = repository()
        File(directory, "a.txt").writeText("a\n")
        service.commitAll(directory, "Initial commit", identity)

        val created = service.createBranch(directory, "feature", checkout = true)
        assertEquals("feature", created.name)
        assertEquals("feature", service.status(directory).branch)

        service.switchBranch(directory, "master")
        assertEquals("master", service.status(directory).branch)

        service.renameBranch(directory, "feature", "renamed")
        assertTrue(service.listBranches(directory).any { it.name == "renamed" })

        service.deleteBranch(directory, "renamed")
        assertFalse(service.listBranches(directory).any { it.name == "renamed" })
        assertThrows(IllegalArgumentException::class.java) {
            service.deleteBranch(directory, "master")
        }
    }

    @Test
    fun mergeFastForwardsAndReportsConflicts() {
        val directory = repository()
        File(directory, "shared.txt").writeText("base\n")
        service.commitAll(directory, "Initial commit", identity)

        service.createBranch(directory, "feature", checkout = true)
        File(directory, "feature.txt").writeText("feature\n")
        service.commitAll(directory, "Add feature", identity)
        service.switchBranch(directory, "master")

        val fastForward = service.merge(directory, "feature", identity)
        assertFalse(fastForward.conflicted)
        assertTrue(File(directory, "feature.txt").isFile)

        service.createBranch(directory, "conflict", checkout = true)
        File(directory, "shared.txt").writeText("branch\n")
        service.commitAll(directory, "Branch change", identity)
        service.switchBranch(directory, "master")
        File(directory, "shared.txt").writeText("main\n")
        service.commitAll(directory, "Main change", identity)

        val conflict = service.merge(directory, "conflict", identity)
        assertTrue(conflict.conflicted)
        assertEquals(listOf("shared.txt"), conflict.conflicts)
        assertEquals(listOf("shared.txt"), service.conflicts(directory).map { it.path })

        File(directory, "shared.txt").writeText("resolved\n")
        service.markResolved(directory, "shared.txt")
        assertTrue(service.conflicts(directory).isEmpty())
    }

    @Test
    fun logTagsRemotesAndGitignoreAreAvailable() {
        val directory = repository()
        File(directory, "a.txt").writeText("a\n")
        val commitId = service.commitAll(directory, "Initial commit", identity)

        val log = service.log(directory, maxCount = 5)
        assertEquals(1, log.size)
        assertEquals("Initial commit", log.single().message)
        assertEquals(identity.name, log.single().authorName)

        service.createTag(directory, "v1.0.0", "First release")
        assertTrue(service.listTags(directory).any { it.name == "v1.0.0" })
        service.deleteTag(directory, "v1.0.0")
        assertTrue(service.listTags(directory).isEmpty())

        service.addRemote(directory, "upstream", "https://example.test/project.git")
        assertEquals(
            listOf("upstream"),
            service.listRemotes(directory).map { it.name },
        )
        service.removeRemote(directory, "upstream")
        assertTrue(service.listRemotes(directory).isEmpty())

        service.writeGitignore(directory, "build/\n")
        assertEquals("build/\n", service.readGitignore(directory))
        assertTrue(commitId.isNotBlank())
    }

    private fun repository(): File = temporaryFolder.newFolder().also { directory ->
        Git.init().setDirectory(directory).call().close()
    }
}
