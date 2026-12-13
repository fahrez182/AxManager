package frb.axeron.manager.codm

/** System thermal status. -1 means the library or Android thermal API is unavailable. */
object CodmThermal {
    private val available = try {
        System.loadLibrary("codm_assist")
        true
    } catch (_: LinkageError) {
        false
    } catch (_: SecurityException) {
        false
    }

    private external fun nativeStatus(): Int

    fun readStatus(): Int = if (!available) -1 else try {
        nativeStatus()
    } catch (_: LinkageError) {
        -1
    }
}
