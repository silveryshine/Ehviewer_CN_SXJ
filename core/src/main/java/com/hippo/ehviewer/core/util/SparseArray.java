package com.hippo.ehviewer.core.util;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * 最小 SparseArray（替代 android.util.SparseArray），按 key 升序。
 */
public final class SparseArray<V> {

    private final TreeMap<Integer, V> map = new TreeMap<>();

    public SparseArray() {
    }

    public SparseArray(int initialCapacity) {
    }

    public void put(int key, V value) {
        map.put(key, value);
    }

    public V get(int key) {
        return map.get(key);
    }

    public V get(int key, V defaultValue) {
        V value = map.get(key);
        return value == null ? defaultValue : value;
    }

    public void remove(int key) {
        map.remove(key);
    }

    public int size() {
        return map.size();
    }

    /** Ordered iteration without rebuilding the full key array for every entry. */
    public Iterable<Map.Entry<Integer, V>> entries() {
        return Collections.unmodifiableMap(map).entrySet();
    }

    public int keyAt(int index) {
        return keys()[index];
    }

    public V valueAt(int index) {
        return map.get(keyAt(index));
    }

    public void clear() {
        map.clear();
    }

    private Integer[] keys() {
        return map.keySet().toArray(new Integer[0]);
    }
}
