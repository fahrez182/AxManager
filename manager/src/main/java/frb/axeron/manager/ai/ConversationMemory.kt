package frb.axeron.manager.ai

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypted, bounded recent conversation, isolated by endpoint, model and account key. */
internal object ConversationMemory {
    private const val MAX_BYTES = 512 * 1024
    private const val AES_ALIAS = "assistant_history_aes_v1"
    private const val HMAC_ALIAS = "assistant_history_scope_v1"

    data class Profile(val offline: Boolean, val endpoint: String, val model: String, val token: String)

    // Length prefixes avoid ambiguous combinations; the account key never appears in the file name.
    fun scopeId(key: SecretKey, profile: Profile): String {
        val fields = ByteArrayOutputStream().also { out ->
            DataOutputStream(out).use { data ->
                listOf(if (profile.offline) "local" else "online", profile.endpoint.trim(),
                    profile.model.trim(), if (profile.offline) "" else profile.token.trim()).forEach {
                    val bytes = it.toByteArray(Charsets.UTF_8)
                    data.writeInt(bytes.size)
                    data.write(bytes)
                }
            }
        }.toByteArray()
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        return mac.doFinal(fields).joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun encrypt(key: SecretKey, scope: String, turns: List<ChatClient.Turn>): ByteArray {
        require(turns.size <= ChatClient.MAX_HISTORY_MESSAGES)
        require(turns.sumOf { it.content.length } <= ChatClient.MAX_HISTORY_CHARS)
        require(turns.size % 2 == 0 && turns.indices.all {
            turns[it].role == if (it % 2 == 0) "user" else "assistant"
        })
        val json = JsonArray().apply {
            turns.forEach { add(com.google.gson.JsonObject().apply {
                addProperty("role", it.role)
                addProperty("content", it.content)
            }) }
        }.toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(scope.toByteArray(Charsets.UTF_8))
        val encrypted = cipher.doFinal(json)
        require(cipher.iv.size == 12)
        return byteArrayOf(1) + cipher.iv + encrypted
    }

    fun decrypt(key: SecretKey, scope: String, bytes: ByteArray): List<ChatClient.Turn> {
        require(bytes.size in 29..MAX_BYTES && bytes[0] == 1.toByte())
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(1, 13)))
        cipher.updateAAD(scope.toByteArray(Charsets.UTF_8))
        val json = JsonParser.parseString(cipher.doFinal(bytes.copyOfRange(13, bytes.size)).toString(Charsets.UTF_8)).asJsonArray
        require(json.size() <= ChatClient.MAX_HISTORY_MESSAGES && json.size() % 2 == 0)
        val turns = json.mapIndexed { index, value ->
            val item = value.asJsonObject
            val role = item.getAsJsonPrimitive("role")
            val content = item.getAsJsonPrimitive("content")
            require(role != null && role.isString && content != null && content.isString)
            require(role.asString == if (index % 2 == 0) "user" else "assistant")
            ChatClient.Turn(role.asString, content.asString)
        }
        require(turns.sumOf { it.content.length } <= ChatClient.MAX_HISTORY_CHARS)
        return turns
    }

    @Synchronized
    private fun androidKey(alias: String, algorithm: String): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val purposes = if (algorithm == KeyProperties.KEY_ALGORITHM_AES)
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT else KeyProperties.PURPOSE_SIGN
        val builder = KeyGenParameterSpec.Builder(alias, purposes)
        if (algorithm == KeyProperties.KEY_ALGORITHM_AES) {
            builder.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        } else builder.setDigests(KeyProperties.DIGEST_SHA256)
        return KeyGenerator.getInstance(algorithm, "AndroidKeyStore").run {
            init(builder.build())
            generateKey()
        }
    }

    private fun historyFile(directory: File, scope: String): AtomicFile {
        check(directory.isDirectory || directory.mkdirs())
        return AtomicFile(File(directory, "$scope.bin"))
    }

    private fun id(profile: Profile) = scopeId(androidKey(HMAC_ALIAS, KeyProperties.KEY_ALGORITHM_HMAC_SHA256), profile)

    @Synchronized
    fun load(directory: File, profile: Profile): List<ChatClient.Turn> {
        val scope = id(profile)
        val file = historyFile(directory, scope)
        val bytes = try {
            file.openRead().use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(out.size() + count <= MAX_BYTES)
                    out.write(buffer, 0, count)
                }
                out.toByteArray()
            }
        } catch (_: FileNotFoundException) { return emptyList() }
        return decrypt(androidKey(AES_ALIAS, KeyProperties.KEY_ALGORITHM_AES), scope, bytes)
    }

    @Synchronized
    fun save(directory: File, profile: Profile, turns: List<ChatClient.Turn>) {
        val scope = id(profile)
        val bytes = encrypt(androidKey(AES_ALIAS, KeyProperties.KEY_ALGORITHM_AES), scope, turns)
        require(bytes.size <= MAX_BYTES)
        val file = historyFile(directory, scope)
        val stream = file.startWrite()
        try { stream.write(bytes); file.finishWrite(stream) }
        catch (e: Exception) { file.failWrite(stream); throw e }
    }
}
