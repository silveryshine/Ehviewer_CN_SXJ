package com.hippo.ehviewer.spider;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.PushbackInputStream;
import java.nio.charset.StandardCharsets;

/**
 * 从 CBOR map 形式的 .ehviewer 中只取出 gid 和 token。
 * pTokenMap 等嵌套内容只跳过，不放进内存。
 */
final class CborSpiderHeader {

    private static final int MAX_TOKEN_CHARS = 128;
    private static final int MAX_KEY_CHARS = 64;
    private static final int MAX_DEPTH = 16;
    private static final long MAX_BYTES = 32L * 1024 * 1024;
    private static final int BREAK = 0xFF;

    static final class Fields {
        final long gid;
        final String token;

        Fields(long gid, String token) {
            this.gid = gid;
            this.token = token;
        }
    }

    private CborSpiderHeader() {
    }

    static Fields read(InputStream input) {
        if (input == null) {
            return null;
        }
        Cursor cursor = new Cursor(input);
        long gid = -1L;
        String token = null;
        try {
            int head = cursor.readByte();
            int major = head >>> 5;
            int info = head & 0x1F;
            if (major != 5) {
                return null;
            }
            boolean indefinite = info == 31;
            long count = indefinite ? -1L : cursor.readArgument(info);
            long index = 0L;
            while (indefinite || index < count) {
                if (indefinite && cursor.peekBreak()) {
                    cursor.consumeBreak();
                    break;
                }
                String key = cursor.readTextOrSkip(MAX_KEY_CHARS);
                if ("gid".equals(key)) {
                    Long value = cursor.readIntegerOrSkip();
                    if (value != null) {
                        gid = value;
                    }
                } else if ("token".equals(key)) {
                    String value = cursor.readTextOrSkip(MAX_TOKEN_CHARS);
                    if (value != null && !value.isEmpty()) {
                        token = value;
                    }
                } else {
                    cursor.skipValue(0);
                }
                index++;
            }
        } catch (IOException | OutOfMemoryError ignored) {
            // gid/token 在 pTokenMap 之前；后面跳过失败仍保留已读值。
        }
        if (gid < 0 || token == null || token.isEmpty()) {
            return null;
        }
        return new Fields(gid, token);
    }

    private static final class Cursor {
        private final PushbackInputStream inputStream;
        private final byte[] skipBuffer = new byte[4096];
        private long bytesRead = 0L;

        Cursor(InputStream input) {
            inputStream = new PushbackInputStream(input, 1);
        }

        int readByte() throws IOException {
            int value = inputStream.read();
            if (value < 0) {
                throw new EOFException();
            }
            bytesRead++;
            if (bytesRead > MAX_BYTES) {
                throw new IOException("cbor too large");
            }
            return value;
        }

        boolean peekBreak() throws IOException {
            int value = inputStream.read();
            if (value < 0) {
                throw new EOFException();
            }
            inputStream.unread(value);
            return value == BREAK;
        }

        void consumeBreak() throws IOException {
            if (readByte() != BREAK) {
                throw new IOException("expected cbor break");
            }
        }

        long readArgument(int info) throws IOException {
            if (info < 24) {
                return info;
            }
            int width;
            switch (info) {
                case 24:
                    width = 1;
                    break;
                case 25:
                    width = 2;
                    break;
                case 26:
                    width = 4;
                    break;
                case 27:
                    width = 8;
                    break;
                default:
                    throw new IOException("bad cbor argument");
            }
            long value = 0L;
            for (int i = 0; i < width; i++) {
                int b = readByte();
                if (i == 0 && width == 8 && (b & 0x80) != 0) {
                    for (int j = 0; j < width - 1; j++) {
                        readByte();
                    }
                    throw new IOException("cbor integer overflow");
                }
                value = (value << 8) | (b & 0xFFL);
            }
            return value;
        }

        String readTextOrSkip(int maxChars) throws IOException {
            int head = readByte();
            if ((head >>> 5) != 3) {
                skipWithHead(head, 0);
                return null;
            }
            return readTextBody(head & 0x1F, maxChars);
        }

        Long readIntegerOrSkip() throws IOException {
            int head = readByte();
            int major = head >>> 5;
            int info = head & 0x1F;
            if (major != 0 && major != 1) {
                skipWithHead(head, 0);
                return null;
            }
            if (info == 31) {
                throw new IOException("bad cbor integer");
            }
            long unsigned = readArgument(info);
            if (major == 0) {
                return unsigned;
            }
            if (unsigned == Long.MAX_VALUE) {
                return null;
            }
            return -1L - unsigned;
        }

        void skipValue(int depth) throws IOException {
            skipWithHead(readByte(), depth);
        }

        private void skipWithHead(int head, int depth) throws IOException {
            if (depth > MAX_DEPTH) {
                throw new IOException("cbor too deep");
            }
            int major = head >>> 5;
            int info = head & 0x1F;
            switch (major) {
                case 0:
                case 1:
                    if (info == 31) {
                        throw new IOException("bad cbor integer");
                    }
                    readArgument(info);
                    break;
                case 2:
                case 3:
                    skipString(major, info);
                    break;
                case 4:
                    skipContainer(info, depth, false);
                    break;
                case 5:
                    skipContainer(info, depth, true);
                    break;
                case 6:
                    if (info == 31) {
                        throw new IOException("bad cbor tag");
                    }
                    readArgument(info);
                    skipValue(depth);
                    break;
                case 7:
                    skipSimple(info);
                    break;
                default:
                    throw new IOException("bad cbor major");
            }
        }

        private void skipSimple(int info) throws IOException {
            if (info < 24) {
                return;
            }
            switch (info) {
                case 24:
                    readByte();
                    break;
                case 25:
                    skipBytes(2);
                    break;
                case 26:
                    skipBytes(4);
                    break;
                case 27:
                    skipBytes(8);
                    break;
                default:
                    throw new IOException("bad cbor simple");
            }
        }

        private void skipString(int major, int info) throws IOException {
            if (info != 31) {
                skipBytes(readArgument(info));
                return;
            }
            while (!peekBreak()) {
                int chunk = readByte();
                if ((chunk >>> 5) != major || (chunk & 0x1F) == 31) {
                    throw new IOException("bad indefinite string");
                }
                skipBytes(readArgument(chunk & 0x1F));
            }
            consumeBreak();
        }

        private void skipContainer(int info, int depth, boolean map) throws IOException {
            int items = map ? 2 : 1;
            if (info == 31) {
                while (!peekBreak()) {
                    for (int i = 0; i < items; i++) {
                        skipValue(depth + 1);
                    }
                }
                consumeBreak();
                return;
            }
            long count = readArgument(info);
            for (long index = 0; index < count; index++) {
                for (int i = 0; i < items; i++) {
                    skipValue(depth + 1);
                }
            }
        }

        private String readTextBody(int info, int maxChars) throws IOException {
            if (info == 31) {
                StringBuilder builder = new StringBuilder();
                boolean tooLong = false;
                while (!peekBreak()) {
                    int chunk = readByte();
                    if ((chunk >>> 5) != 3 || (chunk & 0x1F) == 31) {
                        throw new IOException("bad indefinite text");
                    }
                    long length = readArgument(chunk & 0x1F);
                    if (tooLong || builder.length() + length > maxChars) {
                        tooLong = true;
                        skipBytes(length);
                    } else {
                        builder.append(readUtf8(length));
                    }
                }
                consumeBreak();
                return tooLong ? null : builder.toString();
            }
            long length = readArgument(info);
            if (length > maxChars) {
                skipBytes(length);
                return null;
            }
            return readUtf8(length);
        }

        private String readUtf8(long length) throws IOException {
            if (length > Integer.MAX_VALUE) {
                throw new IOException("cbor text too large");
            }
            byte[] data = new byte[(int) length];
            int offset = 0;
            while (offset < data.length) {
                int read = inputStream.read(data, offset, data.length - offset);
                if (read < 0) {
                    throw new EOFException();
                }
                offset += read;
                bytesRead += read;
                if (bytesRead > MAX_BYTES) {
                    throw new IOException("cbor too large");
                }
            }
            return new String(data, StandardCharsets.UTF_8);
        }

        private void skipBytes(long length) throws IOException {
            if (length < 0) {
                throw new IOException("negative cbor length");
            }
            long left = length;
            while (left > 0) {
                int want = (int) Math.min(skipBuffer.length, left);
                int read = inputStream.read(skipBuffer, 0, want);
                if (read < 0) {
                    throw new EOFException();
                }
                left -= read;
                bytesRead += read;
                if (bytesRead > MAX_BYTES) {
                    throw new IOException("cbor too large");
                }
            }
        }
    }
}
