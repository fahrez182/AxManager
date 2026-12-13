package frb.axeron.manager.ai

import java.io.RandomAccessFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineModelTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun existingLightInstallAndLargeModelsHaveSeparateStorage() {
        val directory = temp.root
        val light = OfflineModel.LIGHT
        val advanced = OfflineModel.ADVANCED
        assertEquals("qwen2.5-0.5b-q4-k-m-v1.gguf", light.fileIn(directory).name)
        assertEquals(3, OfflineModel.entries.map { it.fileIn(directory).name }.toSet().size)
        RandomAccessFile(light.fileIn(directory), "rw").use { it.setLength(light.bytes) }
        advanced.fileIn(directory).writeText("partial file")
        assertTrue(light.isInstalledIn(directory))
        assertFalse(advanced.isInstalledIn(directory))
        assertEquals(light, OfflineModel.preferredIn(directory))
    }

    @Test fun highMemoryPressureBlocksInferenceAndLightCanBeUsedWithLessRam() {
        val available = 2L * 1024 * 1024 * 1024
        assertTrue(OfflineModel.LIGHT.canRunWith(available, false))
        assertTrue(OfflineModel.BALANCED.canRunWith(available, false))
        assertFalse(OfflineModel.ADVANCED.canRunWith(available, false))
        assertTrue(OfflineModel.ADVANCED.canRunWith(available * 2, false))
        assertFalse(OfflineModel.ADVANCED.canRunWith(available * 2, true))
    }

    @Test fun advancedShortAnswerModeDoesNotChangeLegacyPrompts() {
        val question = "سلام"
        assertEquals(question, OfflineModel.LIGHT.formatQuestion(question))
        assertEquals(question, OfflineModel.BALANCED.formatQuestion(question))
        assertEquals("$question\n/no_think", OfflineModel.ADVANCED.formatQuestion(question))
        assertEquals("درود", OfflineModel.ADVANCED.formatAnswer("<think>\n\n</think>\n\nدرود"))
        assertEquals("درود", OfflineModel.ADVANCED.formatAnswer("درود"))
    }
}
