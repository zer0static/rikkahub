package me.rerere.rikkahub.ui.pages.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.rerere.hugeicons.HugeIcons
import me.rerere.hugeicons.stroke.CheckmarkCircle02
import me.rerere.hugeicons.stroke.Cancel01
import me.rerere.hugeicons.stroke.Clock01
import me.rerere.hugeicons.stroke.Loading03
import me.rerere.rikkahub.R
import me.rerere.rikkahub.data.agent.AgentMode
import me.rerere.rikkahub.data.agent.AgentTodo
import me.rerere.rikkahub.data.agent.TodoStatus

/**
 * Compact checklist of the agent's current task list, shown above the composer while a session
 * has todos. Collapsible so it does not crowd the conversation.
 */
@Composable
fun AgentTodoPanel(
    todos: List<AgentTodo>,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (todos.isEmpty()) return
    var expanded by remember { mutableStateOf(true) }
    val completed = todos.count { it.status == TodoStatus.COMPLETED }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.agent_todos_title, completed, todos.size),
                    style = MaterialTheme.typography.titleSmallEmphasized,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) HugeIcons.Cancel01 else HugeIcons.Clock01,
                        contentDescription = stringResource(
                            if (expanded) R.string.agent_todos_collapse else R.string.agent_todos_expand
                        ),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = HugeIcons.Cancel01,
                        contentDescription = stringResource(R.string.agent_todos_clear),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    todos.forEach { todo ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = when (todo.status) {
                                    TodoStatus.COMPLETED -> HugeIcons.CheckmarkCircle02
                                    TodoStatus.IN_PROGRESS -> HugeIcons.Loading03
                                    else -> HugeIcons.Clock01
                                },
                                contentDescription = todo.status.name,
                                tint = when (todo.status) {
                                    TodoStatus.COMPLETED -> MaterialTheme.colorScheme.primary
                                    TodoStatus.IN_PROGRESS -> MaterialTheme.colorScheme.tertiary
                                    TodoStatus.CANCELLED -> MaterialTheme.colorScheme.outline
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = todo.content,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (todo.status == TodoStatus.COMPLETED) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Plan/Build switch shown above the composer. Plan mode only exposes read-only tools. */
@Composable
fun AgentModeSwitch(
    mode: AgentMode,
    onModeChange: (AgentMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val options = listOf(
        AgentMode.PLAN to stringResource(R.string.agent_mode_plan),
        AgentMode.BUILD to stringResource(R.string.agent_mode_build),
    )
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        options.forEachIndexed { index, (value, label) ->
            SegmentedButton(
                selected = mode == value,
                onClick = { onModeChange(value) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = if (value == AgentMode.PLAN) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    activeContentColor = if (value == AgentMode.PLAN) {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    inactiveContainerColor = Color.Transparent,
                ),
            ) {
                Text(text = label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
