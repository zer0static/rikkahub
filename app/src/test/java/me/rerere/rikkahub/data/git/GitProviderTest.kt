package me.rerere.rikkahub.data.git

import org.junit.Assert.assertEquals
import org.junit.Test

class GitProviderTest {
    @Test
    fun `detects providers from https remote urls`() {
        assertEquals(GitProvider.GITHUB, GitProvider.fromRemoteUrl("https://github.com/zer0static/rikkahub.git"))
        assertEquals(GitProvider.GITLAB, GitProvider.fromRemoteUrl("https://gitlab.com/group/project.git"))
        assertEquals(GitProvider.BITBUCKET, GitProvider.fromRemoteUrl("https://bitbucket.org/team/repo.git"))
        assertEquals(GitProvider.GITEA, GitProvider.fromRemoteUrl("https://codeberg.org/user/repo.git"))
        assertEquals(GitProvider.OTHER, GitProvider.fromRemoteUrl("https://example.com/user/repo.git"))
        assertEquals(GitProvider.OTHER, GitProvider.fromRemoteUrl(null))
    }

    @Test
    fun `uses provider specific token usernames`() {
        assertEquals("x-access-token", GitProvider.GITHUB.tokenUsername)
        assertEquals("oauth2", GitProvider.GITLAB.tokenUsername)
        assertEquals("x-token-auth", GitProvider.BITBUCKET.tokenUsername)
        assertEquals("oauth2", GitProvider.GITEA.tokenUsername)
    }
}
