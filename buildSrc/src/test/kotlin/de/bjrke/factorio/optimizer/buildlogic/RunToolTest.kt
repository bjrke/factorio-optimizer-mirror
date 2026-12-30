package de.bjrke.factorio.optimizer.buildlogic

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class RunToolTest {
    @Test
    fun `arguments reach the tool literally without shell interpretation`() {
        val directory = Files.createTempDirectory("run-tool").toFile()
        try {
            val record = File(directory, "args.txt")
            val script =
                File(directory, "record.sh").apply {
                    writeText("#!/bin/sh\nprintf '%s\\n' \"\$@\" > '${record.path}'\n")
                    setExecutable(true)
                }
            val argument = "it's; touch pwned.png"

            runTool(listOf(script.path, argument), directory)

            assertEquals(argument, record.readText().trimEnd('\n'))
            assertFalse(File(directory, "pwned.png").exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `an allowed non-zero exit code succeeds and any other fails`() {
        val directory = Files.createTempDirectory("run-tool").toFile()
        try {
            val script =
                File(directory, "exit.sh").apply {
                    writeText("#!/bin/sh\nexit \"\$1\"\n")
                    setExecutable(true)
                }

            runTool(listOf(script.path, "98"), directory, acceptedExitCodes = setOf(0, 98, 99))

            assertFailsWith<IllegalStateException> {
                runTool(listOf(script.path, "1"), directory, acceptedExitCodes = setOf(0, 98, 99))
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
