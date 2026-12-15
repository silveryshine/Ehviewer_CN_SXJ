package com.hippo.ehviewer.core.util;

/**
 * 极简 MIME/图片扩展名工具；下载时按字节头判断，兜底 .jpg。
 */
public final class MimeTypes {

    private MimeTypes() {
    }

    public static String extensionFromBytes(byte[] data) {
        if (data == null || data.length < 12) {
            return ".jpg";
        }
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8) {
            return ".jpg";
        }
        if ((data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G') {
            return ".png";
        }
        if (data[0] == 'G' && data[1] == 'I' && data[2] == 'F' && data[3] == '8') {
            return ".gif";
        }
        if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return ".webp";
        }
        return ".jpg";
    }

    public static String extensionFromContentType(String contentType) {
        if (contentType == null) {
            return ".jpg";
        }
        String type = contentType.toLowerCase(java.util.Locale.US);
        if (type.contains("png")) {
            return ".png";
        }
        if (type.contains("gif")) {
            return ".gif";
        }
        if (type.contains("webp")) {
            return ".webp";
        }
        if (type.contains("jpeg") || type.contains("jpg")) {
            return ".jpg";
        }
        return ".jpg";
    }
}
