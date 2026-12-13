package frb.axeron.manager.codm;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

public class CodmFileInspectorTest {
    @Rule public final TemporaryFolder scratch = new TemporaryFolder();

    @Test public void fingerprintsActualBytesAndRecognizesOnlyRequestedNames() throws Exception {
        var fingerprint = CodmFileInspector.fingerprint(stream("abc"), () -> {});
        assertEquals(3L, fingerprint.bytes());
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", fingerprint.sha256());
        assertTrue(CodmFileInspector.isGameFile("[QTCVFSDB]"));
        assertTrue(CodmFileInspector.isGameFile("AssetBundle_1.pak"));
        assertFalse(CodmFileInspector.isGameFile("../AssetBundle_1.pak"));
        assertFalse(CodmFileInspector.isGameFile("other.pak"));
    }

    @Test public void listsZipEntriesWithoutUnpackingFiles() throws Exception {
        File cache = scratch.newFolder();
        var summary = CodmFileInspector.inspectZip(zip("module.prop", "nested/customize.sh"), cache, () -> {});
        assertTrue(summary.hasModuleProp());
        assertEquals(2, summary.entries());
        assertEquals(1, summary.shellScripts());
        assertArrayEquals(new String[0], cache.list());
    }

    @Test public void rejectsBrokenZipAndCleansTemporaryFile() throws Exception {
        File cache = scratch.newFolder();
        assertThrows(IOException.class, () -> CodmFileInspector.inspectZip(stream("not a ZIP"), cache, () -> {}));
        assertArrayEquals(new String[0], cache.list());
    }

    @Test public void doesNotReadPastTheArchiveLimitByMoreThanOneChunk() throws Exception {
        File cache = scratch.newFolder();
        long[] read = {0};
        InputStream endless = new InputStream() {
            @Override public int read() { throw new AssertionError("Expected a bounded buffer"); }
            @Override public int read(byte[] buffer, int offset, int length) {
                Arrays.fill(buffer, offset, offset + length, (byte) 0);
                read[0] += length;
                return length;
            }
        };
        assertThrows(IOException.class, () -> CodmFileInspector.inspectZip(endless, cache, () -> {}));
        assertTrue(read[0] > CodmFileInspector.MAX_ZIP_BYTES);
        assertTrue(read[0] <= CodmFileInspector.MAX_ZIP_BYTES + 64 * 1024);
        assertArrayEquals(new String[0], cache.list());
    }

    @Test public void cancellationWhileCopyingZipCleansTemporaryFile() throws Exception {
        File cache = scratch.newFolder();
        AtomicInteger reads = new AtomicInteger();
        assertThrows(CancellationException.class,
                () -> CodmFileInspector.inspectZip(zip("module.prop"), cache, () -> {
                    if (reads.incrementAndGet() == 2) throw new CancellationException();
                }));
        assertArrayEquals(new String[0], cache.list());
    }

    private static InputStream stream(String value) {
        return new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8));
    }

    private static InputStream zip(String... entries) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(output)) {
            for (String name : entries) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write("fixture only".getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return new ByteArrayInputStream(output.toByteArray());
    }
}
