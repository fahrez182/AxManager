package frb.axeron.manager.ui.util

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorDraftTest {
    @Test fun restoresOriginalSourceAndLanguage() {
        val draft = EditorDraft("py", "print('سلام 🌍')\n# quote: \" and \\")
        assertEquals(draft, EditorDraft.read(draft.encode().inputStream()))
    }

    @Test fun rejectsInvalidOrOversizedDrafts() {
        val noLanguage = """{"language":"invalid","code":"text"}"""
        assertThrows(IllegalArgumentException::class.java) { EditorDraft.read(noLanguage.byteInputStream()) }
        assertThrows(IOException::class.java) {
            EditorDraft.read(ByteArray(EditorDraft.MAX_CHARS * 6 + 129).inputStream())
        }
    }
}
