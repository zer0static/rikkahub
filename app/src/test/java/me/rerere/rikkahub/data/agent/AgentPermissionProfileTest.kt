package me.rerere.rikkahub.data.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPermissionProfileTest {
    @Test
    fun `read only exposes only inspection tools and never asks for approval`() {
        assertTrue(AgentPermissionProfile.READ_ONLY.allowsTool("workspace_read_file"))
        assertFalse(AgentPermissionProfile.READ_ONLY.allowsTool("workspace_write_file"))
        assertFalse(AgentPermissionProfile.READ_ONLY.allowsTool("workspace_shell"))
        assertFalse(AgentPermissionProfile.READ_ONLY.requiresApproval("workspace_shell", true))
    }

    @Test
    fun `safe follows the per tool default and full auto never asks`() {
        assertTrue(AgentPermissionProfile.SAFE.requiresApproval("workspace_shell", true))
        assertFalse(AgentPermissionProfile.SAFE.requiresApproval("workspace_read_file", false))
        assertFalse(AgentPermissionProfile.FULL_AUTO.requiresApproval("workspace_shell", true))
        assertTrue(AgentPermissionProfile.FULL_AUTO.allowsTool("workspace_write_file"))
    }

    @Test
    fun `unknown names fall back to safe`() {
        assertEquals(AgentPermissionProfile.SAFE, AgentPermissionProfile.fromName("nope"))
        assertEquals(AgentPermissionProfile.FULL_AUTO, AgentPermissionProfile.fromName("FULL_AUTO"))
    }
}
