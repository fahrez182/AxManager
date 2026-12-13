package frb.axeron.manager.codm

import org.junit.Assert.assertTrue
import org.junit.Test

class CodmDiagnosticPromptTest {
    @Test fun includesMeasuredDataAndDoesNotPresentRefreshRateAsFps() {
        val prompt = CodmDiagnosticPrompt.format(CodmSnapshot(3, 67, 385, true))
        assertTrue(prompt.contains("فشار گرمایی شدید"))
        assertTrue(prompt.contains("67٪"))
        assertTrue(prompt.contains("38.5 درجه"))
        assertTrue(prompt.contains("در حال شارژ: بله"))
        assertTrue(prompt.contains("FPS بازی: اندازه‌گیری نشده"))
    }

    @Test fun marksInvalidAndUnavailableSensorsAsUnknown() {
        val prompt = CodmDiagnosticPrompt.format(CodmSnapshot(-1, 101, 1001, null))
        assertTrue(prompt.contains("فشار گرمایی سیستم: نامشخص"))
        assertTrue(prompt.contains("باتری: نامشخص"))
        assertTrue(prompt.contains("دمای باتری: نامشخص"))
        assertTrue(prompt.contains("در حال شارژ: نامشخص"))
    }
}
