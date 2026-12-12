package app.opentv.ui.startup

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Percentage of three completed initialization milestones, never estimated bytes or elapsed time. */
enum class StartupMilestone(val percent: Int, val description: String) {
    STARTING(0, "Starting initialization"),
    PREFERENCES_READY(33, "Saved preferences ready: 1 of 3 milestones"),
    SOURCE_QUERY_READY(66, "Saved source subscription ready: 2 of 3 milestones"),
    READY(100, "Saved source state ready: 3 of 3 milestones")
}

/** Observe the existing source flow once. Only the first saved snapshot has a deadline.
 * Background sync/EPG and decoder readiness are deliberately not startup requirements. */
internal suspend fun <T> observeStartupSources(
    connect: suspend () -> Flow<T>,
    onMilestone: (StartupMilestone) -> Unit,
    onSources: (T) -> Unit,
    firstSnapshotTimeoutMillis: Long = 15_000,
) = coroutineScope {
    onMilestone(StartupMilestone.PREFERENCES_READY)
    val ready = CompletableDeferred<Unit>()
    val observer = launch {
        val sources = connect()
        onMilestone(StartupMilestone.SOURCE_QUERY_READY)
        sources.collect { snapshot ->
            onSources(snapshot)
            if (!ready.isCompleted) {
                onMilestone(StartupMilestone.READY)
                ready.complete(Unit)
            }
        }
        if (!ready.isCompleted) ready.completeExceptionally(IllegalStateException("No saved source snapshot"))
    }
    // A stalled first query becomes an actionable failure; an unchanged healthy catalogue
    // may stay silent indefinitely after its first emission without being treated as failure.
    withTimeout(firstSnapshotTimeoutMillis) { ready.await() }
    observer.join()
}
