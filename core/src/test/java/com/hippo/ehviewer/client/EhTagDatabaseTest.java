package com.hippo.ehviewer.client;

import com.hippo.ehviewer.core.util.Pair;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EhTagDatabaseTest {

    private static byte[] database(String body) {
        byte[] text = body.getBytes(StandardCharsets.UTF_8);
        byte[] data = new byte[text.length + 4];
        data[0] = (byte) (text.length >>> 24);
        data[1] = (byte) (text.length >>> 16);
        data[2] = (byte) (text.length >>> 8);
        data[3] = (byte) text.length;
        System.arraycopy(text, 0, data, 4, text.length);
        return data;
    }

    private static String line(String english, String chinese) {
        return english + "\r" + Base64.getEncoder().encodeToString(chinese.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    public void parsesNamespaceAndSuggests() {
        String body = line("a:foo", "作者A")
                + "\n" + line("bar", "杂项B")
                + "\n";
        EhTagDatabase db = new EhTagDatabase(database(body));
        assertEquals("作者A", db.getTranslation("artist:foo"));
        assertEquals("作者A", db.getTranslation("artist", "foo"));
        assertEquals("杂项B", db.getTranslation("bar"));
        List<Pair<String, String>> result = db.suggest("FOO");
        assertEquals(1, result.size());
        assertEquals("作者A", result.get(0).first);
        assertEquals("artist:foo", result.get(0).second);
        assertEquals(1, db.suggest("杂项").size());
        assertTrue(db.suggest("").isEmpty());
    }

    @Test
    public void suggestIsCappedAt40() {
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            body.append(line("tag" + i, "标签" + i)).append('\n');
        }
        EhTagDatabase db = new EhTagDatabase(database(body.toString()));
        assertEquals(40, db.suggest("标签").size());
    }
}
