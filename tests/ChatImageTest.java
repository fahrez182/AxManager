package frb.axeron.manager.ai;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.Test;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import static org.junit.Assert.*;

public class ChatImageTest {
    @Test public void imageTransportMatrix() throws Exception {
        HttpServer fixture = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<byte[]> expected = new AtomicReference<>();
        AtomicReference<String> mime = new AtomicReference<>();
        AtomicReference<Throwable> fixtureFailure = new AtomicReference<>();
        AtomicInteger requests = new AtomicInteger();
        String prompt = "تصویر را توضیح بده.";
        List<ChatClient.Turn> earlier = List.of(new ChatClient.Turn("user", "پرسش قبلی"));
        byte[] reply = "{\"choices\":[{\"message\":{\"content\":\"fixture reply\"}}]}"
                .getBytes(StandardCharsets.UTF_8);

        fixture.createContext("/chat", exchange -> {
            requests.incrementAndGet();
            int status = 200;
            try {
                assertEquals("POST", exchange.getRequestMethod());
                JsonArray messages = JsonParser.parseString(new String(exchange.getRequestBody().readAllBytes(),
                        StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("messages");
                assertEquals(3, messages.size());
                assertEquals("context", messages.get(0).getAsJsonObject().get("content").getAsString());
                assertEquals("پرسش قبلی", messages.get(1).getAsJsonObject().get("content").getAsString());
                var current = messages.get(2).getAsJsonObject();
                assertEquals("user", current.get("role").getAsString());
                JsonArray parts = current.getAsJsonArray("content");
                assertEquals(2, parts.size());
                assertEquals("text", parts.get(0).getAsJsonObject().get("type").getAsString());
                assertEquals(prompt, parts.get(0).getAsJsonObject().get("text").getAsString());
                var imagePart = parts.get(1).getAsJsonObject();
                assertEquals("image_url", imagePart.get("type").getAsString());
                String url = imagePart.getAsJsonObject("image_url").get("url").getAsString();
                String prefix = "data:" + mime.get() + ";base64,";
                assertTrue(url.startsWith(prefix));
                assertArrayEquals(expected.get(), Base64.getDecoder().decode(url.substring(prefix.length())));
            } catch (AssertionError | RuntimeException e) {
                fixtureFailure.set(e);
                status = 400;
            }
            try {
                exchange.getResponseHeaders().set("Connection", "close");
                exchange.sendResponseHeaders(status, reply.length);
                exchange.getResponseBody().write(reply);
            } finally { exchange.close(); }
        });
        fixture.start();
        int accepted = 0, rejected = 0;
        try {
            String endpoint = "http://127.0.0.1:" + fixture.getAddress().getPort() + "/chat";
            int[][] dimensions = {{1, 1}, {13, 27}, {24, 9}, {32, 32}, {257, 129}};
            for (String format : List.of("jpeg", "png")) {
                mime.set("image/" + format);
                for (int[] size : dimensions) {
                    for (int pattern = 0; pattern < 5; pattern++) {
                        byte[] photo = photo(format, size[0], size[1], pattern);
                        expected.set(photo);
                        for (int chunk : new int[]{1, 2, 7, 13, 8192}) {
                            String scenario = format + " " + Arrays.toString(size) + " pattern " + pattern + " chunk " + chunk;
                            try {
                                ChatImage image = ChatImage.read(oneChunkAtATime(photo, chunk));
                                assertEquals("fixture reply",
                                        ChatClient.ask(endpoint, true, "fixture", "", "context", prompt, earlier, image));
                            } catch (IOException e) {
                                throw new AssertionError(scenario, fixtureFailure.get() == null ? e : fixtureFailure.get());
                            }
                            accepted++;
                            byte[] invalid = switch (pattern) {
                                case 0 -> new byte[0];
                                case 1 -> Arrays.copyOf(photo, 2);
                                case 2 -> Arrays.copyOf(photo, 7);
                                case 3 -> changeByte(photo, format.equals("png") ? 7 : 2);
                                default -> changeByte(photo, 0);
                            };
                            assertThrows(scenario, IOException.class, () -> ChatImage.read(oneChunkAtATime(invalid, chunk)));
                            rejected++;
                        }
                    }
                }
            }
            assertEquals(250, accepted);
            assertEquals(250, rejected);
            assertEquals(accepted, requests.get());
        } finally { fixture.stop(0); }
    }

    @Test public void maxSizeAcceptedButOneExtraByteRejected() throws Exception {
        byte[] image = Arrays.copyOf(photo("png", 1, 1, 0), ChatImage.MAX_BYTES + 1);
        assertNotNull(ChatImage.read(new ByteArrayInputStream(image, 0, ChatImage.MAX_BYTES)));
        ByteArrayInputStream oversized = new ByteArrayInputStream(Arrays.copyOf(image, image.length + 32));
        IOException failure = assertThrows(IOException.class, () -> ChatImage.read(oversized));
        assertEquals("Image exceeds 4 MiB", failure.getMessage());
        assertEquals(32, oversized.available());
    }

    private static InputStream oneChunkAtATime(byte[] bytes, int chunk) {
        return new ByteArrayInputStream(bytes) {
            @Override public synchronized int read(byte[] target, int offset, int length) {
                return super.read(target, offset, Math.min(length, chunk));
            }
        };
    }

    private static byte[] changeByte(byte[] source, int index) {
        byte[] result = source.clone();
        result[index] ^= 1;
        return result;
    }

    private static byte[] photo(String format, int width, int height, int pattern) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(81003);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, switch (pattern) {
                    case 0 -> 0x1020ff;
                    case 1 -> (x + y) % 2 == 0 ? 0xffffff : 0;
                    case 2 -> (x * 131 + y * 53) & 0xffffff;
                    case 3 -> random.nextInt(0x1000000);
                    default -> x < width / 2 ? 0xff00ff : 0x00ffff;
                });
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, format, out));
        return out.toByteArray();
    }
}
