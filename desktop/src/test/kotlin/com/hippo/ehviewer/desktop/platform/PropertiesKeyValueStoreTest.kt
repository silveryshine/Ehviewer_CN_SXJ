package com.hippo.ehviewer.desktop.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class PropertiesKeyValueStoreTest {

    @Test
    fun roundTripsAndPersists() {
        val directory = Files.createTempDirectory("ehviewer-settings")
        val file = directory.resolve("settings.properties")

        val store = PropertiesKeyValueStore(file)
        store.putString("gallery_site", "exhentai")
        store.putInt("thumb_resolution", 2)
        store.putLong("last_update", 123456789L)
        store.putBoolean("fix_thumb_url", true)

        val reloaded = PropertiesKeyValueStore(file)
        assertEquals("exhentai", reloaded.getString("gallery_site", null))
        assertEquals(2, reloaded.getInt("thumb_resolution", 0))
        assertEquals(123456789L, reloaded.getLong("last_update", 0L))
        assertTrue(reloaded.getBoolean("fix_thumb_url", false))

        reloaded.remove("fix_thumb_url")
        assertFalse(PropertiesKeyValueStore(file).getBoolean("fix_thumb_url", false))
    }

    @Test
    fun missingKeysFallBackToDefaults() {
        val directory = Files.createTempDirectory("ehviewer-settings")
        val store = PropertiesKeyValueStore(directory.resolve("settings.properties"))
        assertEquals("default", store.getString("nope", "default"))
        assertEquals(7, store.getInt("nope", 7))
        assertNull(store.getString("nope", null))
    }
}
