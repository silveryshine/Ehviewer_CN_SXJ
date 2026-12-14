package com.hippo.ehviewer.dao;

/**
 * 快捷搜索（去 greenDAO 的 core 版本）。
 */
public class QuickSearch {

    public Long id;
    public String name;
    public int mode;
    public int category;
    public String keyword;
    public int advanceSearch;
    public int minRating;
    public int pageFrom;
    public int pageTo;
    public long time;

    public QuickSearch() {
    }

    public QuickSearch(Long id) {
        this.id = id;
    }
}
