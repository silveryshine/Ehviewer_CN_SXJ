package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.core.CoreSettings;

/**
 * 进程级全局下载限速（页面图片与归档共用）。
 * 固定窗口限速：每秒最多 limit 字节，超过后阻塞到下一秒。
 */
public final class DownloadRateLimiter {

    private static long windowStart = System.currentTimeMillis();
    private static long windowBytes = 0L;

    private DownloadRateLimiter() {
    }

    public static void acquire(int bytes) {
        if (bytes <= 0) {
            return;
        }
        long limit = CoreSettings.getDownloadSpeedLimit();
        if (limit <= 0L) {
            return;
        }
        long sleepMillis = 0L;
        synchronized (DownloadRateLimiter.class) {
            long now = System.currentTimeMillis();
            if (now - windowStart >= 1000L) {
                windowStart = now;
                windowBytes = 0L;
            }
            windowBytes += bytes;
            if (windowBytes > limit) {
                sleepMillis = Math.max(1L, 1000L - (now - windowStart));
                windowBytes = 0L;
                windowStart = now + sleepMillis;
            }
        }
        if (sleepMillis > 0L) {
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
