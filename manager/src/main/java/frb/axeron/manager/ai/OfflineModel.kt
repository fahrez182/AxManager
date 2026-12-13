package frb.axeron.manager.ai

import java.io.File

internal enum class OfflineModel(
    val title: String,
    private val storedName: String,
    val bytes: Long,
    val sha256: String,
    val download: String,
    private val minMemoryMiB: Int,
) {
    LIGHT(
        "Qwen2.5-0.5B · ۴۹۱ مگابایت",
        "qwen2.5-0.5b-q4-k-m-v1.gguf",
        491400032L,
        "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db",
        "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/9217f5db79a29953eb74d5343926648285ec7e67/qwen2.5-0.5b-instruct-q4_k_m.gguf",
        768,
    ),
    BALANCED(
        "Qwen2.5-1.5B · ۱٫۱۲ گیگابایت",
        "qwen2.5-1.5b-q4-k-m-v1.gguf",
        1117320736L,
        "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
        "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/91cad51170dc346986eccefdc2dd33a9da36ead9/qwen2.5-1.5b-instruct-q4_k_m.gguf",
        1792,
    ),
    ADVANCED(
        "Qwen3-4B · ۲٫۵۰ گیگابایت",
        "qwen3-4b-q4-k-m-v1.gguf",
        2497280256L,
        "7485fe6f11af29433bc51cab58009521f205840f5b4ae3a32fa7f92e8534fdf5",
        "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/bc640142c66e1fdd12af0bd68f40445458f3869b/Qwen3-4B-Q4_K_M.gguf",
        3584,
    );

    fun fileIn(directory: File) = File(directory, storedName)
    fun isInstalledIn(directory: File): Boolean = fileIn(directory).let { it.isFile && it.length() == bytes }

    fun canRunWith(availableBytes: Long, lowMemory: Boolean): Boolean =
        !lowMemory && availableBytes >= minMemoryMiB * 1024L * 1024

    // Keep Qwen3 in short-answer mode within the engine's context and token budget.
    fun formatQuestion(question: String): String = if (this == ADVANCED) "$question\n/no_think" else question
    fun formatAnswer(answer: String): String =
        if (this == ADVANCED) answer.replaceFirst(emptyThinking, "").trimStart() else answer

    companion object {
        private val emptyThinking = Regex("^\\s*<think>\\s*</think>")

        fun preferredIn(directory: File): OfflineModel =
            entries.lastOrNull { it.isInstalledIn(directory) } ?: LIGHT
    }
}
