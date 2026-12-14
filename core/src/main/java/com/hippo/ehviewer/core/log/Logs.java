package com.hippo.ehviewer.core.log;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * android.util.Log 的 core 替身：按 tag 映射到 slf4j。
 */
public final class Logs {

    private Logs() {
    }

    private static Logger logger(String tag) {
        return LoggerFactory.getLogger(tag == null ? "EhViewer" : tag);
    }

    public static void d(String tag, String msg) {
        logger(tag).debug(msg);
    }

    public static void d(String tag, String msg, Throwable tr) {
        logger(tag).debug(msg, tr);
    }

    public static void i(String tag, String msg) {
        logger(tag).info(msg);
    }

    public static void i(String tag, String msg, Throwable tr) {
        logger(tag).info(msg, tr);
    }

    public static void w(String tag, String msg) {
        logger(tag).warn(msg);
    }

    public static void w(String tag, String msg, Throwable tr) {
        logger(tag).warn(msg, tr);
    }

    public static void e(String tag, String msg) {
        logger(tag).error(msg);
    }

    public static void e(String tag, String msg, Throwable tr) {
        logger(tag).error(msg, tr);
    }

    public static String getStackTraceString(Throwable tr) {
        if (tr == null) {
            return "";
        }
        java.io.StringWriter sw = new java.io.StringWriter();
        tr.printStackTrace(new java.io.PrintWriter(sw));
        return sw.toString();
    }
}
