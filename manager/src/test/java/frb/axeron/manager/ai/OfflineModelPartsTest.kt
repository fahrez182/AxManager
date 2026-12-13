package frb.axeron.manager.ai

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineModelPartsTest {
    @get:Rule val temp = TemporaryFolder()
    private val model = ByteArray(4096) { ((it * 31) % 251).toByte() }
    private val digest = MessageDigest.getInstance("SHA-256").digest(model).joinToString("") { "%02x".format(it) }

    private fun parts(): List<Pair<String, ByteArray>> {
        val gzip = ByteArrayOutputStream()
        OfflineModelFile.exportGzip(gzip, model.inputStream(), {}, model.size.toLong(), digest)
        return gzip.toByteArray().toList().chunked(100).mapIndexed { index, bytes ->
            "model.gguf.gz.part%03d".format(index) to bytes.toByteArray()
        }
    }

    @Test fun scrambledSelectionRestoresOriginal() {
        val target = temp.newFile("model.gguf")
        OfflineModelParts.open(parts().reversed()) { it.inputStream() }.use {
            OfflineModelFile.install(target, it, {}, model.size.toLong(), digest)
        }
        assertArrayEquals(model, target.readBytes())
    }

    @Test fun missingDuplicateAndMixedPartsAreRejected() {
        val parts = parts()
        for (bad in listOf(parts.drop(1), parts + parts[0], parts.dropLast(1) + ("other.gguf.gz.part%03d".format(parts.lastIndex) to parts.last().second))) {
            assertThrows(IOException::class.java) { OfflineModelParts.open(bad) { it.inputStream() } }
        }
    }

    @Test fun missingFinalPartPreservesPreviouslyInstalledModel() {
        val target = temp.newFile("model.gguf")
        target.writeText("previous")
        assertThrows(IOException::class.java) {
            OfflineModelParts.open(parts().dropLast(1)) { it.inputStream() }.use {
                OfflineModelFile.install(target, it, {}, model.size.toLong(), digest)
            }
        }
        assertEquals("previous", target.readText())
        assertEquals(listOf("model.gguf"), temp.root.list()?.toList())
    }
}
