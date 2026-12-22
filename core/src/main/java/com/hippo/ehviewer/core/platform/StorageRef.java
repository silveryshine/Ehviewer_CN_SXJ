package com.hippo.ehviewer.core.platform;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.function.BooleanSupplier;

/**
 * 平台无关的文件/目录句柄。Android 侧由 UniFile 实现，桌面侧由 java.nio.file 实现。
 */
public interface StorageRef {

    String name();

    boolean exists();

    boolean isDirectory();

    long size();

    StorageRef child(String name);

    StorageRef[] children();

    InputStream openInputStream() throws IOException;

    OutputStream openOutputStream() throws IOException;

    interface MetadataWriter {
        void write(OutputStream stream) throws IOException;
    }

    /** Publish only after the writer and the temporary stream close successfully. */
    void writeMetadataAtomically(MetadataWriter writer) throws IOException;

    /** True only for a complete local image, not a partial download. */
    boolean isCompleteImage();

    /** Validate and publish a page without exposing partial writes under its final name. */
    default void writeImageAtomically(byte[] data, BooleanSupplier cancelled) throws IOException {
        writeImageAtomically(data, cancelled, ImageMove::run);
    }

    interface ImageMove {
        void run() throws IOException;
    }

    interface ImageCommit {
        void publish(ImageMove move) throws IOException;
    }

    /** Prepare outside the guard, then synchronously commit only the final rename. */
    void writeImageAtomically(byte[] data, BooleanSupplier cancelled, ImageCommit commit) throws IOException;

    boolean delete();
}
