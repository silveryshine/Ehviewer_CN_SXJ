package com.hippo.ehviewer.core.importer;

/**
 * Android 数据导入结果。桌面端与后续 UI 共用。
 */
public class AndroidImportResult {

    public int downloads;
    public int labels;
    public int dirnames;
    public int history;
    public int filters;
    public int blackList;
    public int favorites;
    public int bookmarks;
    public int tags;
    public int quickSearch;

    public int skipped;

    public String backupPath;
    public String androidDatabasePath;

    public int totalImported() {
        return downloads + labels + dirnames + history + filters
                + blackList + favorites + bookmarks + tags + quickSearch;
    }
}
