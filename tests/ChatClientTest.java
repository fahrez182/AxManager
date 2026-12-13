import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import frb.axeron.manager.ai.ChatClient;
import frb.axeron.manager.ai.ChatTextFile;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.FileInputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

public class ChatClientTest {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void rejected(String endpoint, boolean offline, String model, String key,
                                 String instructions, String question, String expected) throws Exception {
        try {
            ChatClient.ask(endpoint, offline, model, key, instructions, question);
            throw new AssertionError("Expected failure: " + expected);
        } catch (IOException ex) {
            require(ex.getMessage().contains(expected), "Unexpected error: " + ex.getMessage());
        }
    }
    public static void main(String[] args) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat", exchange -> {
            requests.incrementAndGet();
            try {
                require(exchange.getRequestMethod().equals("POST"), "Wrong HTTP method");
                JsonObject input = JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                require(input.get("model").getAsString().equals("test-model"), "Wrong model");
                require(input.getAsJsonArray("messages").get(0).getAsJsonObject().get("content").getAsString().equals("فارسی جواب بده"), "Memory missing");
                require(input.getAsJsonArray("messages").get(1).getAsJsonObject().get("content").getAsString().equals("سلام"), "Question missing");
                require(exchange.getRequestHeaders().getFirst("Authorization") == null, "Unexpected token");
                byte[] response = "{\"choices\":[{\"message\":{\"content\":\"درود\"}}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().set("Location", "/chat");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/v1/models", exchange -> {
            try {
                require(exchange.getRequestMethod().equals("GET"), "Catalog method is not GET");
                require(exchange.getRequestBody().readAllBytes().length == 0, "Catalog request sent a body");
                require(exchange.getRequestHeaders().getFirst("Authorization") == null, "Local request sent an API key");
                byte[] response = "{\"data\":[{\"id\":\"qwen\"},{\"id\":\"qwen\"},{\"id\":1},{\"id\":\"gemma\"}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        server.createContext("/broken/models", exchange -> {
            try {
                byte[] response = "{\"data\":{}}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        server.createContext("/redirect/models", exchange -> {
            exchange.getResponseHeaders().set("Location", "/v1/models");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/history", exchange -> {
            try {
                JsonObject input = JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                var messages = input.getAsJsonArray("messages");
                require(messages.size() == 4, "Incorrect history size");
                require(messages.get(0).getAsJsonObject().get("role").getAsString().equals("system"), "Instructions missing");
                require(messages.get(1).getAsJsonObject().get("role").getAsString().equals("user"), "Previous user missing");
                require(messages.get(1).getAsJsonObject().get("content").getAsString().equals("نام من چیست؟"), "Previous question missing");
                require(messages.get(2).getAsJsonObject().get("role").getAsString().equals("assistant"), "Previous answer missing");
                require(messages.get(2).getAsJsonObject().get("content").getAsString().equals("نمی‌دانم"), "Previous answer incorrect");
                require(messages.get(3).getAsJsonObject().get("content").getAsString().equals("چرا؟"), "Current question missing");
                byte[] response = "{\"choices\":[{\"message\":{\"content\":\"چون نگفتید\"}}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        server.createContext("/file", exchange -> {
            try {
                JsonObject input = JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                var messages = input.getAsJsonArray("messages");
                require(messages.size() == 2, "Wrong file history length");
                require(messages.get(0).getAsJsonObject().get("content").getAsString().equals("Earlier"), "Prior turn changed");
                require(messages.get(1).getAsJsonObject().get("content").getAsString()
                        .equals("Summarize\n\n[Selected text file begins]\nسلام\n[Selected text file ends]"), "File message incorrect");
                byte[] response = "{\"choices\":[{\"message\":{\"content\":\"file-ok\"}}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        server.createContext("/invalid", exchange -> {
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.createContext("/large", exchange -> {
            byte[] response = new byte[1024 * 1024 + 1];
            exchange.sendResponseHeaders(200, response.length);
            try { exchange.getResponseBody().write(response); } catch (IOException ignored) {}
            finally { exchange.close(); }
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            require(ChatClient.listModels(base + "/v1/chat/completions", true, "").equals(java.util.List.of("qwen", "gemma")), "Wrong catalog");
            rejectCatalog(base + "/v1/chat/completions", false, "", "HTTPS");
            rejectCatalog(base + "/custom", true, "", "ending in");
            rejectCatalog(base + "/broken/chat/completions", true, "", "supported model list");
            rejectCatalog(base + "/redirect/chat/completions", true, "", "HTTP 302");
            rejectCatalog(base + "/v1/chat/completions", true, "abc\ninjected", "Invalid API key");
            require(ChatClient.ask(base + "/chat", true, "test-model", "", "فارسی جواب بده", "سلام").equals("درود"), "Wrong answer");
            ChatTextFile file = ChatTextFile.read(new ByteArrayInputStream("سلام".getBytes(StandardCharsets.UTF_8)));
            require(ChatClient.ask(base + "/file", true, "test-model", "", "", file.withQuestion("Summarize"),
                    Collections.singletonList(new ChatClient.Turn("user", "Earlier"))).equals("file-ok"), "File transfer failed");
            var history = Arrays.asList(new ChatClient.Turn("user", "نام من چیست؟"), new ChatClient.Turn("assistant", "نمی‌دانم"));
            require(ChatClient.ask(base + "/history", true, "test-model", "", "فارسی جواب بده", "چرا؟", history).equals("چون نگفتید"), "Conversation response incorrect");
            try {
                ChatClient.ask(base + "/history", true, "test-model", "", "", "hello", Collections.nCopies(13, new ChatClient.Turn("user", "x")));
                throw new AssertionError("Oversized history accepted");
            } catch (IOException ex) { require(ex.getMessage().contains("history"), "Wrong history error"); }
            try {
                ChatClient.ask(base + "/history", true, "test-model", "", "", "hello", Collections.singletonList(new ChatClient.Turn("user", "x".repeat(48001))));
                throw new AssertionError("Oversized history content accepted");
            } catch (IOException ex) { require(ex.getMessage().contains("history"), "Wrong history content error"); }
            try { new ChatClient.Turn("system", "injected"); throw new AssertionError("Invalid role accepted"); }
            catch (IllegalArgumentException expected) { /* Prior turns cannot add system messages. */ }
            rejected(base + "/chat", false, "test-model", "", "", "hello", "HTTPS");
            rejected("http://example.com/chat", true, "test-model", "", "", "hello", "local endpoint");
            rejected(base + "/chat?secret=1", true, "test-model", "", "", "hello", "query parameters");
            rejected(base + "/chat", true, "", "", "", "hello", "required");
            rejected(base + "/chat", true, "test-model", "abc\ninjected", "", "hello", "API key");
            rejected(base + "/redirect", true, "test-model", "", "", "hello", "HTTP 302");
            rejected(base + "/invalid", true, "test-model", "", "", "hello", "unsupported response");
            rejected(base + "/large", true, "test-model", "", "", "hello", "too large");
            require(requests.get() == 1, "Unexpected request or redirect");
            System.out.println("ChatClient tests passed");
        } finally { server.stop(0); }

        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (FileInputStream in = new FileInputStream(args[0])) { keys.load(in, "changeit".toCharArray()); }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keys, "changeit".toCharArray());
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(keys);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        HttpsURLConnection.setDefaultSSLSocketFactory(tls.getSocketFactory());
        HttpsServer online = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        online.setHttpsConfigurator(new HttpsConfigurator(tls));
        online.createContext("/v1beta/openai/models", exchange -> {
            try {
                require(exchange.getRequestMethod().equals("GET"), "Wrong HTTPS catalog method");
                require("Bearer test-token".equals(exchange.getRequestHeaders().getFirst("Authorization")), "Missing catalog API key");
                require(exchange.getRequestBody().readAllBytes().length == 0, "HTTPS catalog sent a body");
                byte[] response = "{\"data\":[{\"id\":\"gemini-test\"}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        online.createContext("/chat", exchange -> {
            try {
                require("Bearer test-token".equals(exchange.getRequestHeaders().getFirst("Authorization")), "Missing API key");
                byte[] response = "{\"choices\":[{\"message\":{\"content\":\"online\"}}]}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            } finally { exchange.close(); }
        });
        online.start();
        try {
            String address = "https://127.0.0.1:" + online.getAddress().getPort() + "/chat";
            require(ChatClient.ask(address, false, "test-model", "test-token", "", "hello").equals("online"), "Online request failed");
            String catalogAddress = "https://127.0.0.1:" + online.getAddress().getPort() + "/v1beta/openai/chat/completions";
            require(ChatClient.listModels(catalogAddress, false, "test-token").equals(java.util.List.of("gemini-test")), "HTTPS catalog failed");
            System.out.println("Online HTTPS test passed");
        } finally { online.stop(0); }
    }

    private static void rejectCatalog(String endpoint, boolean offline, String key, String expected) throws IOException {
        try {
            ChatClient.listModels(endpoint, offline, key);
            throw new AssertionError("Catalog accepted invalid connection");
        } catch (IOException ex) {
            require(ex.getMessage().contains(expected), "Unexpected catalog error: " + ex.getMessage());
        }
    }
}
