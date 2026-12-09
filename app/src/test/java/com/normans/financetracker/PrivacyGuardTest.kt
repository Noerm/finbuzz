package com.normans.financetracker

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source guard for PRD §8.5 and §11: no network code, no stray logging. Only AppLog may touch
 * android.util.Log, and it logs constant event names only.
 */
class PrivacyGuardTest {
    private val mainSources: List<File> = run {
        // Gradle runs unit tests with the module directory as the working directory.
        val root = listOf(File("src/main/java"), File("app/src/main/java")).first { it.isDirectory }
        root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    }

    private fun offenders(pattern: Regex, allowed: (File) -> Boolean = { false }): List<String> =
        mainSources.filterNot(allowed).flatMap { file ->
            file.readLines().mapIndexedNotNull { i, line ->
                if (pattern.containsMatchIn(line)) "${file.name}:${i + 1}: ${line.trim()}" else null
            }
        }

    @Test fun sourcesWereFound() {
        assertTrue(mainSources.size > 10)
    }

    @Test fun noNetworkingApis() {
        val found = offenders(Regex("""import\s+(java\.net\.|javax\.net\.|okhttp3?\.|retrofit2?\.|io\.ktor\.|android\.net\.http)|HttpURLConnection|Socket\("""))
        assertTrue("network code found:\n${found.joinToString("\n")}", found.isEmpty())
    }

    @Test fun onlyAppLogCallsAndroidLog() {
        val found = offenders(Regex("""android\.util\.Log\b|\bLog\.[vdiwe]\(""")) { it.name == "AppLog.kt" }
        assertTrue("direct logging found:\n${found.joinToString("\n")}", found.isEmpty())
    }

    @Test fun noPrintlnOrStackTraces() {
        val found = offenders(Regex("""\bprintln\(|\bprint\(|printStackTrace\("""))
        assertTrue("console output found:\n${found.joinToString("\n")}", found.isEmpty())
    }

    @Test fun appLogNeverInterpolatesExceptionMessages() {
        val found = offenders(Regex("""AppLog\.\w+\(.*(\.message|\.localizedMessage|\$\{?(amount|title|note|text))"""))
        assertTrue("possible sensitive log arguments:\n${found.joinToString("\n")}", found.isEmpty())
    }
}
