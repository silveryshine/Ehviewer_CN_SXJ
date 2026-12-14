package com.hippo.ehviewer.client.parser;

import com.hippo.ehviewer.client.data.ListUrlBuilder;
import com.hippo.ehviewer.client.exception.ParseException;

import org.junit.Test;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class GalleryListParserTest {

    @Test
    public void missingListContainerThrowsParseException() {
        String body = "<html><body>This IP address has been temporarily banned</body></html>";
        try {
            GalleryListParser.parse(body, ListUrlBuilder.MODE_NORMAL);
            fail("Expected ParseException");
        } catch (ParseException expected) {
            assertTrue(expected.getMessage().contains("No gallery list container"));
        } catch (Exception e) {
            fail("Expected ParseException but got " + e);
        }
    }
}
