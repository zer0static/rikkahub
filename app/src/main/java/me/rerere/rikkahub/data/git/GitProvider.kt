package me.rerere.rikkahub.data.git

/**
 * Git hosting providers recognised from a remote URL.
 *
 * Each provider has its own convention for the username used with token authentication:
 * GitHub accepts any non-blank username, GitLab requires `oauth2`, Bitbucket `x-token-auth`,
 * and Gitea accepts `oauth2` for access tokens.
 */
enum class GitProvider(
    val displayName: String,
    val tokenUsername: String,
) {
    GITHUB("GitHub", "x-access-token"),
    GITLAB("GitLab", "oauth2"),
    BITBUCKET("Bitbucket", "x-token-auth"),
    GITEA("Gitea", "oauth2"),
    OTHER("Git", "x-access-token");

    companion object {
        fun fromRemoteUrl(url: String?): GitProvider {
            val host = hostOf(url)?.lowercase() ?: return OTHER
            return when {
                host == "github.com" || host.endsWith(".github.com") -> GITHUB
                host == "gitlab.com" || host.contains("gitlab") -> GITLAB
                host == "bitbucket.org" || host.contains("bitbucket") -> BITBUCKET
                host.contains("gitea") || host.contains("codeberg") -> GITEA
                else -> OTHER
            }
        }

        private fun hostOf(url: String?): String? {
            if (url.isNullOrBlank()) return null
            val withoutScheme = url.substringAfter("://", url)
            val authority = withoutScheme.substringBefore('/')
            return authority.substringAfterLast('@').substringBefore(':').takeIf { it.isNotBlank() }
        }
    }
}
