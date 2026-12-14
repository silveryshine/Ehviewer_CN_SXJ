package com.hippo.lib.yorozuya.collect;

/**
 * core 侧的最小 IntList（去 Parcelable），满足预览集的位置存储。
 */
public class IntList {

    private int[] array = new int[16];
    private int size;

    public void add(int value) {
        if (size == array.length) {
            int[] next = new int[array.length + (array.length >> 1)];
            System.arraycopy(array, 0, next, 0, size);
            array = next;
        }
        array[size++] = value;
    }

    public int get(int index) {
        if (index < 0 || index >= size) {
            throw new IndexOutOfBoundsException("index=" + index + ", size=" + size);
        }
        return array[index];
    }

    public int size() {
        return size;
    }

    public void clear() {
        size = 0;
    }
}
