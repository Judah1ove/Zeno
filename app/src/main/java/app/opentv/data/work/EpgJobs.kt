package app.opentv.data.work

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.Observer
import androidx.work.*
import app.opentv.core.ServiceLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Application-owned status; WorkManager owns execution and retries, Room owns completed data. */
class EpgJobs(private val context:Context) {
    data class State(val running:Boolean=false,val message:String="",val matched:Int=0,val total:Int=0,val fallback:Int=0,val lastSuccess:Long=0)
    private val prefs=context.getSharedPreferences("zeno_epg_jobs",Context.MODE_PRIVATE)
    private fun read():State=runCatching {
        val j=JSONObject(prefs.getString("state","{}")!!)
        State(j.optBoolean("running"),j.optString("message"),j.optInt("matched"),j.optInt("total"),j.optInt("fallback"),j.optLong("lastSuccess"))
    }.getOrDefault(State())
    private val mutable=MutableStateFlow(read())
    val state=mutable.asStateFlow()
    private val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener {_,_->mutable.value=read()}
    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
        Handler(Looper.getMainLooper()).post {
            manager(context).getWorkInfosForUniqueWorkLiveData(NAME).observeForever(Observer { work ->
                val active=work.any {it.state==WorkInfo.State.RUNNING || it.state==WorkInfo.State.ENQUEUED || it.state==WorkInfo.State.BLOCKED}
                val value=read()
                mutable.value=value.copy(running=active,
                    message=if(!active && value.running) "Previous sync was interrupted. Saved listings are available; run Smart EPG Sync to retry." else value.message)
            })
        }
    }
    fun publish(value:State) {
        prefs.edit().putString("state",JSONObject().put("running",value.running).put("message",value.message)
            .put("matched",value.matched).put("total",value.total).put("fallback",value.fallback).put("lastSuccess",value.lastSuccess).toString()).apply()
        mutable.value=value
    }
    fun enqueue(force:Boolean=true,feedId:Long?=null) {
        if(state.value.running) return
        val request=OneTimeWorkRequestBuilder<EpgSyncWorker>()
            .setInputData(workDataOf("force" to force,"feedId" to (feedId ?: -1L)))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL,15,TimeUnit.MINUTES).build()
        publish(state.value.copy(running=true,message="Guide sync queued; waiting for network and Android scheduling…"))
        manager(context).enqueueUniqueWork(NAME,ExistingWorkPolicy.KEEP,request)
    }
    fun schedule() {
        val request=PeriodicWorkRequestBuilder<EpgRefreshTrigger>(24,TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        manager(context).enqueueUniquePeriodicWork(PERIODIC,ExistingPeriodicWorkPolicy.UPDATE,request)
    }
    fun startIfDue() {
        if(state.value.lastSuccess>0) schedule()
        if(System.currentTimeMillis()-state.value.lastSuccess>=TimeUnit.HOURS.toMillis(24)) enqueue(false)
    }
    companion object {
        const val NAME="zeno-smart-epg-sync"
        const val PERIODIC="zeno-daily-epg-trigger"
        fun manager(context:Context):WorkManager {
            return try {WorkManager.getInstance(context)} catch(_:IllegalStateException) {
                runCatching {WorkManager.initialize(context,Configuration.Builder().setMinimumLoggingLevel(android.util.Log.WARN).build())}
                WorkManager.getInstance(context)
            }
        }
    }
}

class EpgRefreshTrigger(context:Context,params:WorkerParameters):CoroutineWorker(context,params) {
    override suspend fun doWork():Result { ServiceLocator.get(applicationContext).epgJobs.enqueue(false);return Result.success() }
}

class EpgSyncWorker @JvmOverloads constructor(context:Context,params:WorkerParameters,
    private val repositoryOverride:app.opentv.data.repo.EpgRepository?=null):CoroutineWorker(context,params) {
    override suspend fun doWork():Result {
        val graph=ServiceLocator.get(applicationContext);val jobs=graph.epgJobs
        jobs.publish(jobs.state.value.copy(running=true,message="Preparing guide sources…"))
        return try {
            val summary=(repositoryOverride ?: graph.epgRepository).syncAll(System.currentTimeMillis(),force=inputData.getBoolean("force",true),
                onlyFeedId=inputData.getLong("feedId",-1).takeIf {it>=0},onProgress={message->jobs.publish(jobs.state.value.copy(running=true,message=message))})
            val message=if(summary.feedsEnabled==0) "Enable a guide source or add an XMLTV URL."
                else "${summary.feedsSucceeded} source(s) updated · ${summary.programmesWritten} programmes. ${summary.channelsTotal} scanned · ${summary.channelsMatched} matched · ${summary.channelsTotal-summary.channelsMatched} unmatched. ${summary.feedsFailed} source(s) failed; see source details."
            jobs.publish(EpgJobs.State(false,message,summary.channelsMatched,summary.channelsTotal,summary.fallbackMatched,
                if(summary.feedsSucceeded>0) System.currentTimeMillis() else jobs.state.value.lastSuccess))
            if(summary.feedsSucceeded>0) jobs.schedule()
            runCatching {graph.recordingEngine.rescanSeriesRules()}
            // Permanent 404/auth failures stay visible without creating an endless download loop.
            val transient=graph.database.epgFeeds().all().any {it.enabled && (it.lastResult.contains("timed out",true)||it.lastResult.contains("network",true)||it.lastResult.contains("could not be reached",true)||Regex("HTTP 5[0-9]{2}").containsMatchIn(it.lastResult))}
            if(summary.feedsSucceeded==0 && transient && runAttemptCount<3) Result.retry() else Result.success()
        } catch(cancel:CancellationException) {
            jobs.publish(jobs.state.value.copy(running=false,message="Guide sync interrupted; completed listings were saved. Android may retry when execution is permitted."));throw cancel
        } catch(_:Exception) {
            jobs.publish(jobs.state.value.copy(running=false,message="Guide sync could not finish. Saved listings were kept."))
            if(runAttemptCount<3) Result.retry() else Result.failure()
        }
    }
}
