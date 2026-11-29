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
 * that lock for as long as it serves.
 *
 * A port that already answers is reported and opened in the browser instead of failing: a running
 * UI is not a build error, whether it is this task or the webpack dev server. Pid and log files
 * live in [stateDir], one pair per port, because [stopDevServer] needs the pid and `clean` deletes
 * the site they belong to, not them.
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
    pidFile(stateDir, port).writeText(server.pid().toString())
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

/** Stops every server [devServer] recorded in [stateDir] and forgets its pid file. */
fun stopDevServer(stateDir: File) {
    var stoppedAny = false
    recordedServers(stateDir).forEach { pidFile ->
        val pid = pidFile.readText().trim().toLongOrNull()
        val server = pid?.let { ProcessHandle.of(it).orElse(null) }?.takeIf { it.isAlive }
        if (server != null) {
            server.destroy()
            try {
                server.onExit().get(5, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                server.destroyForcibly()
            }
            LOGGER.lifecycle("stopped dev server (pid ${server.pid()})")
            stoppedAny = true
        }
        pidFile.delete()
    }
    if (!stoppedAny) LOGGER.lifecycle("dev server is not running")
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
