package com.hippo.network;

/**
 * core 侧 HTTP 状态异常（去 Android 资源）。
 */
public class StatusCodeException extends Exception {

    private final int responseCode;

    public StatusCodeException(int responseCode) {
        super("HTTP " + responseCode);
        this.responseCode = responseCode;
    }

    public StatusCodeException(int responseCode, String message) {
        super(message);
        this.responseCode = responseCode;
    }

    public int getResponseCode() {
        return responseCode;
    }

    public boolean isIdentifiedResponseCode() {
        return responseCode > 0;
    }
}
