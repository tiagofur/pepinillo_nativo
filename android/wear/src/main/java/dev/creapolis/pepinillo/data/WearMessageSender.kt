package dev.creapolis.pepinillo.data

import android.content.Context
import com.google.android.gms.wearable.Wearable
import dev.creapolis.pepinillo.data.WearDataPaths.CMD_TASK_COMPLETE
import dev.creapolis.pepinillo.data.WearDataPaths.CMD_TIMER_PAUSE
import dev.creapolis.pepinillo.data.WearDataPaths.CMD_TIMER_RESUME
import dev.creapolis.pepinillo.data.WearDataPaths.CMD_TASK_LINK
import dev.creapolis.pepinillo.data.WearDataPaths.CMD_TASK_UNLINK
import dev.creapolis.pepinillo.data.WearDataPaths.CMD_TIMER_START
import dev.creapolis.pepinillo.data.WearDataPaths.CMD_TIMER_STOP
import kotlinx.coroutines.tasks.await
import java.nio.charset.StandardCharsets

object WearDataPaths {
    const val PATH_TIMER = "/pepinillo/timer"
    const val PATH_TASKS = "/pepinillo/tasks"
    const val PATH_STATS = "/pepinillo/stats"
    const val PATH_USER = "/pepinillo/user"

    const val CMD_TIMER_START = "/pepinillo/cmd/timer/start"
    const val CMD_TIMER_PAUSE = "/pepinillo/cmd/timer/pause"
    const val CMD_TIMER_RESUME = "/pepinillo/cmd/timer/resume"
    const val CMD_TIMER_STOP = "/pepinillo/cmd/timer/stop"
    const val CMD_TIMER_SKIP = "/pepinillo/cmd/timer/skip"
    const val CMD_TASK_COMPLETE = "/pepinillo/cmd/task/complete"
    const val CMD_TASK_LINK = "/pepinillo/cmd/task/link"
    const val CMD_TASK_UNLINK = "/pepinillo/cmd/task/unlink"
    const val CMD_REQUEST_SYNC = "/pepinillo/cmd/request_sync"
    const val PATH_CMD_SET_METRICS_OPT_IN = "/pepinillo/cmd/set_metrics_opt_in"
    const val CMD_SET_METRICS_OPT_IN = PATH_CMD_SET_METRICS_OPT_IN
}

class WearMessageSender(private val context: Context) {

    private val prefs by lazy {
        context.getSharedPreferences("wear_pending_commands", Context.MODE_PRIVATE)
    }

    init {
        // Restore pending count from persisted state on start
        WearDataStore.updatePendingCount(readPendingCommands().size)
    }

    private companion object {
        const val KEY_PENDING = "pending"
    }

    suspend fun sendCommand(path: String, data: ByteArray = byteArrayOf()): Boolean {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        if (nodes.isEmpty()) {
            enqueuePendingCommand(path, data)
            return false
        }

        runCatching {
            flushPendingCommands(nodes.map { it.id })
        }.onFailure { error ->
            WearDataStore.recordSyncFailure("flush_before_send: ${error.javaClass.simpleName}")
        }

        var successCount = 0
        nodes.forEach { node ->
            val sent = runCatching {
                Wearable.getMessageClient(context).sendMessage(node.id, path, data).await()
            }.isSuccess
            if (sent) {
                successCount += 1
            }
        }

        if (successCount == 0) {
            enqueuePendingCommand(path, data)
            WearDataStore.recordSyncFailure("send_failed_all_nodes")
            return false
        }

        if (successCount < nodes.size) {
            WearDataStore.recordSyncFailure("send_partial_success")
        }

        return true
    }

    suspend fun flushPendingCommands() {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        if (nodes.isEmpty()) return
        flushPendingCommands(nodes.map { it.id })
    }

    private suspend fun flushPendingCommands(nodeIds: List<String>) {
        dropExpiredCommands()
        val pending = readPendingCommands()
        if (pending.isEmpty()) return
        WearDataStore.recordFlushAttempt(pending.size)

        val result = WearPendingCommandQueue.flush(pending, nodeIds) { nodeId, command ->
            Wearable.getMessageClient(context).sendMessage(nodeId, command.path, command.data).await()
        }

        if (result.stillPending.isNotEmpty()) {
            WearDataStore.recordFlushFailures(result.stillPending.size, "Flush parcial: ${result.stillPending.size} pendientes")
        }
        if (result.partialDeliveries > 0) {
            // Some commands reached only a subset of nodes — delivered, but worth surfacing
            // in diagnostics (mirrors the send_partial_success signal in sendCommand).
            WearDataStore.recordSyncFailure("flush_partial_success")
        }

        writePendingCommands(result.stillPending)
    }

    /** Forgets commands that waited too long, so neither the phone nor the screen keeps them. */
    fun dropExpiredCommands() {
        val queued = readPendingCommands()
        val valid = WearPendingCommandQueue.dropExpired(queued, System.currentTimeMillis())
        if (valid.size != queued.size) writePendingCommands(valid)
    }

    private fun enqueuePendingCommand(path: String, data: ByteArray) {
        val bounded = WearPendingCommandQueue.enqueue(readPendingCommands(), path, data, System.currentTimeMillis())
        writePendingCommands(bounded)
    }

    private fun readPendingCommands(): List<PendingCommand> {
        val json = prefs.getString(KEY_PENDING, "[]") ?: "[]"
        return WearPendingCommandQueue.deserialize(json)
    }

    private fun clearPendingCommands() {
        prefs.edit().putString(KEY_PENDING, "[]").apply()
    }

    private fun writePendingCommands(commands: List<PendingCommand>) {
        prefs.edit().putString(KEY_PENDING, WearPendingCommandQueue.serialize(commands)).apply()
        WearDataStore.updatePendingCount(commands.size)
    }

    suspend fun startTimer(mode: String): Boolean =
        sendCommand(CMD_TIMER_START, mode.toByteArray(StandardCharsets.UTF_8))

    suspend fun pauseTimer(): Boolean = sendCommand(CMD_TIMER_PAUSE)

    suspend fun resumeTimer(): Boolean = sendCommand(CMD_TIMER_RESUME)

    suspend fun stopTimer(): Boolean = sendCommand(CMD_TIMER_STOP)

    suspend fun skipPhase(): Boolean = sendCommand(WearDataPaths.CMD_TIMER_SKIP)

    suspend fun completeTask(taskId: String): Boolean =
        sendCommand(CMD_TASK_COMPLETE, taskId.toByteArray(StandardCharsets.UTF_8))

    suspend fun linkTask(taskId: String): Boolean =
        sendCommand(CMD_TASK_LINK, taskId.toByteArray(StandardCharsets.UTF_8))

    suspend fun unlinkTask(): Boolean =
        sendCommand(CMD_TASK_UNLINK)

    suspend fun sendSetMetricsOptIn(enabled: Boolean): Boolean {
        val previous = WearDataStore.metricsOptIn.value
        if (!WearDataStore.applyOptimisticMetricsOptIn(enabled)) {
            return false
        }
        val payload = enabled.toString().toByteArray(StandardCharsets.UTF_8)
        val delivered = runCatching {
            val nodes = Wearable.getNodeClient(context).connectedNodes.await()
            if (nodes.isEmpty()) {
                false
            } else {
                var successCount = 0
                nodes.forEach { node ->
                    val sent = runCatching {
                        Wearable.getMessageClient(context)
                            .sendMessage(node.id, WearDataPaths.PATH_CMD_SET_METRICS_OPT_IN, payload)
                            .await()
                    }.isSuccess
                    if (sent) successCount += 1
                }
                successCount > 0
            }
        }.getOrDefault(false)

        if (!delivered) {
            WearDataStore.revertMetricsOptIn(previous)
        }
        return delivered
    }
}
