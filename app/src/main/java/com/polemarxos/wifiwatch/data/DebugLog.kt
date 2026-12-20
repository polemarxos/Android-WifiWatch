package com.polemarxos.wifiwatch.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Error log: the last 500 lines in filesDir/debug.log. Settings → About → Error log. */
object DebugLog {
    private const val MAX = 500
    private var file: File? = null
    private val lines = ArrayDeque<String>()
    private val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    @Synchronized
    fun init(context: Context) {
        if (file != null) return
        val f = File(context.filesDir, "debug.log")
        file = f
        runCatching { f.readLines().takeLast(MAX).forEach { lines.addLast(it) } }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            error("CRASH in ${t.name}", e)
            previous?.uncaughtException(t, e)
        }
    }

    @Synchronized
    fun log(msg: String) {
        val line = "${time.format(Date())}  $msg"
        lines.addLast(line)
        while (lines.size > MAX) lines.removeFirst()
        file?.let { f -> runCatching { f.writeText(lines.joinToString("\n")) } }
    }

    fun error(msg: String, e: Throwable? = null) {
        log("ERROR $msg" + (e?.let { ": ${it.javaClass.simpleName}: ${it.message}\n" + it.stackTrace.take(6).joinToString("\n") { s -> "    at $s" } } ?: ""))
    }

    @Synchronized
    fun text(): String = lines.joinToString("\n")

    @Synchronized
    fun clear() {
        lines.clear()
        file?.let { runCatching { it.writeText("") } }
    }
}
