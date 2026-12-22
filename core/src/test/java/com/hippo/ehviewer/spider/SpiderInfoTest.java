package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.core.util.SparseArray;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class SpiderInfoTest {

    @Test
    public void roundTripsHeaderAndPTokens() throws java.io.IOException {
        SpiderInfo info = new SpiderInfo();
        info.startPage = 5;
        info.gid = 123456L;
        info.token = "abcdef1234";
        info.pages = 3;
        info.previewPages = 0;
        info.previewPerPage = 0;
        info.pTokenMap = new SparseArray<>();
        info.pTokenMap.put(0, "tok0");
        info.pTokenMap.put(2, "tok2");
        info.pTokenMap.put(1, SpiderInfo.TOKEN_FAILED);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        info.write(out);

        SpiderInfo read = SpiderInfo.read(new ByteArrayInputStream(out.toByteArray()));
        assertNotNull(read);
        assertEquals(5, read.startPage);
        assertEquals(123456L, read.gid);
        assertEquals("abcdef1234", read.token);
        assertEquals(3, read.pages);
        assertEquals("tok0", read.pTokenMap.get(0));
        assertEquals("tok2", read.pTokenMap.get(2));
        assertFalse("failed".equals(read.pTokenMap.get(1)));
    }

    @Test
    public void readHeaderSkipsPTokens() throws java.io.IOException {
        SpiderInfo info = new SpiderInfo();
        info.gid = 1L;
        info.token = "t";
        info.pages = 2;
        info.pTokenMap = new SparseArray<>();
        info.pTokenMap.put(0, "a");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        info.write(out);

        SpiderInfo header = SpiderInfo.readHeader(new ByteArrayInputStream(out.toByteArray()));
        assertNotNull(header);
        assertEquals(1L, header.gid);
        assertEquals(2, header.pages);
        assertEquals(0, header.pTokenMap.size());
    }

    @Test
    public void writeAndCloseFailuresReachCaller() {
        SpiderInfo info = new SpiderInfo();
        info.gid = 1;
        info.token = "abcdef1234";
        info.pages = 1;
        for (boolean failClose : new boolean[]{false, true}) {
            java.io.IOException failure = org.junit.Assert.assertThrows(java.io.IOException.class,
                    () -> info.write(new java.io.OutputStream() {
                        public void write(int b) throws java.io.IOException {
                            if (!failClose) throw new java.io.IOException("write");
                        }
                        public void close() throws java.io.IOException {
                            if (failClose) throw new java.io.IOException("close");
                        }
                    }));
            assertEquals(failClose ? "close" : "write", failure.getMessage());
        }
    }

    @Test
    public void rejectsCorruptPagesCount() {
        String body = "VERSION2\n00000000\n1\nt\n1\n0\n0\n0\n";
        assertTrue(SpiderInfo.read(new ByteArrayInputStream(body.getBytes())) == null);
    }
}
