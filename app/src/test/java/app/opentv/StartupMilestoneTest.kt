package app.opentv

import app.opentv.ui.startup.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class StartupMilestoneTest {
    @Test fun milestonesOnlyCompleteWhenTheFirstRealSnapshotArrivesAndKeepObserving() = runTest {
        val stages=mutableListOf<StartupMilestone>()
        val snapshots=MutableSharedFlow<List<Int>>()
        val received=mutableListOf<List<Int>>()
        val observation=launch { observeStartupSources({snapshots},stages::add,received::add,100) }
        runCurrent()
        assertEquals(listOf(StartupMilestone.PREFERENCES_READY,StartupMilestone.SOURCE_QUERY_READY),stages)
        assertFalse(stages.contains(StartupMilestone.READY))
        snapshots.emit(listOf(205));runCurrent()
        assertEquals(StartupMilestone.READY,stages.last());assertEquals(listOf(listOf(205)),received)
        advanceTimeBy(1000);runCurrent() // No timeout after a healthy initial result, even if idle.
        snapshots.emit(listOf(205,1));runCurrent()
        assertEquals(listOf(listOf(205),listOf(205,1)),received)
        assertEquals(1,stages.count {it==StartupMilestone.READY})
        observation.cancelAndJoin()
    }
    @Test fun failureAndRetryDoNotInventCompletionOrRequireBackgroundWork() = runTest {
        val stages=mutableListOf<StartupMilestone>()
        val failed=async {runCatching {observeStartupSources<List<Int>>({throw IllegalStateException("fixture")},stages::add,{})}}
        assertTrue(failed.await().isFailure);assertFalse(stages.contains(StartupMilestone.READY))
        var values:List<Int>?=null
        observeStartupSources({flowOf(emptyList<Int>())},stages::add,{values=it})
        assertEquals(emptyList<Int>(),values);assertEquals(StartupMilestone.READY,stages.last())
        assertEquals(0,currentTime) // No timer, network, EPG or minimum display duration.
    }
    @Test fun firstSnapshotTimeoutCancelsSubscriptionAndCanBeRetried() = runTest {
        val stages=mutableListOf<StartupMilestone>();var cancelled=false
        val result=async {runCatching {observeStartupSources<List<Int>>({flow {try {awaitCancellation()} finally {cancelled=true}}},stages::add,{},100)}}
        runCurrent();advanceTimeBy(101);runCurrent()
        assertTrue(result.await().exceptionOrNull() is TimeoutCancellationException)
        assertTrue(cancelled);assertFalse(stages.contains(StartupMilestone.READY))
        observeStartupSources({flowOf(listOf(205))},stages::add,{})
        assertEquals(StartupMilestone.READY,stages.last())
    }
    @Test fun emptyFlowAndOwnerCancellationNeverClaimReady() = runTest {
        val stages=mutableListOf<StartupMilestone>()
        assertTrue(runCatching {observeStartupSources({emptyFlow<List<Int>>()},stages::add,{})}.isFailure)
        assertFalse(stages.contains(StartupMilestone.READY))
        val observer=launch {observeStartupSources<List<Int>>({flow {awaitCancellation()}},stages::add,{})}
        runCurrent();observer.cancelAndJoin();assertFalse(stages.contains(StartupMilestone.READY))
    }
}
