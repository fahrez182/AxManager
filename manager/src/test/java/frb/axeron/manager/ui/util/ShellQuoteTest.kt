package frb.axeron.manager.ui.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class ShellQuoteTest {
    @get:Rule val temp = TemporaryFolder()

    @Before fun requirePosixShell() {
        assumeFalse(System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true))
    }

    @Test fun argumentsRemainLiteral() {
        val marker = File(temp.root, "injected")
        val values = listOf("", "simple path", "'\"", "line\nline", "فارسی", "\$(touch ${marker.path})", "`touch ${marker.path}`")
        for (value in values) {
            val process = ProcessBuilder("sh", "-c", "printf '%s' ${shellQuote(value)}").start()
            val actual = process.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals(0, process.waitFor())
            assertEquals(value, actual)
        }
        assertFalse(marker.exists())
    }

    @Test fun savesBeforeExecutingAndDoesNotRunIfSaveFails() {
        val root = File(temp.root, "space ' path")
        val source = "printf 'ran-after-save\\n'\n"
        val encoded = Base64.getEncoder().encodeToString(source.toByteArray(Charsets.UTF_8))
        val plan = editorCommand(root.path, "sh", encoded)
        val run = ProcessBuilder("sh", "-c", plan.command).redirectErrorStream(true).start()
        val output = run.inputStream.readBytes().toString(Charsets.UTF_8)
        assertEquals(0, run.waitFor())
        assertEquals("ran-after-save\n", output)
        assertEquals(source, File(plan.path).readText())

        val notDirectory = temp.newFile("not-directory")
        val bad = editorCommand(notDirectory.path, "sh", encoded)
        val failed = ProcessBuilder("sh", "-c", bad.command).redirectErrorStream(true).start()
        val failedOutput = failed.inputStream.readBytes().toString(Charsets.UTF_8)
        assertNotEquals(0, failed.waitFor())
        assertFalse(failedOutput.contains("ran-after-save"))
    }
}
