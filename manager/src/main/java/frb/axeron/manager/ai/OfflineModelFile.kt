package frb.axeron.manager.ai

import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal object OfflineModelFile {
    fun install(
        target: File,
        input: InputStream,
        checkCancelled: () -> Unit,
        size: Long,
        sha256: String,
    ) {
        val directory = checkNotNull(target.parentFile)
        val pending = File.createTempFile("model-", ".partial", directory)
        try {
            // A model can be provided as original GGUF or lossless gzip. Do not close the caller's input.
            val source = PushbackInputStream(object : FilterInputStream(input) {
                override fun close() {}
            }, 2)
            val first = source.read()
            val second = source.read()
            if (second >= 0) source.unread(second)
            if (first >= 0) source.unread(first)
            val decoded = if (first == 0x1f && second == 0x8b) GZIPInputStream(source, 128 * 1024) else source
            decoded.use { contents ->
                FileOutputStream(pending).use { output ->
                    copyVerified(contents, output, checkCancelled, size, sha256)
                    output.fd.sync()
                }
            }
            checkCancelled()
            Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            pending.delete()
        }
    }

    /** The output is closed after writing; callers must discard it if an exception occurs. */
    fun exportGzip(
        target: OutputStream,
        model: InputStream,
        checkCancelled: () -> Unit,
        size: Long,
        sha256: String,
    ) {
        GZIPOutputStream(target, 128 * 1024).use { compressed ->
            copyVerified(model, compressed, checkCancelled, size, sha256)
            checkCancelled()
        }
    }

    private fun copyVerified(
        input: InputStream,
        output: OutputStream,
        checkCancelled: () -> Unit,
        size: Long,
        sha256: String,
    ) {
        require(size >= 0)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        var total = 0L
        while (true) {
            checkCancelled()
            val count = input.read(buffer, 0, minOf(buffer.size.toLong(), size - total + 1).toInt())
            if (count < 0) break
            if (count == 0 || count > size - total) throw IOException("Unexpected model size")
            digest.update(buffer, 0, count)
            output.write(buffer, 0, count)
            total += count
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (total != size || actual != sha256) throw IOException("Unexpected model checksum")
    }
}
