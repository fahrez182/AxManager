package frb.axeron.manager.ai;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class ChatTextFileTest {
    @Test public void readsPersianAndPreservesFileContent() throws Exception {
        String content = "سلام\nfun main() {}\n";
        byte[] bytes = ("\uFEFF" + content).getBytes(StandardCharsets.UTF_8);
        ChatTextFile file = ChatTextFile.read(new ByteArrayInputStream(bytes));
        assertEquals("Summarize\n\n[Selected text file begins]\n" + content +
                "\n[Selected text file ends]", file.withQuestion("Summarize"));
    }

    @Test public void rejectsBinaryInvalidUtf8AndOversize() throws Exception {
        assertThrows(IOException.class, () -> ChatTextFile.read(new ByteArrayInputStream(new byte[] {0x41, 0})));
        assertThrows(IOException.class, () -> ChatTextFile.read(new ByteArrayInputStream(new byte[] {(byte)0xc3, 0x28})));
        assertThrows(IOException.class, () -> ChatTextFile.read(new ByteArrayInputStream(new byte[0])));
        assertThrows(IOException.class, () -> ChatTextFile.read(new ByteArrayInputStream("a".repeat(24001).getBytes(StandardCharsets.UTF_8))));
        byte[] tooMany = new byte[ChatTextFile.MAX_BYTES + 30];
        java.util.Arrays.fill(tooMany, (byte)'a');
        ByteArrayInputStream input = new ByteArrayInputStream(tooMany);
        assertThrows(IOException.class, () -> ChatTextFile.read(input));
        assertEquals(29, input.available());
    }

    @Test public void acceptsExactCharacterLimit() throws Exception {
        String content = "a".repeat(ChatTextFile.MAX_CHARS);
        ChatTextFile file = ChatTextFile.read(new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
        assertTrue(file.withQuestion("q").contains(content));
    }
}
