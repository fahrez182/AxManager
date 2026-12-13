package frb.axeron.manager.ui.util

/** Encode a value as one literal POSIX shell argument. */
internal fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

internal data class EditorCommand(val command: String, val path: String)

/** Save before running so a failed save cannot execute stale editor content. */
internal fun editorCommand(root: String, language: String, encoded: String): EditorCommand {
    val ext = mapOf("sh" to "main.sh", "py" to "main.py", "html" to "index.html", "c" to "main.c", "cpp" to "main.cpp", "java" to "Main.java")[language] ?: "main.txt"
    val path = "$root/$ext"
    val save = "mkdir -p ${shellQuote(root)} && printf '%s' ${shellQuote(encoded)} | base64 -d > ${shellQuote(path)} && chmod 644 ${shellQuote(path)}"
    val action = when (language) {
        "sh" -> "sh ${shellQuote(path)}"
        "py" -> "python3 ${shellQuote(path)}"
        "html" -> "printf '%s\\n' ${shellQuote("HTML saved: $path")}"
        "c", "cpp" -> "which clang tcc gcc busybox"
        "java" -> "printf '%s\\n' ${shellQuote("Java file saved: $path")}"
        else -> "sh ${shellQuote(path)}"
    }
    return EditorCommand("$save && $action", path)
}
