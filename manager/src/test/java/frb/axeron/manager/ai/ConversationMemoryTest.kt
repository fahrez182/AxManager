package frb.axeron.manager.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.KeyGenerator
import javax.crypto.spec.SecretKeySpec

class ConversationMemoryTest {
    private val scopeKey = SecretKeySpec(ByteArray(32) { it.toByte() }, "HmacSHA256")
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val profile = ConversationMemory.Profile(false, "https://example.test/v1/chat/completions", "model", "secret")

    @Test fun encryptedHistoryRoundTripsAndRequiresCorrectScope() {
        val scope = ConversationMemory.scopeId(scopeKey, profile)
        val turns = listOf(ChatClient.Turn("user", "سلام"), ChatClient.Turn("assistant", "درود"))
        val bytes = ConversationMemory.encrypt(aes, scope, turns)
        assertFalse(bytes.toString(Charsets.UTF_8).contains("سلام"))
        val restored = ConversationMemory.decrypt(aes, scope, bytes)
        assertEquals(listOf("user", "assistant"), restored.map { it.role })
        assertEquals(listOf("سلام", "درود"), restored.map { it.content })
        assertThrows(Exception::class.java) { ConversationMemory.decrypt(aes, "another", bytes) }
        val corrupted = bytes.clone().apply { this[lastIndex] = (last().toInt() xor 1).toByte() }
        assertThrows(Exception::class.java) { ConversationMemory.decrypt(aes, scope, corrupted) }
    }

    @Test fun profilesSeparateAccountsModelsAndModes() {
        val scope = ConversationMemory.scopeId(scopeKey, profile)
        assertEquals(scope, ConversationMemory.scopeId(scopeKey, profile))
        assertNotEquals(scope, ConversationMemory.scopeId(scopeKey, profile.copy(token = "different")))
        assertNotEquals(scope, ConversationMemory.scopeId(scopeKey, profile.copy(model = "other")))
        assertNotEquals(scope, ConversationMemory.scopeId(scopeKey, profile.copy(offline = true)))
        assertFalse(scope.contains("secret"))
    }

    @Test fun rejectsUnpairedAndOversizedMessages() {
        val scope = ConversationMemory.scopeId(scopeKey, profile)
        assertThrows(IllegalArgumentException::class.java) {
            ConversationMemory.encrypt(aes, scope, listOf(ChatClient.Turn("assistant", "wrong")))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ConversationMemory.encrypt(aes, scope, listOf(ChatClient.Turn("user", "x".repeat(48001)), ChatClient.Turn("assistant", "ok")))
        }
        val empty = ConversationMemory.decrypt(aes, scope, ConversationMemory.encrypt(aes, scope, emptyList()))
        assertEquals(emptyList<ChatClient.Turn>(), empty)
    }
}
