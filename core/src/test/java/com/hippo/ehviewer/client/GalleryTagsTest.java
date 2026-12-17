package com.hippo.ehviewer.client;

import com.hippo.ehviewer.client.data.GalleryTagGroup;
import com.hippo.ehviewer.dao.GalleryTags;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class GalleryTagsTest {

    @Test
    public void convertsGroupsAndBackToCanonicalList() {
        GalleryTagGroup artist = new GalleryTagGroup();
        artist.groupName = "artist";
        artist.addTag("foo");
        artist.addTag("bar");
        GalleryTagGroup misc = new GalleryTagGroup();
        misc.groupName = "misc";
        misc.addTag("full color");

        GalleryTags tags = GalleryTags.fromGroups(42L, new GalleryTagGroup[]{artist, misc});
        assertEquals(42L, tags.gid);
        assertEquals("foo,bar", tags.artist);
        assertEquals("full color", tags.misc);
        assertTrue(tags.toTagList().containsAll(Arrays.asList(
                "artist:foo", "artist:bar", "full color")));
    }
}
