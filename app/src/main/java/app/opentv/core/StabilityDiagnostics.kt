package app.opentv.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Debug
import java.io.File

/** Bounded, private diagnostics. Never records URLs, names, credentials or exception messages. */
object StabilityDiagnostics {
    private const val CAPACITY = 96
    private val eventPattern = Regex("[a-z_]{1,40}")
    private val events = ArrayDeque<String>()
    @Volatile private var installed = false

    @Synchronized fun record(event: String, value: Long? = null, generation: Long? = null) {
        // Event identifiers are literals supplied by our code, not provider/server data.
        if (!event.matches(eventPattern)) return
        if (events.size == CAPACITY) events.removeFirst()
        events.addLast("${System.currentTimeMillis()} $event ${value ?: ""} ${generation ?: ""}")
    }

    @Synchronized internal fun snapshot(): String = events.joinToString("\n")

    internal fun exceptionSummary(error: Throwable): String = buildString {
        var cause: Throwable? = error
        repeat(4) {
            val current = cause ?: return@repeat
            append(current.javaClass.name).append('\n')
            current.stackTrace.take(24).forEach { append(" at ").append(it.className).append('.')
                .append(it.methodName).append(':').append(it.lineNumber).append('\n') }
            cause = current.cause.takeUnless { it === current }
        }
    }.take(12_000)

    private fun memory(): String {
        val runtime = Runtime.getRuntime()
        return "heap=${runtime.totalMemory()-runtime.freeMemory()} max=${runtime.maxMemory()} native=${Debug.getNativeHeapAllocatedSize()}"
    }

    /** Fixed filenames are replaced, never appended. Each report is at most 24 KB. */
    @Synchronized internal fun writeReport(context: Context, name: String, extra: String = "") {
        require(name == "last-crash.txt" || name == "recent-events.txt")
        val directory = File(context.filesDir, "zeno-diagnostics").apply { mkdirs() }
        val report = "${System.currentTimeMillis()} ${memory()}\n${snapshot()}\n$extra".take(24_000)
        val bytes = report.toByteArray(Charsets.UTF_8)
        File(directory, name).writeBytes(bytes.copyOf(minOf(bytes.size, 24_000)))
    }

    @Synchronized fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try { runCatching { writeReport(app, "last-crash.txt", exceptionSummary(error)) } }
            finally {
                if (previous != null) previous.uncaughtException(thread, error)
                else { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
            }
        }
        record("process_started")
    }

    /** Call off the UI thread; the OS also records native crashes and some memory/process kills. */
    fun readPreviousExit(context: Context) {
        // Preserve one bounded previous-session snapshot before replacing the current report.
        runCatching {
            val directory = File(context.filesDir, "zeno-diagnostics")
            val recent = File(directory, "recent-events.txt")
            if (recent.exists()) recent.reader().use { input ->
                val buffer = CharArray(24_000)
                val count = input.read(buffer)
                if (count > 0) File(directory, "previous-events.txt").writeText(String(buffer, 0, count))
            }
        }
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            manager.getHistoricalProcessExitReasons(context.packageName, 0, 3).forEach {
                record("previous_exit", it.reason.toLong(), it.timestamp)
                record("previous_exit_pss_rss", it.pss, it.rss)
                record("previous_exit_status", it.status.toLong())
            }
        }
        runCatching { writeReport(context, "recent-events.txt") }
    }

    fun flush(context: Context) { runCatching { writeReport(context, "recent-events.txt") } }
}
