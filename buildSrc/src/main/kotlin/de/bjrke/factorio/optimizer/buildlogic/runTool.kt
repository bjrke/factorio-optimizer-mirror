package de.bjrke.factorio.optimizer.buildlogic

import java.io.File

internal fun runTool(
    command: List<String>,
    directory: File,
    acceptedExitCodes: Set<Int> = setOf(0),
) {
    val exitCode = ProcessBuilder(command).directory(directory).inheritIO().start().waitFor()
    check(exitCode in acceptedExitCodes) { "${command.first()} failed (exit $exitCode)" }
}
