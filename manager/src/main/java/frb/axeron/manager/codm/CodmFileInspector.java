package frb.axeron.manager.codm;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Read-only fingerprints and ZIP directory metadata. Neither format is modified or extracted. */
public final class CodmFileInspector {
    public static final long MAX_ZIP_BYTES = 64L * 1024 * 1024;
    private static final int MAX_ENTRIES = 10_000;
    private static final String HEX = "0123456789abcdef";

    private CodmFileInspector() {}

    public record Fingerprint(long bytes, String sha256) {}
    public record ArchiveSummary(int entries, boolean hasModuleProp, int shellScripts) {}

    public static boolean isGameFile(String name) {
        return switch (name) {
            case "QTCVFSDB", "[QTCVFSDB]", "AssetBundle.pak", "AssetBundle_0.pak", "AssetBundle_1.pak" -> true;
            default -> false;
        };
    }

    public static Fingerprint fingerprint(InputStream input, Runnable checkCancelled) throws IOException {
        MessageDigest sha;
        try {
            sha = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
        byte[] buffer = new byte[64 * 1024];
        long bytes = 0;
        while (true) {
            checkCancelled.run();
            int count = input.read(buffer);
            if (count == -1) break;
            if (count == 0) throw new IOException("Input read made no progress");
            sha.update(buffer, 0, count);
            bytes += count;
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : sha.digest()) {
            hex.append(HEX.charAt((b & 0xff) >>> 4)).append(HEX.charAt(b & 0xf));
        }
        return new Fingerprint(bytes, hex.toString());
    }

    public static ArchiveSummary inspectZip(InputStream input, File cacheDir, Runnable checkCancelled) throws IOException {
        File temporary = File.createTempFile("ax-codm-review-", ".zip", cacheDir);
        try {
            byte[] buffer = new byte[64 * 1024];
            long bytes = 0;
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                while (true) {
                    checkCancelled.run();
                    int count = input.read(buffer);
                    if (count == -1) break;
                    if (count == 0) throw new IOException("Input read made no progress");
                    if (count > MAX_ZIP_BYTES - bytes) throw new IOException("Archive exceeds size limit");
                    output.write(buffer, 0, count);
                    bytes += count;
                }
            }
            try (ZipFile zip = new ZipFile(temporary)) {
                if (zip.size() > MAX_ENTRIES) throw new IOException("Archive has too many entries");
                boolean hasModuleProp = false;
                int shellScripts = 0;
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    checkCancelled.run();
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) continue;
                    String name = entry.getName();
                    hasModuleProp |= name.equals("module.prop");
                    if (name.toLowerCase(Locale.ROOT).endsWith(".sh")) shellScripts++;
                }
                return new ArchiveSummary(zip.size(), hasModuleProp, shellScripts);
            }
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }
}
