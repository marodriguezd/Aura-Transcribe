package com.marodriguezd.auratranscribe;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class BoundedSourceCopyTest {

    private static final long LIMIT = 1024;

    private static byte[] bytes(int n) {
        byte[] data = new byte[n];
        for (int i = 0; i < n; i++) data[i] = (byte) (i * 7);
        return data;
    }

    private static void assertTooLarge(InputStream in, ByteArrayOutputStream out,
                                      long limit, long reported, int writtenBeforeFailure)
            throws IOException {
        try {
            BoundedSourceCopy.copy(in, out, limit, reported);
            fail("expected SourceTooLargeException");
        } catch (BoundedSourceCopy.SourceTooLargeException expected) {
            assertEquals(writtenBeforeFailure, out.size());
            assertTrue(out.size() <= limit);
        }
    }

    @Test
    public void copiesUpToAndIncludingTheLimit() throws Exception {
        for (int size : new int[]{512, (int) LIMIT}) {
            byte[] data = bytes(size);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertEquals(size, BoundedSourceCopy.copy(
                    new ByteArrayInputStream(data), out, LIMIT, -1));
            assertArrayEquals(data, out.toByteArray());
        }
    }

    @Test
    public void rejectsTheOverflowingChunkBeforeWritingIt() throws Exception {
        assertTooLarge(new ByteArrayInputStream(bytes((int) LIMIT + 1)),
                new ByteArrayOutputStream(), LIMIT, -1, 0);
        // Ten 100-byte chunks fit; the eleventh crosses the cap and is dropped.
        assertTooLarge(new ChunkedInputStream(bytes(2000), 100),
                new ByteArrayOutputStream(), LIMIT, -1, 1000);
    }

    @Test
    public void readCountingEnforcesTheLimitWhateverTheMetadataClaims() throws Exception {
        assertTooLarge(new ByteArrayInputStream(bytes((int) LIMIT * 10)),
                new ByteArrayOutputStream(), LIMIT, -1, 0);
        assertTooLarge(new ByteArrayInputStream(bytes((int) LIMIT * 10)),
                new ByteArrayOutputStream(), LIMIT, 5, 0);
    }

    @Test
    public void overreportedSizeAbortsBeforeAnyRead() throws Exception {
        ChunkedInputStream in = new ChunkedInputStream(bytes(10), 10);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTooLarge(in, out, LIMIT, LIMIT + 1, 0);
        assertEquals(0, in.reads);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsANonPositiveLimit() throws Exception {
        BoundedSourceCopy.copy(new ByteArrayInputStream(new byte[1]),
                new ByteArrayOutputStream(), 0, -1);
    }

    @Test
    public void copyToFileKeepsOnlyCompletedCopies() throws Exception {
        File kept = reservedTempPath();
        assertEquals(256, BoundedSourceCopy.copyToFile(
                new ByteArrayInputStream(new byte[256]), kept, LIMIT, -1));
        assertTrue(kept.isFile());
        assertEquals(256, kept.length());
        assertTrue(kept.delete());

        File oversized = reservedTempPath();
        try {
            BoundedSourceCopy.copyToFile(new ByteArrayInputStream(bytes((int) LIMIT + 1)),
                    oversized, LIMIT, -1);
            fail("expected SourceTooLargeException");
        } catch (BoundedSourceCopy.SourceTooLargeException expected) {
            assertFalse("partial file must be deleted after an over-limit copy", oversized.exists());
        }

        File failed = reservedTempPath();
        try {
            BoundedSourceCopy.copyToFile(new FailingInputStream(), failed, LIMIT, -1);
            fail("expected the source failure to propagate");
        } catch (IOException expected) {
            assertEquals("simulated source failure", expected.getMessage());
            assertFalse("partial file must be deleted after a failed copy", failed.exists());
        }
    }

    @Test
    public void maxSourceFileBytesFitsThirtyMinutesOfUncompressedPcmButStaysBounded() {
        long pcm24BitStereo = 1800L * 48000L * 2L * 3L;
        long pcm32BitFloatStereo = 1800L * 48000L * 2L * 4L;
        assertTrue(BoundedSourceCopy.MAX_SOURCE_FILE_BYTES >= pcm24BitStereo);
        assertTrue(BoundedSourceCopy.MAX_SOURCE_FILE_BYTES >= pcm32BitFloatStereo);
        assertTrue(BoundedSourceCopy.MAX_SOURCE_FILE_BYTES <= 2L * (1L << 30));
    }

    private static File reservedTempPath() throws IOException {
        File file = File.createTempFile("bounded-source-copy-test-", ".tmp");
        assertTrue(file.delete());
        return file;
    }

    private static final class ChunkedInputStream extends InputStream {
        private final byte[] data;
        private final int chunk;
        private int pos;
        int reads;

        ChunkedInputStream(byte[] data, int chunk) {
            this.data = data;
            this.chunk = chunk;
        }

        @Override
        public int read() {
            return pos >= data.length ? -1 : data[pos++] & 0xff;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            reads++;
            if (pos >= data.length) return -1;
            int n = Math.min(Math.min(len, chunk), data.length - pos);
            System.arraycopy(data, pos, b, off, n);
            pos += n;
            return n;
        }
    }

    private static final class FailingInputStream extends InputStream {
        private boolean served;

        @Override
        public int read() throws IOException {
            if (!served) {
                served = true;
                return 42;
            }
            throw new IOException("simulated source failure");
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (!served) {
                served = true;
                b[off] = 42;
                return 1;
            }
            throw new IOException("simulated source failure");
        }
    }
}
