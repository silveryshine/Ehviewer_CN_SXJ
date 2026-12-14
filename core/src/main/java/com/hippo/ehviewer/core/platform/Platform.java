package com.hippo.ehviewer.core.platform;

/**
 * 平台能力聚合入口。core 只通过这些接口访问操作系统能力。
 */
public interface Platform {

    HttpEngine http();

    CookieStore cookies();

    KeyValueStore settings();

    Storage storage();

    ImageProbe imageProbe();

    ImageDecoder imageDecoder();

    Notifier notifier();

    Scheduler scheduler();

    Clock clock();

    Telemetry telemetry();
}
