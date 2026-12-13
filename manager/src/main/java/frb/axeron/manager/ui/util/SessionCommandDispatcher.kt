package frb.axeron.manager.ui.util

/** Prevent UI actions from becoming stdin to a still-running command. */
internal class SessionCommandDispatcher(private val submit: (String) -> Unit) {
    private var active = false

    @Synchronized fun start(command: String): Boolean {
        if (active) return false
        active = true
        try {
            submit(command)
        } catch (error: Exception) {
            active = false
            throw error
        }
        return true
    }

    @Synchronized fun input(text: String): Boolean {
        if (!active) return false
        submit(text)
        return true
    }

    @Synchronized fun complete() { active = false }
}
