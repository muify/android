package com.muify.app.debug

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import androidx.core.content.FileProvider
import com.muify.app.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/** Size at which the active debug log is rotated to `*.1` (keeps at most two log files). */
internal const val MAX_DEBUG_LOG_BYTES = 1_500_000L

/**
 * Rotates [file] to `file.1` when it reaches [maxBytes]. Kept free of Android types so log
 * rotation can be unit-tested on the JVM.
 */
internal fun rotateLogIfNeeded(file: File, maxBytes: Long = MAX_DEBUG_LOG_BYTES) {
    if (!file.isFile || file.length() < maxBytes) return
    val backup = File(file.parentFile, file.name + ".1")
    runCatching {
        if (backup.exists()) backup.delete()
        if (!file.renameTo(backup)) {
            file.copyTo(backup, overwrite = true)
            file.delete()
        }
    }
}

/** Appends one chunk to [file], rotating first when it is already at [maxBytes]. */
internal fun appendDebugLog(file: File, text: String, maxBytes: Long = MAX_DEBUG_LOG_BYTES) {
    file.parentFile?.mkdirs()
    rotateLogIfNeeded(file, maxBytes)
    FileOutputStream(file, true).use { out ->
        out.write(text.toByteArray(Charsets.UTF_8))
        out.flush()
    }
}

/**
 * Opt-in, low-overhead diagnostic log for field debugging.
 *
 * Disabled by default and toggled from Settings → Diagnostics. When enabled it appends small
 * timestamped lines for app start, playback and cloud-sync events, plus uncaught Java exception
 * stacks from the process-wide crash handler. It creates no timers or wakeups of its own:
 * playback heartbeats ride on the existing 30-second foreground position persist, and track
 * transitions/sync runs are event-driven. Log files are bounded and never leave the device
 * unless the user explicitly shares them.
 */
object Diagnostics {
    private const val PREFS_NAME = "muify_diagnostics"
    private const val PREF_ENABLED = "enabled"
    private const val DIR_NAME = "debug-logs"
    private const val LOG_NAME = "muify-debug.log"
    private const val CRASH_NAME = "muify-last-crash.txt"
    private const val MAX_MESSAGE_CHARS = 4_000
    private const val MAX_STACK_CHARS = 48_000
    private const val MAX_CRASH_CHARS = 512_000

    @Volatile
    var enabled: Boolean = false
        private set

    @Volatile
    private var appContext: Context? = null
    private val lock = Any()
    private val timeFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US)
    private val writeExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "muify-diagnostics").apply { isDaemon = true }
    }
    private var crashHandlerInstalled = false

    /** Reads the persisted toggle and installs the crash handler. Call once from Application. */
    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        enabled = runCatching {
            app.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getBoolean(PREF_ENABLED, false)
        }.getOrDefault(false)
        installCrashHandler()
    }

    /** Persists the toggle (SharedPreferences for crash/startup access) and logs the change. */
    fun setEnabled(enabled: Boolean) {
        val changed = this.enabled != enabled
        this.enabled = enabled
        appContext?.let { context ->
            runCatching {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putBoolean(PREF_ENABLED, enabled)
                    .apply()
            }
        }
        if (changed) {
            val message = if (enabled) {
                "debug logging enabled (version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                    "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT})"
            } else {
                "debug logging disabled"
            }
            writeLine("diagnostics", message)
        }
    }

    /** Appends one event line. Never throws; cheap no-op when logging is off. */
    fun log(category: String, message: String) {
        if (!enabled) return
        writeLineAsync(category, message)
    }

    /** Lazy overload so callers avoid building expensive message strings when logging is off. */
    inline fun log(category: String, message: () -> String) {
        if (!enabled) return
        log(category, message())
    }

    /** Appends an exception headline and capped stack trace. Never throws. */
    fun logThrowable(category: String, throwable: Throwable, note: String = "") {
        if (!enabled) return
        val context = appContext ?: return
        runCatching {
            val stack = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }
                .toString()
                .take(MAX_STACK_CHARS)
            val head = buildString {
                if (note.isNotBlank()) append(note).append(" · ")
                append(throwable.javaClass.name).append(": ").append(throwable.message.orEmpty())
            }
            val body = buildString {
                append(timestamp())
                append(" [").append(category).append("] ")
                append(head.replace('\n', ' ').take(MAX_MESSAGE_CHARS))
                append('\n')
                stack.lineSequence().take(200).forEach { line ->
                    append("  ").append(line.take(400)).append('\n')
                }
            }
            synchronized(lock) { appendDebugLog(logFile(context), body) }
        }
    }

    /** Heap usage snapshot included in events and crash reports. */
    fun memorySummary(): String {
        val runtime = Runtime.getRuntime()
        val used = runtime.totalMemory() - runtime.freeMemory()
        fun mb(bytes: Long): Long = bytes / (1024L * 1024L)
        return "heap=${mb(used)}/${mb(runtime.totalMemory())}MB max=${mb(runtime.maxMemory())}MB"
    }

    /** Device and OS line included in app-start and crash entries. */
    fun deviceSummary(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} SDK ${Build.VERSION.SDK_INT}"

    /** App-specific external storage when available (adb/Android/data), else private filesDir. */
    fun logDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, DIR_NAME).apply { mkdirs() }
    }

    fun logFile(context: Context): File = File(logDir(context), LOG_NAME)

    fun crashFile(context: Context): File = File(logDir(context), CRASH_NAME)

    /**
     * Opens the system share sheet with the debug log and last crash report (if any). Nothing is
     * uploaded automatically; the user chooses the destination.
     */
    fun shareLog(context: Context): Boolean {
        val dir = logDir(context)
        val files = listOf(File(dir, LOG_NAME), File(dir, CRASH_NAME))
            .filter { it.isFile && it.length() > 0L }
            .ifEmpty {
                val placeholder = File(dir, LOG_NAME)
                runCatching { placeholder.writeText("Muify debug log — no entries yet.\n") }
                listOfNotNull(placeholder.takeIf { it.isFile })
            }
        val uris = ArrayList<Uri>(files.size)
        for (file in files) {
            runCatching {
                uris += FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        }
        if (uris.isEmpty()) return false
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uris.single())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "text/plain"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            }
        }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, "Share Muify debug log").apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
            true
        }.getOrDefault(false)
    }

    private fun writeLineAsync(category: String, message: String) {
        val context = appContext ?: return
        val clean = message.replace('\n', ' ').replace('\r', ' ').take(MAX_MESSAGE_CHARS)
        val line = "${timestamp()} [$category] $clean\n"
        writeExecutor.execute {
            runCatching { synchronized(lock) { appendDebugLog(logFile(context), line) } }
        }
    }

    private fun writeLine(category: String, message: String) {
        val context = appContext ?: return
        runCatching {
            val clean = message.replace('\n', ' ').replace('\r', ' ').take(MAX_MESSAGE_CHARS)
            val line = "${timestamp()} [$category] $clean\n"
            synchronized(lock) { appendDebugLog(logFile(context), line) }
        }
    }

    private fun timestamp(): String = synchronized(lock) { timeFormat.format(Date()) }

    private fun installCrashHandler() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (enabled) {
                runCatching { recordCrash(thread, throwable) }
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
    }

    private fun recordCrash(thread: Thread, throwable: Throwable) {
        val context = appContext ?: return
        runCatching {
            val stack = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }
                .toString()
                .take(MAX_STACK_CHARS)
            val details = buildString {
                append("Muify crash report\n")
                append("time=").append(timestamp()).append('\n')
                append("version=").append(BuildConfig.VERSION_NAME)
                    .append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
                append("device=").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                    .append(" · Android ").append(Build.VERSION.RELEASE)
                    .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n")
                append("thread=").append(thread.name).append('\n')
                append("memory=").append(memorySummary()).append("\n\n")
                append(stack)
                if (!stack.endsWith("\n")) append('\n')
            }
            synchronized(lock) {
                val dir = logDir(context)
                dir.mkdirs()
                runCatching { File(dir, CRASH_NAME).writeText(details.take(MAX_CRASH_CHARS)) }
                val line = "${timestamp()} [crash] uncaught ${throwable.javaClass.name}: " +
                    "${throwable.message.orEmpty()} (thread ${thread.name})\n"
                runCatching { appendDebugLog(File(dir, LOG_NAME), line) }
            }
        }
    }
}
