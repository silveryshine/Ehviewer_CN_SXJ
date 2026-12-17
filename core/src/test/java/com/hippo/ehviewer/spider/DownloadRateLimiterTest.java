package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.core.CoreSettings;

import org.junit.Test;

import static org.junit.Assert.assertTrue;

public class DownloadRateLimiterTest {

    @Test
    public void speedLimitSettingIsReadBack() {
        long previous = CoreSettings.getDownloadSpeedLimit();
        try {
            CoreSettings.setDownloadSpeedLimit(128 * 1024L);
            org.junit.Assert.assertEquals(128 * 1024L, CoreSettings.getDownloadSpeedLimit());
            CoreSettings.setDownloadSpeedLimit(0L);
            org.junit.Assert.assertEquals(0L, CoreSettings.getDownloadSpeedLimit());
        } finally {
            CoreSettings.setDownloadSpeedLimit(previous);
        }
    }

    @Test
    public void limiterDelaysWhenLimitExceeded() {
        long previous = CoreSettings.getDownloadSpeedLimit();
        try {
            CoreSettings.setDownloadSpeedLimit(1024L);
            long start = System.currentTimeMillis();
            DownloadRateLimiter.acquire(2048);
            long elapsed = System.currentTimeMillis() - start;
            assertTrue("expected limiter delay, got " + elapsed, elapsed >= 300);
        } finally {
            CoreSettings.setDownloadSpeedLimit(previous);
        }
    }
}
