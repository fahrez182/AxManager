package frb.axeron.manager.ui.util

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

internal data class EditorDraft(val language: String, val code: String) {
    init {
        require(language in LANGUAGES && code.length <= MAX_CHARS)
    }

    fun encode(): ByteArray = JsonObject().apply {
        addProperty("language", language)
        addProperty("code", code)
    }.toString().toByteArray(Charsets.UTF_8)

    companion object {
        const val MAX_CHARS = 24_000
        val LANGUAGES = listOf("sh", "py", "html", "c", "cpp", "java")
        val DEFAULT = EditorDraft("sh", "echo hello from sim\nid\ngetprop ro.product.model")

        fun read(input: InputStream): EditorDraft {
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count == 0 || bytes.size() + count > MAX_CHARS * 6 + 128)
                    throw IOException("Draft is too large")
                bytes.write(buffer, 0, count)
            }
            val json = JsonParser.parseString(bytes.toString("UTF-8")).asJsonObject
            val language = json.getAsJsonPrimitive("language")
            val code = json.getAsJsonPrimitive("code")
            require(language?.isString == true && code?.isString == true)
            return EditorDraft(language.asString, code.asString)
        }
    }
}
