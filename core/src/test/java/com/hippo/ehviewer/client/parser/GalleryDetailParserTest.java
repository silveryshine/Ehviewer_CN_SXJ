package com.hippo.ehviewer.client.parser;

import com.hippo.ehviewer.client.data.PreviewSet;
import com.hippo.ehviewer.client.exception.OffensiveException;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class GalleryDetailParserTest {

    @Test
    public void offensiveWarningRaisesOffensiveException() {
        String body = "<html><body>"
                + "<h1>Content Warning</h1>"
                + "<p>This gallery has been flagged as <strong>Offensive For Everyone</strong>. "
                + "Due to its content, it should not be viewed by anyone.</p>"
                + "</body></html>";
        try {
            GalleryDetailParser.parse(body);
            fail("Expected OffensiveException");
        } catch (OffensiveException expected) {
            assertTrue(true);
        } catch (Exception e) {
            fail("Expected OffensiveException but got " + e);
        }
    }

    @Test
    public void parsesNewLayoutPageLinks() {
        String body = "<html><body><div id=\"gdt\" class=\"gt200\">"
                + "<a href=\"https://e-hentai.org/s/abcdef1234/123-21\">"
                + "<div title=\"Page 21: x.png\" style=\"width:121px;height:300px;"
                + "background:transparent url(https://x/y.webp) -0px 0 no-repeat\"></div></a>"
                + "<a href=\"https://e-hentai.org/s/abcdef5678/123-22\">"
                + "<div title=\"Page 22: y.png\" style=\"width:121px;height:300px;"
                + "background:transparent url(https://x/z.webp) -0px 0 no-repeat\"></div></a>"
                + "</div></body></html>";
        PreviewSet set = GalleryDetailParser.parsePreviewSet(body);
        assertEquals(2, set.size());
        assertEquals(20, set.getPosition(0));
        assertEquals("https://e-hentai.org/s/abcdef1234/123-21", set.getPageUrlAt(0));
    }

    @Test
    public void unavailableWarningRaisesGalleryUnavailable() {
        String body = "<html><body><p>This gallery is unavailable</p></body></html>";
        try {
            GalleryDetailParser.parse(body);
            fail("Expected GalleryUnavailableException");
        } catch (Exception e) {
            assertTrue(e.getClass().getSimpleName().contains("GalleryUnavailable"));
        }
    }
}
