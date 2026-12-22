package me.rerere.rikkahub.data.agent

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
enum class TodoStatus {
    PENDING,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED,
}

@Serializable
data class AgentTodo(
    val id: String,
    val content: String,
    val status: TodoStatus = TodoStatus.PENDING,
)

/**
 * Persistent task list for an agent session. Backed by one JSON file per conversation so the list
 * survives process death and can be restored when the session resumes.
 */
class TodoStore(private val directory: File) {
    constructor(context: Context) : this(File(context.filesDir, "agent/todos"))

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val mutex = Mutex()
    private val cache = mutableMapOf<String, MutableStateFlow<List<AgentTodo>>>()

    private fun fileFor(sessionId: String): File {
        directory.mkdirs()
        return File(directory, "$sessionId.json")
    }

    fun flow(sessionId: String): StateFlow<List<AgentTodo>> =
        cache.getOrPut(sessionId) { MutableStateFlow(readFromDisk(sessionId)) }.asStateFlow()

    private fun readFromDisk(sessionId: String): List<AgentTodo> {
        val file = fileFor(sessionId)
        if (!file.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<AgentTodo>>(file.readText()) }
            .onFailure { Log.w(TAG, "Failed to read todos for $sessionId", it) }
            .getOrDefault(emptyList())
    }

    suspend fun get(sessionId: String): List<AgentTodo> = withContext(Dispatchers.IO) {
        mutex.withLock { readFromDisk(sessionId) }
    }

    suspend fun replace(sessionId: String, todos: List<AgentTodo>): List<AgentTodo> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val file = fileFor(sessionId)
                file.writeText(json.encodeToString(todos))
                cache.getOrPut(sessionId) { MutableStateFlow(emptyList()) }.value = todos
                todos
            }
        }

    suspend fun clear(sessionId: String) = replace(sessionId, emptyList())

    private companion object {
        const val TAG = "TodoStore"
    }
}
