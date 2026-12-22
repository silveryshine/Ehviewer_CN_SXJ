package com.hippo.ehviewer.spider;

import com.hippo.ehviewer.client.data.GalleryDetail;
import com.hippo.ehviewer.client.data.GalleryInfo;
import com.hippo.ehviewer.client.data.PreviewSet;
import com.hippo.ehviewer.client.exception.ParseException;
import com.hippo.ehviewer.client.parser.GalleryPageUrlParser;
import com.hippo.ehviewer.core.AppContext;
import com.hippo.ehviewer.core.log.Logs;
import com.hippo.ehviewer.core.platform.Storage;
import com.hippo.ehviewer.core.platform.StorageRef;
import com.hippo.ehviewer.core.text.Strings;
import com.hippo.ehviewer.core.util.SparseArray;
import com.hippo.lib.yorozuya.IOUtils;
import com.hippo.lib.yorozuya.NumberUtils;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;

/**
 * .ehviewer 文件（core 版）：版本头 + 每页 pToken。
 * 与 Android 格式保持兼容，可直接共享下载目录。
 */
public class SpiderInfo {

    private static final String TAG = SpiderInfo.class.getSimpleName();

    public static final String SPIDER_INFO_FILENAME = ".ehviewer";
    public static final String TOKEN_FAILED = "failed";

    private static final String VERSION_STR = "VERSION";
    private static final int VERSION = 2;
    private static final int MAX_SPIDER_INFO_PAGES = 100_000;
    private static final int MAX_SPIDER_INFO_HEADER_LINE = 8192;
    private static final int MAX_PTOKEN_FILE_LINE = 2048;
    private static final int MAX_STORED_PTOKEN_CHARS = 1024;

    public int startPage = 0;
    public long gid = -1;
    public String token = null;
    public int pages = -1;
    public int previewPages = -1;
    public int previewPerPage = -1;
    public SparseArray<String> pTokenMap = null;

    public static SpiderInfo read(StorageRef file) {
        return readFromFile(file, true);
    }

    public static SpiderInfo readHeader(StorageRef file) {
        return readFromFile(file, false);
    }

    /**
     * 从 CBOR 头读取 gid/token（不加载 pTokenMap），用于新版 Android 写出的 .ehviewer。
     */
    public static SpiderInfo readCborHeader(StorageRef file) {
        if (file == null || !file.exists()) {
            return null;
        }
        try (InputStream is = file.openInputStream()) {
            return readCborHeader(is);
        } catch (IOException | OutOfMemoryError e) {
            return null;
        }
    }

    public static SpiderInfo readCborHeader(InputStream is) {
        CborSpiderHeader.Fields fields = CborSpiderHeader.read(is);
        if (fields == null) {
            return null;
        }
        SpiderInfo spiderInfo = new SpiderInfo();
        spiderInfo.gid = fields.gid;
        spiderInfo.token = fields.token;
        return spiderInfo;
    }

    private static SpiderInfo readFromFile(StorageRef file, boolean includePTokens) {
        if (file == null || !file.exists()) {
            return null;
        }
        try (InputStream is = new BufferedInputStream(file.openInputStream())) {
            return read(is, includePTokens);
        } catch (IOException | OutOfMemoryError e) {
            return null;
        }
    }

    public static SpiderInfo read(InputStream is) {
        return read(is, true);
    }

    public static SpiderInfo readHeader(InputStream is) {
        return read(is, false);
    }

    public static SpiderInfo read(InputStream is, boolean includePTokens) {
        if (is == null) {
            return null;
        }
        InputStream in = (is instanceof BufferedInputStream) ? is : new BufferedInputStream(is);
        SpiderInfo info;
        try {
            info = parseHeader(in);
            if (info == null) {
                return null;
            }
            if (includePTokens) {
                readPTokens(in, info);
            } else {
                info.pTokenMap = new SparseArray<>(0);
            }
        } catch (IOException | NumberFormatException | OutOfMemoryError e) {
            return null;
        }
        if (info.gid == -1 || info.token == null || info.pages == -1 || info.pTokenMap == null) {
            return null;
        }
        return info;
    }

    private static SpiderInfo parseHeader(InputStream is) throws IOException {
        SpiderInfo info = new SpiderInfo();
        String line = IOUtils.readAsciiLine(is, MAX_SPIDER_INFO_HEADER_LINE);
        int version = getVersion(line);
        if (version == VERSION) {
            line = IOUtils.readAsciiLine(is, MAX_SPIDER_INFO_HEADER_LINE);
        } else if (version != 1) {
            return null;
        }
        info.startPage = getStartPage(line);
        info.gid = Long.parseLong(IOUtils.readAsciiLine(is, MAX_SPIDER_INFO_HEADER_LINE));
        info.token = IOUtils.readAsciiLine(is, MAX_SPIDER_INFO_HEADER_LINE);
        IOUtils.readAsciiLine(is, MAX_SPIDER_INFO_HEADER_LINE);
        info.previewPages = Integer.parseInt(IOUtils.readAsciiLine(is, MAX_SPIDER_INFO_HEADER_LINE));
        line = IOUtils.readAsciiLine(is, MAX_SPIDER_INFO_HEADER_LINE);
        if (version != 1) {
            info.previewPerPage = Integer.parseInt(line);
        }
        info.pages = Integer.parseInt(IOUtils.readAsciiLine(is, MAX_SPIDER_INFO_HEADER_LINE));
        if (info.pages <= 0 || info.pages > MAX_SPIDER_INFO_PAGES) {
            return null;
        }
        return info;
    }

    private static void readPTokens(InputStream is, SpiderInfo info) throws IOException {
        info.pTokenMap = new SparseArray<>(info.pages);
        for (int linesRead = 0; linesRead < info.pages; linesRead++) {
            String line;
            try {
                line = IOUtils.readAsciiLine(is, MAX_PTOKEN_FILE_LINE);
            } catch (EOFException e) {
                break;
            }
            int[] indexOut = new int[1];
            String pToken = tryParsePTokenLine(line, indexOut);
            if (pToken != null) {
                info.pTokenMap.put(indexOut[0], pToken);
            } else if (line.indexOf(" ") <= 0) {
                Logs.e(TAG, "Can't parse index and pToken");
            } else {
                Logs.w(TAG, "Skip bad pToken line: " + line);
            }
        }
    }

    static String tryParsePTokenLine(String line, int[] indexOut) {
        int pos = line.indexOf(" ");
        if (pos <= 0) {
            return null;
        }
        try {
            indexOut[0] = Integer.parseInt(line.substring(0, pos));
        } catch (NumberFormatException e) {
            return null;
        }
        String pToken = line.substring(pos + 1);
        if (pToken.isEmpty() || pToken.length() > MAX_STORED_PTOKEN_CHARS) {
            return null;
        }
        return pToken;
    }

    private static int getStartPage(String str) {
        if (str == null) {
            return 0;
        }
        int startPage = 0;
        for (int i = 0; i < str.length(); i++) {
            startPage *= 16;
            char ch = str.charAt(i);
            if (ch >= '0' && ch <= '9') {
                startPage += ch - '0';
            } else if (ch >= 'a' && ch <= 'f') {
                startPage += ch - 'a' + 10;
            }
        }
        return Math.max(startPage, 0);
    }

    private static int getVersion(String str) {
        if (str == null) {
            return -1;
        }
        if (str.startsWith(VERSION_STR)) {
            return NumberUtils.parseIntSafely(str.substring(VERSION_STR.length()), -1);
        }
        return 1;
    }

    public void write(OutputStream os) {
        OutputStreamWriter writer = null;
        try {
            writer = new OutputStreamWriter(os);
            writer.write(VERSION_STR);
            writer.write(Integer.toString(VERSION));
            writer.write("\n");
            writer.write(String.format("%08x", Math.max(startPage, 0)));
            writer.write("\n");
            writer.write(Long.toString(gid));
            writer.write("\n");
            writer.write(token);
            writer.write("\n");
            writer.write("1");
            writer.write("\n");
            writer.write(Integer.toString(previewPages));
            writer.write("\n");
            writer.write(Integer.toString(previewPerPage));
            writer.write("\n");
            writer.write(Integer.toString(pages));
            writer.write("\n");
            if (pTokenMap != null) {
                for (int i = 0; i < pTokenMap.size(); i++) {
                    int key = pTokenMap.keyAt(i);
                    String value = pTokenMap.valueAt(i);
                    if (TOKEN_FAILED.equals(value) || Strings.isEmpty(value)) {
                        continue;
                    }
                    writer.write(Integer.toString(key));
                    writer.write(" ");
                    writer.write(value);
                    writer.write("\n");
                }
            }
            writer.flush();
        } catch (IOException e) {
            // Ignore
        } finally {
            IOUtils.closeQuietly(writer);
            IOUtils.closeQuietly(os);
        }
    }

    public void updateSpiderInfo(SpiderInfo newInfo) {
        this.pages = newInfo.pages;
        this.gid = newInfo.gid;
        this.token = newInfo.token;
        this.pTokenMap = newInfo.pTokenMap;
        this.previewPerPage = newInfo.previewPerPage;
        this.previewPages = newInfo.previewPages;
    }

    public synchronized void writeNewSpiderInfoToLocal(SpiderDen spiderDen) {
        StorageRef downloadDir = spiderDen.getDownloadDir();
        if (downloadDir == null) {
            return;
        }
        StorageRef file = downloadDir.child(SPIDER_INFO_FILENAME);
        try {
            write(file.openOutputStream());
        } catch (Throwable e) {
            Logs.e(TAG, "Can't write spider info", e);
        }
    }

    public static SpiderInfo getSpiderInfo(GalleryInfo info) {
        if (!AppContext.isInitialized()) {
            return null;
        }
        return getSpiderInfo(info, AppContext.get().platform().storage());
    }

    static SpiderInfo getSpiderInfo(GalleryInfo info, Storage storage) {
        if (storage == null) return null;
        StorageRef dir = SpiderDen.getGalleryDownloadDir(storage, info);
        if (dir != null && dir.isDirectory()) {
            SpiderInfo spiderInfo = SpiderInfo.readHeader(dir.child(SPIDER_INFO_FILENAME));
            if (spiderInfo != null && spiderInfo.gid == info.gid
                    && spiderInfo.token != null && spiderInfo.token.equals(info.token)) {
                return spiderInfo;
            }
        }
        return null;
    }

    public static SpiderInfo getSpiderInfo(GalleryDetail info) {
        try {
            SpiderInfo spiderInfo = new SpiderInfo();
            spiderInfo.gid = info.gid;
            spiderInfo.token = info.token;
            spiderInfo.pages = info.SpiderInfoPages;
            spiderInfo.pTokenMap = new SparseArray<>(spiderInfo.pages);
            readPreviews(info, 0, spiderInfo);
            return spiderInfo;
        } catch (ParseException e) {
            Logs.e(TAG, "Can't read previews", e);
        }
        return null;
    }

    private static void readPreviews(GalleryDetail info, int index, SpiderInfo spiderInfo) throws ParseException {
        spiderInfo.pages = info.SpiderInfoPages;
        spiderInfo.previewPages = info.SpiderInfoPreviewPages;
        PreviewSet previewSet = info.SpiderInfoPreviewSet;
        if (previewSet == null) {
            return;
        }
        if (previewSet.size() > 0) {
            if (index == 0) {
                spiderInfo.previewPerPage = previewSet.size();
            } else {
                spiderInfo.previewPerPage = previewSet.getPosition(0) / index;
            }
        }
        for (int i = 0, n = previewSet.size(); i < n; i++) {
            GalleryPageUrlParser.Result result = GalleryPageUrlParser.parse(previewSet.getPageUrlAt(i));
            if (result != null) {
                spiderInfo.pTokenMap.put(result.page, result.pToken);
            }
        }
    }
}
