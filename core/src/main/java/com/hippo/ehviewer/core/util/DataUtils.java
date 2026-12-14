package com.hippo.ehviewer.core.util;

import java.lang.reflect.Field;

/**
 * Parcelable 深拷贝的替代：对 GalleryDetail 这类公开字段对象做浅拷贝即可满足使用场景。
 */
public final class DataUtils {

    private DataUtils() {
    }

    @SuppressWarnings("unchecked")
    public static <T> T copy(T input) {
        try {
            T output = (T) input.getClass().getDeclaredConstructor().newInstance();
            for (Field field : input.getClass().getFields()) {
                field.set(output, field.get(input));
            }
            return output;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("copy failed", e);
        }
    }
}
