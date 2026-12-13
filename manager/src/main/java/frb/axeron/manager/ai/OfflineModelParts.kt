package frb.axeron.manager.ai

import java.io.IOException
import java.io.InputStream

/** A gzip stream split into numbered files; each file is opened only when needed. */
internal object OfflineModelParts {
    fun <T> open(parts: List<Pair<String, T>>, opener: (T) -> InputStream): InputStream {
        if (parts.size !in 2..1000) throw IOException("Select all model parts")
        val pattern = Regex("^(.+\\.gz\\.part)([0-9]{3})$")
        val numbered = parts.map { (name, value) ->
            val match = pattern.matchEntire(name) ?: throw IOException("Invalid part name")
            Triple(match.groupValues[1], match.groupValues[2].toInt(), value)
        }.sortedBy { it.second }
        if (numbered.map { it.first }.distinct().size != 1 ||
            numbered.indices.any { numbered[it].second != it }) {
            throw IOException("Missing, duplicate, or mixed model parts")
        }
        return object : InputStream() {
            private var index = 0
            private var current: InputStream? = null
            private var closed = false

            override fun read(): Int {
                val byte = ByteArray(1)
                return if (read(byte, 0, 1) == -1) -1 else byte[0].toInt() and 0xff
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (closed) throw IOException("Stream closed")
                if (offset < 0 || length < 0 || offset > buffer.size - length) throw IndexOutOfBoundsException()
                if (length == 0) return 0
                while (true) {
                    if (current == null) {
                        if (index == numbered.size) return -1
                        current = opener(numbered[index++].third)
                    }
                    val count = current!!.read(buffer, offset, length)
                    if (count >= 0) return count
                    current!!.close()
                    current = null
                }
            }

            override fun close() {
                closed = true
                current?.close()
                current = null
            }
        }
    }
}
