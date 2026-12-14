package com.hippo.ehviewer.core.platform;

public interface Telemetry {

    void log(String message);

    void recordException(Throwable t);
}
