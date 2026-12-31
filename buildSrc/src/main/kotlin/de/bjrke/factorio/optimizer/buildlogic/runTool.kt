package de.bjrke.factorio.optimizer.buildlogic

import java.io.File

/**
 * Runs [command] as an argv list in [directory] and fails unless its exit code is in
 * [acceptedExitCodes]. Never pass the command through `sh -c`: a filename containing a quote could
 * break shell quoting or inject syntax; keep tool arguments as argv lists.
 */
internal fun runTool(
    command: List<String>,
    directory: File,
    acceptedExitCodes: Set<Int> = setOf(0),
) {
    val exitCode = ProcessBuilder(command).directory(directory).inheritIO().start().waitFor()
    check(exitCode in acceptedExitCodes) { "${command.first()} failed (exit $exitCode)" }
}
