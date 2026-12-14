package com.hippo.ehviewer.core;

import com.hippo.ehviewer.core.platform.KeyValueStore;

import org.junit.After;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;

public class CoreSettingsTest {

    private static final class MemoryStore implements KeyValueStore {
        private final Map<String, Object> values = new HashMap<>();

        @Override
        public String getString(String key, String def) {
            Object value = values.get(key);
            return value == null ? def : value.toString();
        }

        @Override
        public void putString(String key, String value) {
            values.put(key, value);
        }

        @Override
        public int getInt(String key, int def) {
            Object value = values.get(key);
            return value == null ? def : (Integer) value;
        }

        @Override
        public void putInt(String key, int value) {
            values.put(key, value);
        }

        @Override
        public long getLong(String key, long def) {
            Object value = values.get(key);
            return value == null ? def : (Long) value;
        }

        @Override
        public void putLong(String key, long value) {
            values.put(key, value);
        }

        @Override
        public boolean getBoolean(String key, boolean def) {
            Object value = values.get(key);
            return value == null ? def : (Boolean) value;
        }

        @Override
        public void putBoolean(String key, boolean value) {
            values.put(key, value);
        }

        @Override
        public void remove(String key) {
            values.remove(key);
        }
    }

    @After
    public void tearDown() {
        CoreSettings.init(null);
    }

    @Test
    public void defaultsMatchAndroid() {
        CoreSettings.init(null);
        assertFalse(CoreSettings.getFixThumbUrl());
        assertTrue(CoreSettings.getShowTagTranslations());
        assertEquals(0, CoreSettings.getThumbResolution());
        assertEquals(0, CoreSettings.getGallerySite());
    }

    @Test
    public void readsAndWritesThroughStore() {
        MemoryStore store = new MemoryStore();
        CoreSettings.init(store);

        CoreSettings.setFixThumbUrl(true);
        CoreSettings.setShowTagTranslations(false);
        CoreSettings.setThumbResolution(2);
        CoreSettings.setGallerySite(1);

        assertTrue(store.getBoolean(CoreSettings.KEY_FIX_THUMB_URL, false));
        assertFalse(CoreSettings.getShowTagTranslations());
        assertEquals(2, CoreSettings.getThumbResolution());
        assertEquals(1, CoreSettings.getGallerySite());

        CoreSettings.setShowGalleryPages(true);
        CoreSettings.setSaveParseErrorBody(true);
        assertTrue(store.getBoolean(CoreSettings.KEY_SHOW_GALLERY_PAGES, false));
        assertTrue(store.getBoolean(CoreSettings.KEY_SAVE_PARSE_ERROR_BODY, false));
        assertTrue(CoreSettings.getShowGalleryPages());
        assertTrue(CoreSettings.getSaveParseErrorBody());
    }
}
