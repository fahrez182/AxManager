package frb.axeron.manager.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AssistantConnectionsTest {
    @Test
    fun persistsColibriLoopbackPresetWithoutRelaxingOnlineTransport() {
        val endpoint = AssistantConnections.COLIBRI_LOCAL_ENDPOINT
        val stored = AssistantConnections().withConnection(true, endpoint, "qwen3-0.6b-instruct-colibri")
        assertEquals(stored, AssistantConnections.decode(stored.encode()))
        assertThrows(IOException::class.java) {
            AssistantConnections().withConnection(false, endpoint, "model")
        }
    }

    @Test
    fun restoresEachModelWithItsOwnEndpoint() {
        val original = AssistantConnections()
            .withConnection(true, " http://127.0.0.1:8080/v1/chat/completions ", "local")
            .withConnection(false, "https://example.com/v1/chat/completions", " remote ")

        val loaded = AssistantConnections.decode(original.encode())
        assertEquals(original, loaded)
        assertFalse(loaded.offline)
        assertEquals("remote", loaded.online?.model)
        assertEquals(AssistantConnections.DEFAULT_LOCAL_ENDPOINT, loaded.local?.endpoint)
    }

    @Test
    fun rejectsConnectionAddressesWithCredentialsOrWrongTransport() {
        for (url in listOf(
            "https://user:password@example.com/v1/chat",
            "https://example.com/v1/chat?token=secret",
            "http://example.com/v1/chat",
        )) {
            assertThrows(IOException::class.java) {
                AssistantConnections().withConnection(false, url, "model")
            }
        }
        assertThrows(IOException::class.java) {
            AssistantConnections().withConnection(true, "https://example.com/v1/chat", "model")
        }
    }

    @Test
    fun corruptOnlineEntryRetainsLocalProfileAndDropsExtraFields() {
        val loaded = AssistantConnections.decode(
            """{"offline":false,
                "local":{"endpoint":"http://localhost:9000/chat","model":"local","token":"ignored"},
                "online":{"endpoint":"http://example.com/chat","model":"remote"},
                "history":["ignored"]}"""
        )

        assertTrue(loaded.offline)
        assertEquals("local", loaded.local?.model)
        assertNull(loaded.online)
        assertFalse(loaded.encode().contains("ignored"))
        assertEquals(AssistantConnections(), AssistantConnections.decode(AssistantConnections().encode()))
    }
}
