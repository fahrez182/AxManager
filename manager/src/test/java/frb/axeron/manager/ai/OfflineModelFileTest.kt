package frb.axeron.manager.ai

import java.io.IOException
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineModelFileTest {
    @get:Rule val temp = TemporaryFolder()

    private val expected = "GGUF test fixture".toByteArray()
    private val digest = MessageDigest.getInstance("SHA-256").digest(expected).joinToString("") { "%02x".format(it) }

    @Test fun onlyVerifiedModelReplacesInstalledFile() {
        val target = temp.newFile("model.gguf")
        val original = "previous".toByteArray()
        target.writeBytes(original)
        val corrupt = expected.clone().also { it[0] = 0 }
        for (invalid in listOf(corrupt, expected.copyOf(4), expected + byteArrayOf(0))) {
            assertThrows(IOException::class.java) {
                OfflineModelFile.install(target, invalid.inputStream(), {}, expected.size.toLong(), digest)
            }
            assertArrayEquals(original, target.readBytes())
        }
        OfflineModelFile.install(target, expected.inputStream(), {}, expected.size.toLong(), digest)
        assertArrayEquals(expected, target.readBytes())
        assertEquals(listOf("model.gguf"), temp.root.list()?.toList())
    }

    @Test fun gzipCopyRoundTripsAndImportsWithoutChangingBytes() {
        val compressed = ByteArrayOutputStream()
        OfflineModelFile.exportGzip(compressed, expected.inputStream(), {}, expected.size.toLong(), digest)
        val archive = compressed.toByteArray()
        assertArrayEquals(expected, GZIPInputStream(archive.inputStream()).use { it.readBytes() })
        val target = temp.newFile("imported.gguf")
        target.writeText("previous")
        OfflineModelFile.install(target, archive.inputStream(), {}, expected.size.toLong(), digest)
        assertArrayEquals(expected, target.readBytes())
    }

    @Test fun gzipFailureAndOversizedExpansionKeepExistingModel() {
        val output = ByteArrayOutputStream()
        OfflineModelFile.exportGzip(output, (expected + byteArrayOf(1)).inputStream(), {},
            (expected.size + 1).toLong(),
            MessageDigest.getInstance("SHA-256").digest(expected + byteArrayOf(1))
                .joinToString("") { "%02x".format(it) })
        val target = temp.newFile("model.gguf")
        val previous = "previous".toByteArray()
        target.writeBytes(previous)
        val compressed = output.toByteArray()
        for (bad in listOf(compressed, compressed.copyOf(compressed.size - 3))) {
            assertThrows(IOException::class.java) {
                OfflineModelFile.install(target, bad.inputStream(), {}, expected.size.toLong(), digest)
            }
            assertArrayEquals(previous, target.readBytes())
        }
        assertEquals(listOf("model.gguf"), temp.root.list()?.toList())
    }

    @Test fun truncatedGzipWithCorrectContentsKeepsExistingModel() {
        val output = ByteArrayOutputStream()
        OfflineModelFile.exportGzip(output, expected.inputStream(), {}, expected.size.toLong(), digest)
        val archive = output.toByteArray()
        val target = temp.newFile("model.gguf")
        target.writeText("previous")
        assertThrows(IOException::class.java) {
            OfflineModelFile.install(target, archive.copyOf(archive.size - 3).inputStream(), {}, expected.size.toLong(), digest)
        }
        assertEquals("previous", target.readText())
        assertEquals(listOf("model.gguf"), temp.root.list()?.toList())
    }

    @Test fun gzipExportRejectsWrongSourceAndCancellation() {
        assertThrows(IOException::class.java) {
            OfflineModelFile.exportGzip(ByteArrayOutputStream(), "wrong".byteInputStream(), {},
                expected.size.toLong(), digest)
        }
        var checks = 0
        assertThrows(CancellationException::class.java) {
            OfflineModelFile.exportGzip(ByteArrayOutputStream(), expected.inputStream(),
                { if (++checks == 2) throw CancellationException() }, expected.size.toLong(), digest)
        }
    }

    @Test fun cancellationLeavesNoPartialFile() {
        val target = temp.newFile("model.gguf")
        val original = "previous".toByteArray()
        target.writeBytes(original)
        var calls = 0
        assertThrows(CancellationException::class.java) {
            OfflineModelFile.install(target, expected.inputStream(), {
                if (++calls == 2) throw CancellationException()
            }, expected.size.toLong(), digest)
        }
        assertArrayEquals(original, target.readBytes())
        assertEquals(listOf("model.gguf"), temp.root.list()?.toList())
    }
}
