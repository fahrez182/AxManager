package frb.axeron.manager.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** A single chat request to a user-configured OpenAI-compatible endpoint. */
public final class ChatClient {
    private static final int MAX_REPLY_BYTES = 1024 * 1024;
    public static final int MAX_HISTORY_MESSAGES = 12;
    public static final int MAX_HISTORY_CHARS = 48000;
    private ChatClient() {}

    /** A prior user or assistant message. */
    public static final class Turn {
        private final String role;
        private final String content;

        public Turn(String role, String content) {
            if (!("user".equals(role) || "assistant".equals(role)) || content == null) {
                throw new IllegalArgumentException("Invalid conversation message");
            }
            this.role = role;
            this.content = content;
        }
        public String getContent() { return content; }
        public String getRole() { return role; }
    }

    public static String ask(String endpoint, boolean offline, String model, String token,
                             String instructions, String question) throws IOException {
        return ask(endpoint, offline, model, token, instructions, question, Collections.emptyList());
    }

    static URI validateEndpoint(String endpoint, boolean offline) throws IOException {
        URI uri;
        try {
            uri = URI.create(endpoint.trim());
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid endpoint URL");
        }
        String host = uri.getHost();
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host)
                || "[::1]".equals(host) || "::1".equals(host);
        if (host == null || uri.getUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || uri.getPath() == null || uri.getPath().isEmpty()) {
            throw new IOException("Use a complete endpoint URL without credentials or query parameters");
        }
        if (offline ? !(loopback && ("http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme())))
                : !"https".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException(offline ? "Offline mode requires a local endpoint"
                    : "Online mode requires HTTPS");
        }
        return uri;
    }

    /** Fetches the provider catalog without sending a prompt or conversation. */
    public static List<String> listModels(String endpoint, boolean offline, String token) throws IOException {
        URI uri = validateEndpoint(endpoint, offline);
        String suffix = "/chat/completions";
        if (!uri.getRawPath().endsWith(suffix)) {
            throw new IOException("Model discovery needs a URL ending in /chat/completions");
        }
        String address = uri.toString();
        URI catalog = URI.create(address.substring(0, address.length() - suffix.length()) + "/models");
        String json = request(catalog, token, null);
        Set<String> models = new LinkedHashSet<>();
        try {
            JsonArray data = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("data");
            for (JsonElement item : data) {
                if (!item.isJsonObject()) continue;
                JsonElement id = item.getAsJsonObject().get("id");
                if (id == null || !id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()) continue;
                String name = id.getAsString();
                if (!name.trim().isEmpty() && name.length() <= 200 && name.equals(name.trim())) {
                    models.add(name);
                    if (models.size() >= 250) break;
                }
            }
        } catch (RuntimeException ex) {
            throw new IOException("Provider did not return a supported model list");
        }
        if (models.isEmpty()) throw new IOException("Provider did not return any models");
        return new ArrayList<>(models);
    }

    public static String ask(String endpoint, boolean offline, String model, String token,
                             String instructions, String question, List<Turn> history) throws IOException {
        return ask(endpoint, offline, model, token, instructions, question, history, null);
    }

    public static String ask(String endpoint, boolean offline, String model, String token,
                             String instructions, String question, List<Turn> history, ChatImage image) throws IOException {
        URI uri = validateEndpoint(endpoint, offline);
        if (model.trim().isEmpty() || question.trim().isEmpty()) {
            throw new IOException("Model and question are required");
        }
        JsonObject request = new JsonObject();
        request.addProperty("model", model.trim());
        JsonArray messages = new JsonArray();
        if (!instructions.trim().isEmpty()) messages.add(message("system", instructions));
        if (history == null || history.size() > MAX_HISTORY_MESSAGES) {
            throw new IOException("Conversation history is too large");
        }
        int historyChars = 0;
        for (Turn turn : history) {
            if (turn == null || turn.content.length() > MAX_HISTORY_CHARS - historyChars) {
                throw new IOException("Conversation history is too large");
            }
            historyChars += turn.content.length();
            messages.add(message(turn.role, turn.content));
        }
        JsonObject user = message("user", question);
        if (image != null) {
            JsonObject text = new JsonObject();
            text.addProperty("type", "text");
            text.addProperty("text", question);
            JsonObject url = new JsonObject();
            url.addProperty("url", image.dataUrl());
            JsonObject attachment = new JsonObject();
            attachment.addProperty("type", "image_url");
            attachment.add("image_url", url);
            JsonArray parts = new JsonArray();
            parts.add(text);
            parts.add(attachment);
            user.add("content", parts);
        }
        messages.add(user);
        request.add("messages", messages);
        String json = request(uri, token, request.toString().getBytes(StandardCharsets.UTF_8));
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonArray choices = root.getAsJsonArray("choices");
            JsonElement content = choices.get(0).getAsJsonObject().getAsJsonObject("message").get("content");
            if (content == null || !content.isJsonPrimitive() || !content.getAsJsonPrimitive().isString())
                throw new IllegalStateException();
            return content.getAsString();
        } catch (RuntimeException ex) {
            throw new IOException("Model server returned an unsupported response");
        }
    }

    private static String request(URI uri, String token, byte[] body) throws IOException {
        if (token.indexOf('\n') >= 0 || token.indexOf('\r') >= 0) {
            throw new IOException("Invalid API key");
        }
        HttpURLConnection connection = (HttpURLConnection) new URL(uri.toString()).openConnection();
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(body == null ? 20000 : 120000);
            connection.setRequestMethod(body == null ? "GET" : "POST");
            connection.setRequestProperty("Accept", "application/json");
            if (!token.isEmpty()) connection.setRequestProperty("Authorization", "Bearer " + token);
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(body.length);
                try (java.io.OutputStream out = connection.getOutputStream()) { out.write(body); }
            }
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw new IOException("Model server returned HTTP " + status);
            try (InputStream in = connection.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    if (out.size() + count > MAX_REPLY_BYTES) throw new IOException("Model response is too large");
                    out.write(buffer, 0, count);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }
}
