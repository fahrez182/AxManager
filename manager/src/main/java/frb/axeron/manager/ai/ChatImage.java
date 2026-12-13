package frb.axeron.manager.ai;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Base64;

/** A bounded JPEG or PNG attachment. The model service validates the full image. */
public final class ChatImage {
    public static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a};
    private static final byte[] JPEG_SIGNATURE = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};

    private final String mimeType;
    private final byte[] bytes;

    private ChatImage(String mimeType, byte[] bytes) {
        this.mimeType = mimeType;
        this.bytes = bytes;
    }

    /** Reads the content selected by the user. The caller owns the input stream. */
    public static ChatImage read(InputStream input) throws IOException {
        byte[] header = new byte[PNG_SIGNATURE.length];
        int read = 0;
        while (read < header.length) {
            int count = input.read(header, read, header.length - read);
            if (count < 0) throw new IOException("Incomplete image");
            if (count == 0) throw new IOException("Unable to read image");
            read += count;
        }
        String type;
        if (Arrays.equals(header, PNG_SIGNATURE)) type = "image/png";
        else if (Arrays.equals(Arrays.copyOf(header, JPEG_SIGNATURE.length), JPEG_SIGNATURE)) type = "image/jpeg";
        else throw new IOException("Only JPEG or PNG images are supported");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(header, 0, header.length);
        byte[] buffer = new byte[8192];
        while (true) {
            int count = input.read(buffer, 0, Math.min(buffer.length, MAX_BYTES + 1 - out.size()));
            if (count < 0) break;
            if (count == 0) throw new IOException("Unable to read image");
            if (count > MAX_BYTES - out.size()) throw new IOException("Image exceeds 4 MiB");
            out.write(buffer, 0, count);
        }
        return new ChatImage(type, out.toByteArray());
    }

    String dataUrl() {
        return "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }
}
