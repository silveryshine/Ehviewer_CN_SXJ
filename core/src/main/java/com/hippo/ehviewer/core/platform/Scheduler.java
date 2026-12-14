package com.hippo.ehviewer.core.platform;

public interface Scheduler {

    void postDelayed(Runnable task, long delayMillis);

    void shutdown();
}
