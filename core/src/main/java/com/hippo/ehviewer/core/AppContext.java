package com.hippo.ehviewer.core;

import com.hippo.ehviewer.core.platform.Platform;
import com.hippo.ehviewer.core.repo.Repositories;

import java.util.concurrent.Executor;

/**
 * core 的进程级上下文：平台能力 + IO 执行器。Android 与桌面各自在启动时装配。
 */
public final class AppContext {

    private static volatile AppContext instance;

    private final Platform platform;
    private final Executor io;

    private AppContext(Platform platform, Executor io) {
        this.platform = platform;
        this.io = io;
    }

    public static void init(Platform platform, Executor io) {
        instance = new AppContext(platform, io);
    }

    public static AppContext get() {
        AppContext ctx = instance;
        if (ctx == null) {
            throw new IllegalStateException("AppContext is not initialized");
        }
        return ctx;
    }

    public static boolean isInitialized() {
        return instance != null;
    }

    public Platform platform() {
        return platform;
    }

    public Repositories repositories() {
        return platform.repositories();
    }

    public Executor io() {
        return io;
    }
}
