package de.bjrke.factorio.optimizer.buildlogic

import java.io.File
import java.io.IOException
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import org.gradle.api.logging.Logging

private val LOGGER = Logging.getLogger("de.bjrke.factorio.optimizer.buildlogic.devServer")

/**
 * Serves [siteDir] on `http://localhost:<port>` with the JDK's `jwebserver`, started detached so
 * the build that calls this can end and release its project lock; a foreground server would hold
 * that lock for as long as it serves. There is no live reload: rerun the distribution task and
 * refresh.
 *
 * A port that already answers is reported and opened in the browser instead of failing: a running
 * UI is not a build error, whether it is this task or the webpack dev server. Every run opens the
 * URL, waits for a freshly started server's first answer before opening (a browser opened earlier
 * shows a connection error), and without `xdg-open` only logs it. Pid and log files live in
 * [stateDir], one pair per port, because [stopDevServer] needs the pid and `clean` deletes the site
 * they belong to, not them. The static server only reads the site one request at a time, so
 * `build/` stays disposable: a clean can delete it while the server runs (it answers 404 until the
 * next distribution writes it again).
 */
fun devServer(siteDir: File, stateDir: File, port: String) {
    val url = "http://localhost:$port"

    if (portInUse(port)) {
        LOGGER.lifecycle("$url is already in use; opening it (stop it first to restart)")
        openBrowser(url)
        return
    }

    stateDir.mkdirs()
    val server =
        ProcessBuilder(jwebserver(), "-b", "127.0.0.1", "-p", port, "-d", siteDir.path)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile(stateDir, port)))
            .start()
    val info = server.info()
    val record =
        listOf(
            server.pid().toString(),
            info.startInstant().map { it.toEpochMilli().toString() }.orElse(""),
            info.command().orElse(""),
        )
    pidFile(stateDir, port).writeText(record.joinToString("\n"))
    LOGGER.lifecycle("serving ${siteDir.path} on $url (pid ${server.pid()})")
    LOGGER.lifecycle("log: ${logFile(stateDir, port).path}; stop with ./gradlew stopDevServer")

    // Opening the browser before the server accepts connections only shows a connection error.
    repeat(30) {
        if (portInUse(port)) {
            openBrowser(url)
            return
        }
        Thread.sleep(100)
    }
    LOGGER.lifecycle("$url is not answering yet, see ${logFile(stateDir, port).path}")
}

/**
 * Stops every server [devServer] recorded in [stateDir] and forgets its pid file. A process is
 * signaled only when its start time and command still match the recorded ones, so a pid reused
 * after a reboot or crash is never mistaken for the dev server.
 */
fun stopDevServer(stateDir: File) {
    var stoppedAny = false
    recordedServers(stateDir).forEach { pidFile ->
        val record = readServerRecord(pidFile)
        val server = record?.let { ProcessHandle.of(it.pid).orElse(null) }
        if (record != null && server != null && matchesRecord(server, record)) {
            server.destroy()
            try {
                server.onExit().get(5, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                server.destroyForcibly()
            }
            LOGGER.lifecycle("stopped dev server (pid ${server.pid()})")
            stoppedAny = true
        } else if (record == null) {
            LOGGER.lifecycle("ignoring unreadable dev server pid file ${pidFile.name}")
        } else if (server != null && server.isAlive) {
            LOGGER.lifecycle("not stopping pid ${record.pid}: it is not the recorded dev server")
        }
        pidFile.delete()
    }
    if (!stoppedAny) LOGGER.lifecycle("dev server is not running")
}

private data class ServerRecord(val pid: Long, val startMillis: Long?, val command: String?)

/**
 * Pid files hold pid, start time and command on three lines. A legacy or truncated file is
 * unreadable and therefore never signals anything.
 */
private fun readServerRecord(pidFile: File): ServerRecord? {
    val lines = pidFile.readLines()
    if (lines.size != 3) return null
    val pid = lines[0].trim().toLongOrNull() ?: return null
    return ServerRecord(
        pid = pid,
        startMillis = lines[1].trim().toLongOrNull(),
        command = lines[2].trim().ifEmpty { null },
    )
}

private fun matchesRecord(server: ProcessHandle, record: ServerRecord): Boolean {
    if (!server.isAlive) return false
    val info = server.info()
    val startMillis = info.startInstant().map { it.toEpochMilli() }.orElse(null)
    return record.startMillis != null &&
        startMillis == record.startMillis &&
        record.command != null &&
        info.command().orElse(null) == record.command
}

private fun pidFile(stateDir: File, port: String) = stateDir.resolve("jwebserver-$port.pid")

private fun logFile(stateDir: File, port: String) = stateDir.resolve("jwebserver-$port.log")

private fun recordedServers(stateDir: File): List<File> =
    stateDir
        .listFiles()
        .orEmpty()
        .filter { it.name.startsWith("jwebserver-") && it.name.endsWith(".pid") }
        .sorted()

/** Falls back to a `jwebserver` on the path when the build JVM is not a full JDK image. */
private fun jwebserver(): String =
    File(System.getProperty("java.home"), "bin/jwebserver").takeIf { it.canExecute() }?.path
        ?: "jwebserver"

private fun portInUse(port: String): Boolean =
    try {
        Socket("127.0.0.1", port.toInt()).use { true }
    } catch (_: IOException) {
        false
    }

/** `xdg-open` is the desktop opener on Linux; without one the URL is already in the log. */
private fun openBrowser(url: String) {
    try {
        ProcessBuilder("xdg-open", url)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start()
    } catch (_: IOException) {
        LOGGER.lifecycle("no browser opener found; open $url")
    }
}
