package de.bjrke.factorio.optimizer.buildlogic

import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DevServerTest {
    @Test
    fun `stale and legacy pid files never signal an unrelated process`() {
        val stateDir = Files.createTempDirectory("dev-server").toFile()
        val process = ProcessBuilder("sleep", "60").start()
        try {
            val info = process.toHandle().info()
            val startMillis = requireNotNull(info.startInstant().orElse(null)).toEpochMilli()
            val command = requireNotNull(info.command().orElse(null))
            writeRecord(stateDir, 8080, process.pid(), startMillis + 1000, command)
            writeRecord(stateDir, 8081, process.pid(), startMillis, "$command-other")
            stateDir.resolve("jwebserver-8082.pid").writeText(process.pid().toString())

            stopDevServer(stateDir)

            assertTrue(process.isAlive, "unrelated process must survive stopDevServer")
            assertEquals(emptyList(), stateDir.listFiles().orEmpty().map { it.name })
        } finally {
            process.destroyForcibly()
            process.waitFor(5, TimeUnit.SECONDS)
            stateDir.deleteRecursively()
        }
    }

    @Test
    fun `matching pid record stops the recorded process`() {
        val stateDir = Files.createTempDirectory("dev-server").toFile()
        val process = ProcessBuilder("sleep", "60").start()
        try {
            val info = process.toHandle().info()
            val startMillis = requireNotNull(info.startInstant().orElse(null)).toEpochMilli()
            val command = requireNotNull(info.command().orElse(null))
            writeRecord(stateDir, 8080, process.pid(), startMillis, command)

            stopDevServer(stateDir)

            assertFalse(process.isAlive, "recorded process must be stopped")
            assertFalse(stateDir.resolve("jwebserver-8080.pid").exists())
        } finally {
            process.destroyForcibly()
            process.waitFor(5, TimeUnit.SECONDS)
            stateDir.deleteRecursively()
        }
    }

    private fun writeRecord(
        stateDir: File,
        port: Int,
        pid: Long,
        startMillis: Long,
        command: String,
    ) {
        val record = listOf(pid.toString(), startMillis.toString(), command).joinToString("\n")
        stateDir.resolve("jwebserver-$port.pid").writeText(record)
    }
}
