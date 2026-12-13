package frb.axeron.manager.ai;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** A user-selected UTF-8 text attachment, bounded before it is read into memory. */
public final class ChatTextFile {
    public static final int MAX_BYTES = 128 * 1024;
    public static final int MAX_CHARS = 24000;
    private final String content;

    private ChatTextFile(String content) { this.content = content; }

    public static ChatTextFile read(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        while (true) {
            int count = input.read(buffer, 0, Math.min(buffer.length, MAX_BYTES + 1 - out.size()));
            if (count < 0) break;
            if (count == 0) throw new IOException("Unable to read file");
            if (count > MAX_BYTES - out.size()) throw new IOException("Text file exceeds byte limit");
            out.write(buffer, 0, count);
        }
        String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(out.toByteArray())).toString();
        } catch (CharacterCodingException e) {
            throw new IOException("File is not UTF-8 text", e);
        }
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        if (text.isEmpty() || text.length() > MAX_CHARS) throw new IOException("Text file is empty or too long");
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ((c < 0x20 && c != '\n' && c != '\r' && c != '\t') || c == 0x7f)
                throw new IOException("File contains binary control characters");
        }
        return new ChatTextFile(text);
    }

    /** The attachment is only included in the current request, not conversation history. */
    public String withQuestion(String question) {
        return question + "\n\n[Selected text file begins]\n" + content + "\n[Selected text file ends]";
    }
}
