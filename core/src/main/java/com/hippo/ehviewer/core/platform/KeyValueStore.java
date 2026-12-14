package com.hippo.ehviewer.core.platform;

public interface KeyValueStore {

    String getString(String key, String def);

    void putString(String key, String value);

    int getInt(String key, int def);

    void putInt(String key, int value);

    long getLong(String key, long def);

    void putLong(String key, long value);

    boolean getBoolean(String key, boolean def);

    void putBoolean(String key, boolean value);

    void remove(String key);
}
