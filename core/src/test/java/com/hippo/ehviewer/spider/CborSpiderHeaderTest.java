package com.hippo.ehviewer.spider;

import org.junit.Test;

import java.io.ByteArrayInputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class CborSpiderHeaderTest {

    @Test
    public void readsGidAndTokenFromMap() {
        byte[] data = new byte[]{
                (byte) 0xA2,
                0x63, 'g', 'i', 'd',
                0x1A, 0x00, 0x01, (byte) 0xE2, 0x40,
                0x65, 't', 'o', 'k', 'e', 'n',
                0x63, 'a', 'b', 'c',
        };
        CborSpiderHeader.Fields fields = CborSpiderHeader.read(new ByteArrayInputStream(data));
        assertNotNull(fields);
        assertEquals(123456L, fields.gid);
        assertEquals("abc", fields.token);

        SpiderInfo info = SpiderInfo.readCborHeader(new ByteArrayInputStream(data));
        assertNotNull(info);
        assertEquals(123456L, info.gid);
        assertEquals("abc", info.token);
    }

    @Test
    public void rejectsNonMap() {
        byte[] data = "VERSION2\n".getBytes();
        assertNull(CborSpiderHeader.read(new ByteArrayInputStream(data)));
    }

    @Test
    public void rejectsMissingToken() {
        byte[] data = new byte[]{
                (byte) 0xA1,
                0x63, 'g', 'i', 'd',
                0x1A, 0x00, 0x01, (byte) 0xE2, 0x40,
        };
        assertNull(CborSpiderHeader.read(new ByteArrayInputStream(data)));
    }
}
