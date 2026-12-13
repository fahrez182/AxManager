package frb.axeron.manager.ai

import com.google.gson.JsonObject
import com.google.gson.JsonParser

internal data class AssistantConnection(val endpoint: String, val model: String)

/** Connection settings contain neither API keys nor conversation content. */
internal data class AssistantConnections(
    val offline: Boolean = true,
    val local: AssistantConnection? = null,
    val online: AssistantConnection? = null,
) {
    fun withConnection(offline: Boolean, endpoint: String, model: String): AssistantConnections {
        val connection = checkedConnection(offline, endpoint, model)
        return if (offline) copy(offline = true, local = connection)
        else copy(offline = false, online = connection)
    }

    fun encode(): String = JsonObject().apply {
        addProperty("offline", offline)
        local?.let { add("local", it.toJson()) }
        online?.let { add("online", it.toJson()) }
    }.toString()

    companion object {
        const val DEFAULT_LOCAL_ENDPOINT = "http://127.0.0.1:8080/v1/chat/completions"
        const val COLIBRI_LOCAL_ENDPOINT = "http://127.0.0.1:8000/v1/chat/completions"
        const val MAX_ENDPOINT_LENGTH = 2048
        const val MAX_MODEL_LENGTH = 200

        fun decode(text: String): AssistantConnections {
            val json = JsonParser.parseString(text).asJsonObject
            val local = json.connection("local", true)
            val online = json.connection("online", false)
            val offline = json.get("offline")?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
            }?.asBoolean ?: true
            return AssistantConnections(offline = offline || online == null, local = local, online = online)
        }

        private fun JsonObject.connection(name: String, offline: Boolean): AssistantConnection? =
            runCatching {
                val value = getAsJsonObject(name) ?: return@runCatching null
                checkedConnection(offline, value.string("endpoint"), value.string("model"))
            }.getOrNull()

        private fun JsonObject.string(name: String): String {
            val value = getAsJsonPrimitive(name)
            require(value != null && value.isString)
            return value.asString
        }

        private fun checkedConnection(offline: Boolean, endpoint: String, model: String): AssistantConnection {
            val url = endpoint.trim()
            val modelName = model.trim()
            require(url.length in 1..MAX_ENDPOINT_LENGTH && modelName.length in 1..MAX_MODEL_LENGTH)
            return AssistantConnection(ChatClient.validateEndpoint(url, offline).toString(), modelName)
        }

        private fun AssistantConnection.toJson(): JsonObject = JsonObject().apply {
            addProperty("endpoint", endpoint)
            addProperty("model", model)
        }
    }
}
