package com.hippo.ehviewer.core.platform;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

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

    boolean delete();
}
